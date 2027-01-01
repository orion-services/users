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
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Short-lived, single-use challenges issued after a successful first factor.
 */
@ApplicationScoped
class TwoFactorChallengeStore {
    enum class Factor {
        BASIC,
        SOCIAL,
    }

    data class Challenge(
        val email: String,
        val factor: Factor,
        val expiresAt: Long,
    )

    @ConfigProperty(name = "users.2fa.challenge-ttl-seconds", defaultValue = "300")
    var ttlSeconds: Long = 300

    private val challenges = ConcurrentHashMap<String, Challenge>()
    private val random = SecureRandom()

    internal var clock: () -> Long = { System.currentTimeMillis() }

    fun issue(
        email: String,
        factor: Factor,
    ): String {
        purgeExpired()
        val token = newToken()
        challenges[token] =
            Challenge(
                email = email.trim().lowercase(),
                factor = factor,
                expiresAt = clock() + ttlSeconds.coerceAtLeast(1) * 1000,
            )
        return token
    }

    fun requireValid(
        token: String,
        expected: Factor,
    ): Challenge {
        if (token.isBlank()) {
            throw IllegalArgumentException("Invalid 2FA challenge")
        }
        val challenge = challenges[token] ?: throw IllegalArgumentException("Invalid 2FA challenge")
        if (challenge.expiresAt <= clock() || challenge.factor != expected) {
            challenges.remove(token)
            throw IllegalArgumentException("Invalid 2FA challenge")
        }
        return challenge
    }

    fun invalidate(token: String) {
        challenges.remove(token)
    }

    fun reset() {
        challenges.clear()
    }

    private fun purgeExpired() {
        val now = clock()
        challenges.entries.removeIf { it.value.expiresAt <= now }
    }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
