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
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.not
import org.hamcrest.CoreMatchers.nullValue
import org.junit.jupiter.api.Test

@QuarkusTest
class HardeningIT {
    private val password = "Password@123"

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Test
    fun corsAllowsConfiguredOriginAndRejectsUnknownOrigin() {
        given()
            .header("Origin", "http://localhost:5173")
            .get("/users/list")
            .then()
            .header("Access-Control-Allow-Origin", equalTo("http://localhost:5173"))
            .header("Access-Control-Allow-Credentials", equalTo("true"))

        given()
            .header("Origin", "https://evil.example")
            .get("/users/list")
            .then()
            .header("Access-Control-Allow-Origin", nullValue())
    }

    @Test
    fun validationErrorsAreGenericJson() {
        given()
            .param("email", "orion.hardening@test.com")
            .post("/users/login")
            .then()
            .statusCode(400)
            .contentType(containsString("json"))
            .body(containsString("Invalid request"))
            .body(not(containsString("login.arg")))
            .body(not(containsString("password")))
    }

    @Test
    fun adminEndpointsRejectAnonymousAndUserTokens() {
        val email = "orion.hardening.user@test.com"
        createConfirmedUser("Orion Hardening User", email)
        val userToken =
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
            .get("/users/list")
            .then()
            .statusCode(401)

        given()
            .header("Authorization", "Bearer $userToken")
            .get("/users/list")
            .then()
            .statusCode(403)

        given()
            .header("Authorization", "Bearer $userToken")
            .queryParam("email", email)
            .get("/users/by-email")
            .then()
            .statusCode(403)

        given()
            .header("Authorization", "Bearer $userToken")
            .param("email", email)
            .post("/users/delete")
            .then()
            .statusCode(403)

        val adminToken =
            given()
                .param("email", "admin@orion.dev")
                .param("password", "orionadmin")
                .post("/users/login")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getString("authentication.token")

        given()
            .header("Authorization", "Bearer $adminToken")
            .get("/users/list")
            .then()
            .statusCode(200)

        given()
            .get("/dashboard")
            .then()
            .statusCode(401)

        given()
            .header("Authorization", "Bearer $userToken")
            .get("/dashboard")
            .then()
            .statusCode(403)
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
