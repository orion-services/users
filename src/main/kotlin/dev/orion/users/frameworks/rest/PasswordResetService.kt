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

import dev.orion.users.adapters.gateways.entities.PasswordResetTokenEntity
import dev.orion.users.adapters.gateways.repository.PasswordResetTokenRepository
import io.quarkus.hibernate.reactive.panache.Panache
import io.smallrye.mutiny.coroutines.awaitSuspending
import jakarta.enterprise.context.ApplicationScoped
import jakarta.inject.Inject
import org.apache.commons.codec.digest.DigestUtils
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.security.SecureRandom
import java.util.Base64

/**
 * Issues and consumes one-time password reset tokens.
 */
@ApplicationScoped
class PasswordResetService {
    @Inject
    lateinit var tokens: PasswordResetTokenRepository

    @ConfigProperty(name = "users.password.reset.ttl-seconds", defaultValue = "900")
    var ttlSeconds: Long = 900

    private val random = SecureRandom()

    suspend fun issue(email: String): String {
        Panache
            .withTransaction {
                tokens.update("used = true where userEmail = ?1 and used = false", email)
            }.awaitSuspending()
        val raw = newToken()
        val entity = PasswordResetTokenEntity()
        entity.tokenHash = DigestUtils.sha256Hex(raw)
        entity.userEmail = email
        entity.expiresAtEpochMs = System.currentTimeMillis() + ttlSeconds.coerceAtLeast(1) * 1000
        entity.used = false
        Panache.withTransaction { entity.persist<PasswordResetTokenEntity>() }.awaitSuspending()
        return raw
    }

    suspend fun consume(rawToken: String): String {
        if (rawToken.isBlank()) {
            throw IllegalArgumentException("Invalid reset token")
        }
        val hash = DigestUtils.sha256Hex(rawToken)
        val entity =
            Panache
                .withSession {
                    tokens.find("tokenHash", hash).firstResult()
                }.awaitSuspending()
                ?: throw IllegalArgumentException("Invalid reset token")
        if (entity.used || entity.expiresAtEpochMs <= System.currentTimeMillis()) {
            throw IllegalArgumentException("Invalid reset token")
        }
        entity.used = true
        Panache.withTransaction { entity.persist<PasswordResetTokenEntity>() }.awaitSuspending()
        return entity.userEmail
    }

    suspend fun peekValid(rawToken: String): Boolean {
        if (rawToken.isBlank()) {
            return false
        }
        val hash = DigestUtils.sha256Hex(rawToken)
        val entity =
            Panache
                .withSession {
                    tokens.find("tokenHash", hash).firstResult()
                }.awaitSuspending() ?: return false
        return !entity.used && entity.expiresAtEpochMs > System.currentTimeMillis()
    }

    private fun newToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
