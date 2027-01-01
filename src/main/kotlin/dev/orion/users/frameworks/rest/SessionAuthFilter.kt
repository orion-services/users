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
package dev.orion.users.frameworks.rest

import jakarta.enterprise.context.ApplicationScoped
import jakarta.inject.Inject
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.container.ContainerRequestFilter
import jakarta.ws.rs.container.PreMatching
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.Provider

/**
 * Accepts the access token from an HttpOnly cookie and enforces CSRF plus
 * access-token revocation.
 */
@Provider
@PreMatching
@ApplicationScoped
class SessionAuthFilter : ContainerRequestFilter {
    @Inject
    lateinit var sessionService: SessionService

    override fun filter(requestContext: ContainerRequestContext) {
        val cookies = requestContext.cookies
        val accessCookie = cookies[SessionCookies.ACCESS]?.value
        val authorization = requestContext.getHeaderString(HttpHeaders.AUTHORIZATION)
        if (authorization.isNullOrBlank() && !accessCookie.isNullOrBlank()) {
            requestContext.headers.putSingle(HttpHeaders.AUTHORIZATION, "Bearer $accessCookie")
        }

        val usingCookie = authorization.isNullOrBlank() && !accessCookie.isNullOrBlank()
        if (usingCookie && isMutating(requestContext.method)) {
            val csrfCookie = cookies[SessionCookies.CSRF]?.value
            val csrfHeader = requestContext.getHeaderString(SessionCookies.CSRF_HEADER)
            if (csrfCookie.isNullOrBlank() || csrfCookie != csrfHeader) {
                requestContext.abortWith(
                    Response
                        .status(Response.Status.FORBIDDEN)
                        .entity(mapOf("error" to "Invalid CSRF token"))
                        .build(),
                )
                return
            }
        }

        val token =
            requestContext
                .getHeaderString(HttpHeaders.AUTHORIZATION)
                ?.removePrefix("Bearer ")
                ?.trim()
        val jti = token?.let { sessionService.accessJti(it) }
        if (sessionService.isAccessRevoked(jti)) {
            requestContext.abortWith(Response.status(Response.Status.UNAUTHORIZED).build())
        }
    }

    private fun isMutating(method: String): Boolean = method == "POST" || method == "PUT" || method == "PATCH" || method == "DELETE"
}
