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
import jakarta.ws.rs.core.NewCookie
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.security.SecureRandom
import java.util.Base64

/**
 * Builds HttpOnly session cookies for browser clients.
 */
@ApplicationScoped
class SessionCookies {
    @ConfigProperty(name = "users.session.cookie-secure", defaultValue = "false")
    var cookieSecure: Boolean = false

    @ConfigProperty(name = "users.session.access-lifespan-seconds", defaultValue = "900")
    var accessLifespanSeconds: Int = 900

    @ConfigProperty(name = "users.session.refresh-lifespan-seconds", defaultValue = "604800")
    var refreshLifespanSeconds: Int = 604800

    private val random = SecureRandom()

    fun issue(
        accessToken: String,
        refreshToken: String,
    ): List<NewCookie> {
        val csrf = newCsrf()
        return listOf(
            cookie(ACCESS, accessToken, accessLifespanSeconds, true),
            cookie(REFRESH, refreshToken, refreshLifespanSeconds, true),
            cookie(CSRF, csrf, refreshLifespanSeconds, false),
        )
    }

    fun clear(): List<NewCookie> =
        listOf(
            cookie(ACCESS, "", 0, true),
            cookie(REFRESH, "", 0, true),
            cookie(CSRF, "", 0, false),
        )

    private fun cookie(
        name: String,
        value: String,
        maxAge: Int,
        httpOnly: Boolean,
    ): NewCookie =
        NewCookie
            .Builder(name)
            .value(value)
            .path("/")
            .maxAge(maxAge)
            .httpOnly(httpOnly)
            .secure(cookieSecure)
            .sameSite(NewCookie.SameSite.LAX)
            .build()

    private fun newCsrf(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val ACCESS = "orion_access"
        const val REFRESH = "orion_refresh"
        const val CSRF = "orion_csrf"
        const val CSRF_HEADER = "X-CSRF-Token"
    }
}
