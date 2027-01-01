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
import org.hamcrest.CoreMatchers.not
import org.hamcrest.CoreMatchers.notNullValue
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

@QuarkusTest
class NativeAuthIT {
    private val password = "Password@123"
    private val redirectUri = "http://localhost/callback"
    private val verifier = "a".repeat(64)

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Test
    fun authorizationCodePkceIssuesShortLivedTokens() {
        val email = "orion.native.pkce@test.com"
        createConfirmedUser("Orion Native Pkce", email)
        val challenge = challenge(verifier)

        given()
            .queryParam("response_type", "code")
            .queryParam("client_id", "bella-vscode")
            .queryParam("redirect_uri", redirectUri)
            .queryParam("code_challenge", challenge)
            .queryParam("code_challenge_method", "S256")
            .queryParam("state", "xyz")
            .get("/oauth/authorize")
            .then()
            .statusCode(200)
            .body(containsString("Entrar"))
            .body(containsString("https://orion-services.dev/assets/img/icon1.png"))
            .body(containsString("action=\"authorize\""))
            .body(containsString("Você pode fechar esta aba"))
            .body(not(containsString("action=\"/oauth/authorize\"")))

        val completion =
            given()
                .redirects()
                .follow(false)
                .param("response_type", "code")
                .param("client_id", "bella-vscode")
                .param("redirect_uri", redirectUri)
                .param("code_challenge", challenge)
                .param("code_challenge_method", "S256")
                .param("state", "xyz")
                .param("email", email)
                .param("password", password)
                .post("/oauth/authorize")
                .then()
                .statusCode(200)
                .body(containsString("Login concluído"))
                .body(containsString("O VS Code foi chamado. Você pode fechar esta aba."))
                .extract()
                .asString()

        val location = callbackUrl(completion)
        assertTrue(location.startsWith("$redirectUri?"))
        val params = query(location)
        assertTrue(params["state"] == "xyz")
        val code = params["code"] ?: throw AssertionError("missing code")

        val tokens =
            given()
                .param("grant_type", "authorization_code")
                .param("client_id", "bella-vscode")
                .param("redirect_uri", redirectUri)
                .param("code", code)
                .param("code_verifier", verifier)
                .post("/oauth/token")
                .then()
                .statusCode(200)
                .body("access_token", notNullValue())
                .body("refresh_token", notNullValue())
                .body("expires_in", notNullValue())
                .extract()

        val refresh = tokens.jsonPath().getString("refresh_token")
        val rotated =
            given()
                .param("grant_type", "refresh_token")
                .param("refresh_token", refresh)
                .post("/oauth/token")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getString("refresh_token")
        assertNotEquals(refresh, rotated)

        given()
            .param("grant_type", "authorization_code")
            .param("client_id", "bella-vscode")
            .param("redirect_uri", redirectUri)
            .param("code", code)
            .param("code_verifier", verifier)
            .post("/oauth/token")
            .then()
            .statusCode(400)
    }

    @Test
    fun rejectsUnknownRedirectAndWrongVerifier() {
        given()
            .queryParam("response_type", "code")
            .queryParam("client_id", "bella-vscode")
            .queryParam("redirect_uri", "https://evil.example/callback")
            .queryParam("code_challenge", challenge(verifier))
            .queryParam("code_challenge_method", "S256")
            .get("/oauth/authorize")
            .then()
            .statusCode(400)
            .body(containsString("Não foi possível entrar"))

        val email = "orion.native.verifier@test.com"
        createConfirmedUser("Orion Native Verifier", email)
        val completion =
            given()
                .redirects()
                .follow(false)
                .param("response_type", "code")
                .param("client_id", "bella-vscode")
                .param("redirect_uri", redirectUri)
                .param("code_challenge", challenge(verifier))
                .param("code_challenge_method", "S256")
                .param("email", email)
                .param("password", password)
                .post("/oauth/authorize")
                .then()
                .statusCode(200)
                .extract()
                .asString()
        val code = query(callbackUrl(completion))["code"] ?: throw AssertionError("missing code")

        given()
            .param("grant_type", "authorization_code")
            .param("client_id", "bella-vscode")
            .param("redirect_uri", redirectUri)
            .param("code", code)
            .param("code_verifier", "b".repeat(64))
            .post("/oauth/token")
            .then()
            .statusCode(400)
    }

    private fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun callbackUrl(html: String): String {
        val marker = "href=\""
        var from = 0
        while (true) {
            val start = html.indexOf(marker, from)
            if (start < 0) {
                throw AssertionError("missing callback link")
            }
            val valueStart = start + marker.length
            val end = html.indexOf('"', valueStart)
            val value = html.substring(valueStart, end).replace("&amp;", "&")
            if (value.contains("code=")) {
                return value
            }
            from = end + 1
        }
    }

    private fun query(location: String): Map<String, String> {
        val query = URI(location).query ?: return emptyMap()
        return query.split("&").associate {
            val parts = it.split("=", limit = 2)
            parts[0] to java.net.URLDecoder.decode(parts.getOrElse(1) { "" }, Charsets.UTF_8)
        }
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
