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
import dev.orion.users.domain.model.EmailNotValidatedException
import dev.orion.users.frameworks.rest.ClientAddress
import dev.orion.users.frameworks.rest.EmailValidationPages
import dev.orion.users.frameworks.rest.LoginAttemptLimiter
import dev.orion.users.frameworks.rest.PasswordResetPages
import dev.orion.users.frameworks.rest.RateLimitedException
import dev.orion.users.frameworks.rest.ServiceException
import dev.orion.users.frameworks.rest.authenticationFailure
import io.quarkus.hibernate.reactive.panache.common.WithSession
import io.smallrye.mutiny.Uni
import io.vertx.core.http.HttpServerRequest
import jakarta.annotation.security.PermitAll
import jakarta.inject.Inject
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotEmpty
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
import org.eclipse.microprofile.config.inject.ConfigProperty
import org.eclipse.microprofile.faulttolerance.Retry
import org.jboss.resteasy.reactive.RestForm
import java.time.Duration

/**
 * User API.
 */
@PermitAll
@Path("/users")
@Consumes(MediaType.APPLICATION_FORM_URLENCODED)
@Produces(MediaType.APPLICATION_JSON)
@WithSession
class AuthenticationWS {
    /** Fault tolerance default delay. */
    protected val delay: Long = 2000

    /** Business logic of the system. */
    @Inject
    private lateinit var controller: UserController

    /** Sliding-window limiter for password and 2FA attempts. */
    @Inject
    private lateinit var limiter: LoginAttemptLimiter

    /** Incoming HTTP request, used to resolve the client IP. */
    @Context
    private lateinit var httpRequest: HttpServerRequest

    @ConfigProperty(name = "users.email.return-url", defaultValue = "http://localhost:8080/test")
    lateinit var emailReturnUrl: String

    @ConfigProperty(
        name = "users.email.return-url-allowlist",
        defaultValue = "http://localhost:8080/test,http://localhost:5173",
    )
    lateinit var emailReturnUrlAllowlist: String

    @ConfigProperty(name = "users.email.resend-url", defaultValue = "http://localhost:8080/test")
    lateinit var emailResendUrl: String

    @Inject
    private lateinit var sessionCookies: dev.orion.users.frameworks.rest.SessionCookies

    @ConfigProperty(name = "users.password.reset.min-delay-ms", defaultValue = "150")
    var passwordResetMinDelayMs: Long = 150

    /**
     * @deprecated This method is deprecated and will be removed in a future
     * release. Please, use the login method instead.
     *
     * Authenticates a user.
     *
     * @param email    The email of the user
     * @param password The password of the user
     * @return The JWT (JSON Web Token)
     * @throws A ServiceException if the user is not found
     */
    @POST
    @Path("/authenticate")
    @PermitAll
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_PLAIN)
    @Deprecated("Use login method instead", ReplaceWith("login(email, password)"))
    fun authenticate(
        @RestForm @NotEmpty @Email email: String,
        @RestForm @NotEmpty password: String,
    ): Uni<String> {
        val ip = ClientAddress.from(httpRequest)
        limiter.check(LoginAttemptLimiter.Kind.LOGIN, ip, email)
        return withDelay(LoginAttemptLimiter.Kind.LOGIN, ip, email) {
            controller
                .authenticate(email, password)
                .onItem()
                .ifNotNull()
                .transform { jwt -> jwt }
                .onItem()
                .ifNull()
                .failWith(ServiceException("User not found", Response.Status.UNAUTHORIZED))
                .onItem()
                .invoke { _: String ->
                    limiter.recordSuccess(LoginAttemptLimiter.Kind.LOGIN, ip, email)
                }.onFailure()
                .transform { e ->
                    recordAuthFailure(LoginAttemptLimiter.Kind.LOGIN, ip, email, e)
                    authenticationFailure(e, "User not found")
                }
        }
    }

    /**
     * Authenticates a user.
     * If the user has 2FA enabled, returns a response indicating that 2FA code is required.
     *
     * @param email    The email of the user
     * @param password The password of the user
     * @return The LoginResponseDTO (may contain JWT or indicate 2FA is required)
     * @throws A ServiceException if the user is not found
     */
    @POST
    @Path("/login")
    @PermitAll
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    fun login(
        @RestForm @NotEmpty @Email email: String,
        @RestForm @NotEmpty password: String,
        @RestForm session: String?,
    ): Uni<Response> {
        val ip = ClientAddress.from(httpRequest)
        limiter.check(LoginAttemptLimiter.Kind.LOGIN, ip, email)
        return withDelay(LoginAttemptLimiter.Kind.LOGIN, ip, email) {
            controller
                .login(email, password)
                .onItem()
                .transform { response ->
                    limiter.recordSuccess(LoginAttemptLimiter.Kind.LOGIN, ip, email)
                    sessionResponse(response, session)
                }.onFailure()
                .transform { e ->
                    recordAuthFailure(LoginAttemptLimiter.Kind.LOGIN, ip, email, e)
                    // Wrong password and unknown e-mail stay 401 so the API
                    // does not leak whether an account exists. A correct
                    // password with a pending e-mail is 403.
                    authenticationFailure(e, "Invalid credentials")
                }
        }
    }

    /**
     * Authenticates a user with 2FA code.
     *
     * @param challengeToken Single-use challenge issued after a successful password login
     * @param code           The TOTP code
     * @return The LoginResponseDTO with JWT token
     * @throws A ServiceException if validation fails
     */
    @POST
    @Path("/login/2fa")
    @PermitAll
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    fun loginWith2FA(
        @RestForm @NotEmpty challengeToken: String,
        @RestForm @NotEmpty code: String,
    ): Uni<Response> {
        val ip = ClientAddress.from(httpRequest)
        limiter.check(LoginAttemptLimiter.Kind.TWO_FACTOR, ip, challengeToken)
        return withDelay(LoginAttemptLimiter.Kind.TWO_FACTOR, ip, challengeToken) {
            controller
                .validate2FACode(challengeToken, code)
                .onItem()
                .transform { response ->
                    limiter.recordSuccess(LoginAttemptLimiter.Kind.TWO_FACTOR, ip, challengeToken)
                    Response.ok(response).build()
                }.onFailure()
                .transform { e ->
                    recordAuthFailure(LoginAttemptLimiter.Kind.TWO_FACTOR, ip, challengeToken, e)
                    authenticationFailure(e, "Invalid TOTP code")
                }
        }
    }

    /**
     * Creates and authenticates a user.
     *
     * @param name     The name of the user
     * @param email    The email of the user
     * @param password The password of the user
     * @return The LoginResponseDTO
     * @throws A Bad Request if the service is unable to create the user
     */
    @POST
    @Path("/createAuthenticate")
    @PermitAll
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    @Retry(maxRetries = 1, delay = 2000)
    fun createAuthenticate(
        @FormParam("name") @NotEmpty name: String,
        @FormParam("email") @NotEmpty @Email email: String,
        @FormParam("password") @NotEmpty password: String,
    ): Uni<Response> =
        controller
            .createAuthenticate(name, email, password)
            .onItem()
            .ifNotNull()
            .transform { response -> Response.ok(response).build() }
            .onFailure()
            .transform { e ->
                val message = e.message ?: "Unknown error"
                throw ServiceException(message, Response.Status.BAD_REQUEST)
            }

    /**
     * Validates e-mail, this method is used to confirm the user's e-mail using
     * a code.
     *
     * @param email The e-mail of the user
     * @param code  The code sent to the user
     * @return an HTML page confirming the e-mail was validated
     * @throws Bad request if the the em-mail or code is invalid
     */
    @GET
    @PermitAll
    @Path("/validateEmail")
    @Consumes(MediaType.TEXT_PLAIN)
    @Produces(MediaType.TEXT_HTML)
    @WithSession
    fun validateEmail(
        @QueryParam("email") @NotEmpty email: String,
        @QueryParam("code") @NotEmpty code: String,
        @QueryParam("returnUrl") returnUrl: String?,
    ): Uni<Response> {
        val resolvedReturnUrl =
            EmailValidationPages.resolveReturnUrl(
                returnUrl,
                emailReturnUrl,
                emailReturnUrlAllowlist,
            )
        return controller
            .validateEmail(email, code)
            .onItem()
            .ifNotNull()
            .transform { EmailValidationPages.success(resolvedReturnUrl, email) }
            .onItem()
            .ifNull()
            .continueWith { EmailValidationPages.error(resolvedReturnUrl, emailResendUrl) }
            .onFailure()
            .recoverWithItem { _: Throwable ->
                EmailValidationPages.error(resolvedReturnUrl, emailResendUrl)
            }
    }

    /**
     * Resends the e-mail validation link. Always returns HTTP 204 for a
     * well-formed address so the response does not leak whether the account
     * exists or is already confirmed.
     *
     * @param email The e-mail of the user
     * @return HTTP 204 (No Content)
     */
    @POST
    @PermitAll
    @Path("/resendValidationEmail")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_PLAIN)
    @Retry(maxRetries = 1, delay = 2000)
    fun resendValidationEmail(
        @RestForm @NotEmpty @Email email: String,
    ): Uni<Response> =
        controller
            .resendValidationEmail(email)
            .onItem()
            .transform {
                Response.noContent().build()
            }.onFailure()
            .transform { e ->
                val message = e.message ?: "Unknown error"
                throw ServiceException(message, Response.Status.BAD_REQUEST)
            }

    /**
     * Starts password recovery. Always returns HTTP 204 for a well-formed
     * address so the response does not leak whether the account exists.
     *
     * @param email The e-mail of the user
     * @return HTTP 204 (No Content)
     */
    @POST
    @PermitAll
    @Path("/recoverPassword")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_PLAIN)
    fun recoverPassword(
        @RestForm @NotEmpty @Email email: String,
    ): Uni<Response> {
        val ip = ClientAddress.from(httpRequest)
        limiter.check(LoginAttemptLimiter.Kind.RECOVER, ip, email)
        limiter.recordFailure(LoginAttemptLimiter.Kind.RECOVER, ip, email)
        val started = System.currentTimeMillis()
        return controller
            .recoverPassword(email)
            .chain { _ ->
                val remaining = passwordResetMinDelayMs - (System.currentTimeMillis() - started)
                if (remaining > 0) {
                    Uni
                        .createFrom()
                        .voidItem()
                        .onItem()
                        .delayIt()
                        .by(Duration.ofMillis(remaining))
                } else {
                    Uni.createFrom().voidItem()
                }
            }.onItem()
            .transform {
                Response.noContent().build()
            }.onFailure()
            .transform { e ->
                if (e is RateLimitedException) {
                    e
                } else {
                    ServiceException("Unable to process request", Response.Status.BAD_REQUEST)
                }
            }
    }

    /**
     * Shows the password reset form for a one-time token.
     */
    @GET
    @PermitAll
    @Path("/resetPassword")
    @Produces(MediaType.TEXT_HTML)
    fun resetPasswordForm(
        @QueryParam("token") token: String?,
    ): Uni<Response> =
        controller
            .resetPasswordPage(token)
            .onFailure()
            .recoverWithItem { _: Throwable -> PasswordResetPages.error() }

    /**
     * Sets a new password from a one-time reset token.
     */
    @POST
    @PermitAll
    @Path("/resetPassword")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    fun resetPassword(
        @RestForm @NotEmpty token: String,
        @RestForm @NotEmpty newPassword: String,
    ): Uni<Response> =
        controller
            .resetPassword(token, newPassword)
            .onItem()
            .transform { PasswordResetPages.success() }
            .onFailure()
            .recoverWithItem { _: Throwable -> PasswordResetPages.error() }

    private fun sessionResponse(
        body: dev.orion.users.adapters.presenters.LoginResponseDTO,
        session: String?,
    ): Response {
        val builder = Response.ok(body)
        val authentication = body.authentication
        if (session == "cookie" && authentication?.token != null && authentication.refreshToken != null) {
            sessionCookies.issue(authentication.token!!, authentication.refreshToken!!).forEach {
                builder.cookie(it)
            }
        }
        return builder.build()
    }

    private fun <T> withDelay(
        kind: LoginAttemptLimiter.Kind,
        ip: String,
        account: String,
        block: () -> Uni<T>,
    ): Uni<T> {
        val delayMs = limiter.delayMillis(kind, ip, account)
        if (delayMs <= 0) {
            return block()
        }
        return Uni
            .createFrom()
            .voidItem()
            .onItem()
            .delayIt()
            .by(Duration.ofMillis(delayMs))
            .chain { _ -> block() }
    }

    private fun recordAuthFailure(
        kind: LoginAttemptLimiter.Kind,
        ip: String,
        account: String,
        error: Throwable,
    ) {
        if (error is RateLimitedException || error is EmailNotValidatedException) {
            return
        }
        if (error.cause is EmailNotValidatedException) {
            return
        }
        limiter.recordFailure(kind, ip, account)
    }
}
