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
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

@QuarkusTest
class SessionIT {
    private val password = "Password@123"

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Test
    fun loginCanIssueHttpOnlyCookiesAndLogoutRevokesAccess() {
        val email = "orion.session.cookie@test.com"
        createConfirmedUser("Orion Session Cookie", email)

        val login =
            given()
                .param("email", email)
                .param("password", password)
                .param("session", "cookie")
                .post("/users/login")
                .then()
                .statusCode(200)
                .cookie("orion_access", notNullValue())
                .cookie("orion_refresh", notNullValue())
                .extract()

        val access = login.jsonPath().getString("authentication.token")
        val refresh = login.jsonPath().getString("authentication.refreshToken")
        assertNotNull(access)
        assertNotNull(refresh)
        val accessCookie = login.detailedCookie("orion_access")
        assertNotNull(accessCookie)
        org.junit.jupiter.api.Assertions
            .assertTrue(accessCookie.isHttpOnly)

        given()
            .header("Authorization", "Bearer $access")
            .param("password", password)
            .param("require2FAForBasicLogin", "false")
            .post("/users/2fa/settings")
            .then()
            .statusCode(200)

        given()
            .header("Authorization", "Bearer $access")
            .param("refreshToken", refresh)
            .post("/users/logout")
            .then()
            .statusCode(204)

        given()
            .header("Authorization", "Bearer $access")
            .param("password", password)
            .param("require2FAForBasicLogin", "false")
            .post("/users/2fa/settings")
            .then()
            .statusCode(401)
    }

    @Test
    fun refreshRotatesToken() {
        val email = "orion.session.refresh@test.com"
        createConfirmedUser("Orion Session Refresh", email)

        val login =
            given()
                .param("email", email)
                .param("password", password)
                .post("/users/login")
                .then()
                .statusCode(200)
                .body("authentication.refreshToken", notNullValue())
                .extract()

        val firstRefresh = login.jsonPath().getString("authentication.refreshToken")
        val rotated =
            given()
                .param("refreshToken", firstRefresh)
                .post("/users/refresh")
                .then()
                .statusCode(200)
                .extract()

        val secondRefresh = rotated.jsonPath().getString("authentication.refreshToken")
        assertNotNull(secondRefresh)
        assertNotEquals(firstRefresh, secondRefresh)

        given()
            .param("refreshToken", firstRefresh)
            .post("/users/refresh")
            .then()
            .statusCode(401)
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
