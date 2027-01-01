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
package dev.orion.users.rest

import dev.orion.users.adapters.controllers.UserController
import dev.orion.users.application.port.out.UserPersistencePort
import dev.orion.users.frameworks.rest.LoginAttemptLimiter
import io.quarkus.hibernate.reactive.panache.Panache
import io.quarkus.test.junit.QuarkusTest
import io.quarkus.vertx.VertxContextSupport
import io.restassured.RestAssured.given
import io.smallrye.mutiny.Uni
import jakarta.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.hamcrest.CoreMatchers.notNullValue
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@QuarkusTest
class LoginRateLimitIT {
    private val password = "Password@123"

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Inject
    lateinit var limiter: LoginAttemptLimiter

    @Inject
    lateinit var controller: UserController

    @BeforeEach
    fun resetLimiter() {
        limiter.reset()
    }

    @Test
    fun loginReturns429AfterAccountLimitAndUnlocksAfterWindow() {
        val email = "orion.ratelimit.login@test.com"
        createConfirmedUser("Orion RateLimit Login", email)

        repeat(5) {
            given()
                .param("email", email)
                .param("password", "WrongPass@1")
                .post("/users/login")
                .then()
                .statusCode(401)
        }

        val retryAfter =
            given()
                .param("email", email)
                .param("password", "WrongPass@1")
                .post("/users/login")
                .then()
                .statusCode(429)
                .header("Retry-After", notNullValue())
                .extract()
                .header("Retry-After")

        assertTrue(retryAfter.toLong() >= 1)

        Thread.sleep(2100)

        given()
            .param("email", email)
            .param("password", password)
            .post("/users/login")
            .then()
            .statusCode(200)
    }

    @Test
    fun twoFactorReturns429AfterStricterLimit() {
        val email = "orion.ratelimit.2fa@test.com"
        createConfirmedUser("Orion RateLimit 2FA", email)
        enableTwoFactor(email)

        val challengeToken =
            given()
                .param("email", email)
                .param("password", password)
                .post("/users/login")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getString("challengeToken")

        repeat(3) {
            given()
                .param("challengeToken", challengeToken)
                .param("code", "000000")
                .post("/users/login/2fa")
                .then()
                .statusCode(401)
        }

        given()
            .param("challengeToken", challengeToken)
            .param("code", "000000")
            .post("/users/login/2fa")
            .then()
            .statusCode(429)
            .header("Retry-After", notNullValue())
    }

    private fun createConfirmedUser(
        name: String,
        email: String,
    ) {
        given()
            .param("name", name)
            .param("email", email)
            .param("password", password)
            .post("/users/create")
            .then()
            .statusCode(200)

        val code =
            await { userPersistence.findUserByEmail(email) }?.emailValidationCode
                ?: throw AssertionError("User not found: $email")

        given()
            .queryParam("email", email)
            .queryParam("code", code)
            .get("/users/validateEmail")
            .then()
            .statusCode(200)
    }

    private fun enableTwoFactor(email: String) {
        await {
            val user =
                userPersistence.findUserByEmail(email)
                    ?: throw AssertionError("User not found: $email")
            user.using2FA = true
            user.secret2FA = controller.generateSecretKey()
            user.require2FAForBasicLogin = true
            userPersistence.updateUser(user)
        }
    }

    private fun <T> await(block: suspend () -> T): T =
        VertxContextSupport
            .subscribeAndAwait {
                Panache.withSession {
                    Uni.createFrom().emitter<Holder<T>> { em ->
                        CoroutineScope(Dispatchers.Unconfined).launch {
                            try {
                                em.complete(Holder(block()))
                            } catch (e: Throwable) {
                                em.fail(e)
                            }
                        }
                    }
                }
            }.value

    private data class Holder<T>(
        val value: T,
    )
}
