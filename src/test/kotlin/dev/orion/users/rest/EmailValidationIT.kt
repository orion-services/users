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

import io.quarkus.mailer.MockMailbox
import io.quarkus.test.junit.QuarkusTest
import io.restassured.RestAssured.given
import jakarta.inject.Inject
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.not
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

@QuarkusTest
class EmailValidationIT {
    private val password = "Password@123"

    @Inject
    lateinit var mailbox: MockMailbox

    @BeforeEach
    fun clearMailbox() {
        mailbox.clear()
    }

    @Test
    fun confirmationLinkEncodesPlusAddressAndShowsFriendlyPage() {
        val email = "orion+tag@test.com"
        given()
            .param("name", "Orion Plus Tag")
            .param("email", email)
            .param("password", password)
            .post("/users/create")
            .then()
            .statusCode(200)

        val html = mailbox.getMailsSentTo(email).first().html
        assertTrue(html.contains("email=orion%2Btag%40test.com") || html.contains("email=orion%2Btag@test.com"))

        val params = queryParams(extractLink(html))

        given()
            .queryParam("email", params["email"])
            .queryParam("code", params["code"])
            .queryParam("returnUrl", params["returnUrl"])
            .get("/users/validateEmail")
            .then()
            .statusCode(200)
            .body(containsString("E-mail validado"))
            .body(containsString("https://orion-services.dev/assets/img/icon1.png"))
            .body(containsString("Você pode fechar esta aba"))
            .body(containsString("Volte à interface web para entrar"))
            .body(not(containsString("VS Code")))
            .body(not(containsString("Entrar")))
            .body(not(containsString("violations")))
    }

    @Test
    fun invalidConfirmationShowsFriendlyHtmlError() {
        given()
            .queryParam("email", "missing@test.com")
            .queryParam("code", "not-a-code")
            .get("/users/validateEmail")
            .then()
            .statusCode(400)
            .body(containsString("Não foi possível validar o e-mail"))
            .body(containsString("https://orion-services.dev/assets/img/icon1.png"))
            .body(not(containsString("violations")))
            .body(not(containsString("Invalid e-mail or code")))
    }

    @Test
    fun confirmationPageDoesNotFollowReturnUrl() {
        val email = "orion.returnurl@test.com"
        given()
            .param("name", "Orion Return Url")
            .param("email", email)
            .param("password", password)
            .post("/users/create")
            .then()
            .statusCode(200)

        val html = mailbox.getMailsSentTo(email).first().html
        val params = queryParams(extractLink(html))

        given()
            .queryParam("email", params["email"])
            .queryParam("code", params["code"])
            .queryParam("returnUrl", "https://evil.example/phish")
            .get("/users/validateEmail")
            .then()
            .statusCode(200)
            .body(containsString("E-mail validado"))
            .body(not(containsString("evil.example")))
            .body(not(containsString("http://localhost:8080/test")))
            .body(not(containsString("Entrar")))
    }

    private fun extractLink(html: String): String {
        val marker = "href=\""
        val start = html.indexOf(marker)
        val from = start + marker.length
        val end = html.indexOf('"', from)
        return html.substring(from, end).replace("&amp;", "&")
    }

    private fun queryParams(link: String): Map<String, String> {
        val query = link.substringAfter('?', "")
        return query.split("&").associate {
            val parts = it.split("=", limit = 2)
            decodeQueryValue(parts[0]) to decodeQueryValue(parts.getOrElse(1) { "" })
        }
    }

    private fun decodeQueryValue(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8)
}
