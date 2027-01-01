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

import dev.orion.users.application.port.out.UserPersistencePort
import dev.orion.users.frameworks.rest.LoginAttemptLimiter
import io.quarkus.hibernate.reactive.panache.Panache
import io.quarkus.mailer.MockMailbox
import io.quarkus.test.junit.QuarkusTest
import io.quarkus.vertx.VertxContextSupport
import io.restassured.RestAssured.given
import io.smallrye.mutiny.Uni
import jakarta.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.not
import org.hamcrest.CoreMatchers.notNullValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

@QuarkusTest
class PasswordRecoveryIT {
    private val password = "Password@123"
    private val newPassword = "NewPassword@123"

    @Inject
    lateinit var mailbox: MockMailbox

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Inject
    lateinit var limiter: LoginAttemptLimiter

    @BeforeEach
    fun reset() {
        mailbox.clear()
        limiter.reset()
    }

    @Test
    fun recoverPasswordReturnsSameResponseForMissingAndExistingAccounts() {
        val email = "orion.recover.exists@test.com"
        createConfirmedUser("Orion Recover Exists", email)

        val missing =
            given()
                .param("email", "orion.recover.missing@test.com")
                .post("/users/recoverPassword")
                .then()
                .statusCode(204)
                .extract()

        val existing =
            given()
                .param("email", email)
                .post("/users/recoverPassword")
                .then()
                .statusCode(204)
                .extract()

        assertEquals(missing.statusCode(), existing.statusCode())
        assertTrue(missing.body().asString().isBlank())
        assertTrue(existing.body().asString().isBlank())
        assertTrue(mailbox.getMailsSentTo("orion.recover.missing@test.com").isEmpty())

        given()
            .param("email", email)
            .param("password", password)
            .post("/users/login")
            .then()
            .statusCode(200)
    }

    @Test
    fun resetLinkChangesPasswordOnceAndRevokesSessions() {
        val email = "orion.recover.reset@test.com"
        createConfirmedUser("Orion Recover Reset", email)

        val access =
            given()
                .param("email", email)
                .param("password", password)
                .post("/users/login")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getString("authentication.token")

        given()
            .param("email", email)
            .post("/users/recoverPassword")
            .then()
            .statusCode(204)

        val html =
            mailbox
                .getMailsSentTo(email)
                .map { it.html }
                .first { it.contains("/users/resetPassword?token=") }
        assertTrue(html.contains("/users/resetPassword?token="))
        assertTrue(!html.contains("Password@123"))
        val token = tokenFrom(html)

        given()
            .queryParam("token", token)
            .get("/users/resetPassword")
            .then()
            .statusCode(200)
            .body(containsString("Redefinir senha"))

        given()
            .param("token", token)
            .param("newPassword", newPassword)
            .post("/users/resetPassword")
            .then()
            .statusCode(200)
            .body(containsString("Senha redefinida"))

        given()
            .param("email", email)
            .param("password", password)
            .post("/users/login")
            .then()
            .statusCode(401)

        given()
            .param("email", email)
            .param("password", newPassword)
            .post("/users/login")
            .then()
            .statusCode(200)

        given()
            .header("Authorization", "Bearer $access")
            .param("password", newPassword)
            .param("require2FAForBasicLogin", "false")
            .post("/users/2fa/settings")
            .then()
            .statusCode(401)

        given()
            .param("token", token)
            .param("newPassword", "AnotherPass@123")
            .post("/users/resetPassword")
            .then()
            .statusCode(400)
            .body(containsString("Não foi possível redefinir a senha"))
            .body(not(containsString("violations")))
    }

    @Test
    fun recoverPasswordIsRateLimitedByEmail() {
        val email = "orion.recover.limit@test.com"
        repeat(3) {
            given()
                .param("email", email)
                .post("/users/recoverPassword")
                .then()
                .statusCode(204)
        }

        given()
            .param("email", email)
            .post("/users/recoverPassword")
            .then()
            .statusCode(429)
            .header("Retry-After", notNullValue())
    }

    private fun tokenFrom(html: String): String {
        val marker = "resetPassword?token="
        val start = html.indexOf(marker) + marker.length
        val end = html.indexOfAny(charArrayOf('"', '\'', '<', ' ', '&'), start).let { if (it < 0) html.length else it }
        return URLDecoder.decode(html.substring(start, end), StandardCharsets.UTF_8)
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
