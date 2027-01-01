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
import org.hamcrest.CoreMatchers.nullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

@QuarkusTest
class TwoFactorSecurityIT {
    private val password = "Password@123"

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Inject
    lateinit var controller: UserController

    @Test
    fun login2faRejectsEmailAndCodeWithoutChallenge() {
        given()
            .param("email", "anyone@test.com")
            .param("code", "123456")
            .post("/users/login/2fa")
            .then()
            .statusCode(400)
    }

    @Test
    fun loginIssuesChallengeAnd2faRequiresIt() {
        val email = "orion.2fa.challenge@test.com"
        val secret = createUserWith2fa("Orion 2FA Challenge", email)

        val login =
            given()
                .param("email", email)
                .param("password", password)
                .post("/users/login")
                .then()
                .statusCode(200)
                .body("requires2FA", org.hamcrest.CoreMatchers.`is`(true))
                .body("challengeToken", notNullValue())
                .body("authentication", nullValue())
                .extract()

        val challenge = login.jsonPath().getString("challengeToken")
        val code = controller.getTOTPCode(secret)

        given()
            .param("challengeToken", challenge)
            .param("code", code)
            .post("/users/login/2fa")
            .then()
            .statusCode(200)
            .body("authentication.token", notNullValue())

        given()
            .param("challengeToken", challenge)
            .param("code", code)
            .post("/users/login/2fa")
            .then()
            .statusCode(401)
    }

    @Test
    fun settingsRequirePasswordAndUseJwtIdentity() {
        val email = "orion.2fa.settings@test.com"
        createConfirmedUser("Orion 2FA Settings", email)
        val token = loginToken(email)

        given()
            .header("Authorization", "Bearer $token")
            .param("email", email)
            .param("require2FAForBasicLogin", "true")
            .post("/users/2fa/settings")
            .then()
            .statusCode(400)

        given()
            .header("Authorization", "Bearer $token")
            .param("email", "other@test.com")
            .param("password", password)
            .param("require2FAForBasicLogin", "true")
            .post("/users/2fa/settings")
            .then()
            .statusCode(400)

        val updated =
            given()
                .header("Authorization", "Bearer $token")
                .param("password", password)
                .param("require2FAForBasicLogin", "true")
                .param("require2FAForSocialLogin", "false")
                .post("/users/2fa/settings")
                .then()
                .statusCode(200)
                .extract()

        assertEquals(email, updated.jsonPath().getString("email"))
        assertEquals(true, updated.jsonPath().getBoolean("require2FAForBasicLogin"))
        val stored = await { userPersistence.findUserByEmail(email) }
        assertNotNull(stored)
        assertEquals(true, stored!!.require2FAForBasicLogin)
    }

    private fun createUserWith2fa(
        name: String,
        email: String,
    ): String {
        createConfirmedUser(name, email)
        val secret = controller.generateSecretKey()
        await {
            val user =
                userPersistence.findUserByEmail(email)
                    ?: throw AssertionError("User not found: $email")
            user.using2FA = true
            user.secret2FA = secret
            user.require2FAForBasicLogin = true
            userPersistence.updateUser(user)
        }
        return secret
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

    private fun loginToken(email: String): String =
        given()
            .param("email", email)
            .param("password", password)
            .post("/users/login")
            .then()
            .statusCode(200)
            .extract()
            .jsonPath()
            .getString("authentication.token")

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
