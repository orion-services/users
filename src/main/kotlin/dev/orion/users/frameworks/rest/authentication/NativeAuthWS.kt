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

import dev.orion.users.adapters.controllers.UserController
import dev.orion.users.frameworks.rest.ClientAddress
import dev.orion.users.frameworks.rest.LoginAttemptLimiter
import dev.orion.users.frameworks.rest.NativeAuthPages
import dev.orion.users.frameworks.rest.NativeAuthService
import dev.orion.users.frameworks.rest.RateLimitedException
import dev.orion.users.frameworks.rest.ServiceException
import dev.orion.users.frameworks.rest.SessionService
import io.quarkus.hibernate.reactive.panache.common.WithSession
import io.smallrye.mutiny.Uni
import io.smallrye.mutiny.coroutines.awaitSuspending
import io.vertx.core.http.HttpServerRequest
import jakarta.annotation.security.PermitAll
import jakarta.inject.Inject
import jakarta.ws.rs.Consumes
import jakarta.ws.rs.FormParam
import jakarta.ws.rs.GET
import jakarta.ws.rs.POST
import jakarta.ws.rs.Path
import jakarta.ws.rs.Produces
import jakarta.ws.rs.QueryParam
import jakarta.ws.rs.core.Context
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.URI

/**
 * Browser login for native clients using Authorization Code + PKCE.
 */
@Path("/oauth")
@WithSession
class NativeAuthWS {
    @Inject
    lateinit var nativeAuth: NativeAuthService

    @Inject
    lateinit var controller: UserController

    @Inject
    lateinit var sessionService: SessionService

    @Inject
    lateinit var limiter: LoginAttemptLimiter

    @Context
    lateinit var httpRequest: HttpServerRequest

    @GET
    @Path("/authorize")
    @PermitAll
    @Produces(MediaType.TEXT_HTML)
    fun authorizeForm(
        @QueryParam("response_type") responseType: String?,
        @QueryParam("client_id") clientId: String?,
        @QueryParam("redirect_uri") redirectUri: String?,
        @QueryParam("code_challenge") codeChallenge: String?,
        @QueryParam("code_challenge_method") codeChallengeMethod: String?,
        @QueryParam("state") state: String?,
    ): Response =
        try {
            nativeAuth.validateAuthorizeRequest(
                responseType,
                clientId,
                redirectUri,
                codeChallenge,
                codeChallengeMethod,
            )
            NativeAuthPages.loginForm(clientId!!, redirectUri!!, codeChallenge!!, state)
        } catch (e: IllegalArgumentException) {
            NativeAuthPages.error(e.message ?: "Invalid request")
        }

    @POST
    @Path("/authorize")
    @PermitAll
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    fun authorize(
        @FormParam("response_type") responseType: String?,
        @FormParam("client_id") clientId: String?,
        @FormParam("redirect_uri") redirectUri: String?,
        @FormParam("code_challenge") codeChallenge: String?,
        @FormParam("code_challenge_method") codeChallengeMethod: String?,
        @FormParam("state") state: String?,
        @FormParam("email") email: String?,
        @FormParam("password") password: String?,
        @FormParam("challengeToken") challengeToken: String?,
        @FormParam("code") code: String?,
    ): Uni<Response> =
        toUni {
            nativeAuth.validateAuthorizeRequest(
                responseType,
                clientId,
                redirectUri,
                codeChallenge,
                codeChallengeMethod,
            )
            val ip = ClientAddress.from(httpRequest)
            if (!challengeToken.isNullOrBlank()) {
                limiter.check(LoginAttemptLimiter.Kind.TWO_FACTOR, ip, challengeToken)
                val login =
                    try {
                        controller.validate2FACode(challengeToken, code ?: "").awaitSuspending()
                    } catch (e: Exception) {
                        limiter.recordFailure(LoginAttemptLimiter.Kind.TWO_FACTOR, ip, challengeToken)
                        return@toUni NativeAuthPages.loginForm(
                            clientId!!,
                            redirectUri!!,
                            codeChallenge!!,
                            state,
                            error = "Código inválido",
                            challengeToken = challengeToken,
                        )
                    }
                limiter.recordSuccess(LoginAttemptLimiter.Kind.TWO_FACTOR, ip, challengeToken)
                return@toUni redirectAfterLogin(login.authentication?.user?.email, clientId!!, redirectUri!!, codeChallenge!!, state)
            }

            val account = email ?: ""
            limiter.check(LoginAttemptLimiter.Kind.LOGIN, ip, account)
            val login =
                try {
                    controller.login(account, password ?: "").awaitSuspending()
                } catch (e: Exception) {
                    limiter.recordFailure(LoginAttemptLimiter.Kind.LOGIN, ip, account)
                    return@toUni NativeAuthPages.loginForm(
                        clientId!!,
                        redirectUri!!,
                        codeChallenge!!,
                        state,
                        error = "Credenciais inválidas",
                    )
                }
            limiter.recordSuccess(LoginAttemptLimiter.Kind.LOGIN, ip, account)
            if (login.requires2FA) {
                return@toUni NativeAuthPages.loginForm(
                    clientId!!,
                    redirectUri!!,
                    codeChallenge!!,
                    state,
                    challengeToken = login.challengeToken,
                )
            }
            redirectAfterLogin(login.authentication?.user?.email ?: account, clientId!!, redirectUri!!, codeChallenge!!, state)
        }.onFailure()
            .recoverWithItem { e ->
                if (e is RateLimitedException) {
                    throw e
                }
                NativeAuthPages.error(e.message ?: "Invalid request")
            }

    @POST
    @Path("/token")
    @PermitAll
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    fun token(
        @FormParam("grant_type") grantType: String?,
        @FormParam("client_id") clientId: String?,
        @FormParam("redirect_uri") redirectUri: String?,
        @FormParam("code") code: String?,
        @FormParam("code_verifier") codeVerifier: String?,
        @FormParam("refresh_token") refreshToken: String?,
    ): Uni<Response> =
        toUni {
            val authentication =
                when (grantType) {
                    "authorization_code" ->
                        nativeAuth.exchange(
                            clientId ?: "",
                            redirectUri ?: "",
                            code ?: "",
                            codeVerifier ?: "",
                        )
                    "refresh_token" -> sessionService.rotate(refreshToken ?: "")
                    else -> throw IllegalArgumentException("Unsupported grant type")
                }
            Response
                .ok(
                    mapOf(
                        "access_token" to authentication.token,
                        "refresh_token" to authentication.refreshToken,
                        "token_type" to "Bearer",
                        "expires_in" to authentication.expiresIn,
                    ),
                ).build()
        }.onFailure()
            .transform { e ->
                if (e is RateLimitedException) {
                    e
                } else {
                    ServiceException("Invalid grant", Response.Status.BAD_REQUEST)
                }
            }

    private suspend fun redirectAfterLogin(
        email: String?,
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        state: String?,
    ): Response {
        val account = email ?: throw IllegalArgumentException("Invalid credentials")
        val issued = nativeAuth.issueCode(clientId, redirectUri, codeChallenge, account)
        return Response.seeOther(URI(nativeAuth.redirectWithCode(redirectUri, issued, state))).build()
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
