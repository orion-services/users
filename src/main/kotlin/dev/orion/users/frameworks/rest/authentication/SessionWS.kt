/*
 * Copyright 2026 Orion Services.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.orion.users.frameworks.rest.authentication

import dev.orion.users.adapters.presenters.LoginResponseDTO
import dev.orion.users.frameworks.rest.ServiceException
import dev.orion.users.frameworks.rest.SessionCookies
import dev.orion.users.frameworks.rest.SessionService
import io.quarkus.hibernate.reactive.panache.common.WithSession
import io.smallrye.mutiny.Uni
import jakarta.annotation.security.PermitAll
import jakarta.inject.Inject
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.CookieParam
import jakarta.ws.rs.FormParam
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Refresh and logout endpoints for rotating sessions.
 */
@Path("/users")
@WithSession
class SessionWS {
    @Inject
    lateinit var sessionService: SessionService

    @Inject
    lateinit var sessionCookies: SessionCookies

    @POST
    @Path("/refresh")
    @PermitAll
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    fun refresh(
        @FormParam("refreshToken") refreshToken: String?,
        @CookieParam(SessionCookies.REFRESH) refreshCookie: String?,
        @jakarta.ws.rs.HeaderParam("X-Session-Mode") sessionMode: String?,
    ): Uni<Response> =
        toUni {
            val token = refreshToken?.takeIf { it.isNotBlank() } ?: refreshCookie
            if (token.isNullOrBlank()) {
                throw ServiceException("Invalid refresh token", Response.Status.UNAUTHORIZED)
            }
            val authentication =
                try {
                    sessionService.rotate(token)
                } catch (e: IllegalArgumentException) {
                    throw ServiceException("Invalid refresh token", Response.Status.UNAUTHORIZED)
                }
            val body = LoginResponseDTO(authentication = authentication, requires2FA = false)
            val builder = Response.ok(body)
            if (sessionMode == "cookie" || !refreshCookie.isNullOrBlank()) {
                sessionCookies
                    .issue(authentication.token ?: "", authentication.refreshToken ?: "")
                    .forEach { builder.cookie(it) }
            }
            builder.build()
        }

    @POST
    @Path("/logout")
    @PermitAll
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    fun logout(
        @FormParam("refreshToken") refreshToken: String?,
        @CookieParam(SessionCookies.REFRESH) refreshCookie: String?,
        @CookieParam(SessionCookies.ACCESS) accessCookie: String?,
        @Context headers: HttpHeaders,
    ): Uni<Response> =
        toUni {
            val access =
                headers
                    .getHeaderString(HttpHeaders.AUTHORIZATION)
                    ?.removePrefix("Bearer ")
                    ?.trim()
                    ?: accessCookie
            sessionService.logout(
                refreshToken?.takeIf { it.isNotBlank() } ?: refreshCookie,
                access?.let { sessionService.accessJti(it) },
            )
            val builder = Response.noContent()
            sessionCookies.clear().forEach { builder.cookie(it) }
            builder.build()
        }

    private fun <T> toUni(block: suspend () -> T): Uni<T> =
        Uni.createFrom().emitter { em ->
            CoroutineScope(Dispatchers.Unconfined).launch {
                try {
                    em.complete(block())
                } catch (e: Throwable) {
                    em.fail(e)
                }
            }
        }
}
