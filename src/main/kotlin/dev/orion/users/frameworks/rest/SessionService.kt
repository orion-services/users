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

import dev.orion.users.adapters.controllers.BasicController
import dev.orion.users.adapters.gateways.entities.RefreshSessionEntity
import dev.orion.users.adapters.gateways.entities.RevokedAccessTokenEntity
import dev.orion.users.adapters.gateways.entities.UserEntity
import dev.orion.users.adapters.gateways.repository.RefreshSessionRepository
import dev.orion.users.adapters.out.persistence.UserEntityMapper
import dev.orion.users.adapters.out.persistence.UserPersistenceAdapter
import dev.orion.users.adapters.presenters.AuthenticationDTO
import dev.orion.users.application.port.out.UserPersistencePort
import dev.orion.users.domain.model.User
import io.quarkus.hibernate.reactive.panache.Panache
import io.smallrye.mutiny.Uni
import io.smallrye.mutiny.coroutines.awaitSuspending
import jakarta.enterprise.context.ApplicationScoped
import jakarta.inject.Inject
import org.apache.commons.codec.digest.DigestUtils
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * Issues short-lived access tokens and rotating refresh sessions.
 */
@ApplicationScoped
class SessionService {
    @Inject
    lateinit var tokens: BasicController

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Inject
    lateinit var mapper: UserEntityMapper

    @Inject
    lateinit var refreshSessions: RefreshSessionRepository

    @Inject
    lateinit var users: UserPersistenceAdapter

    @ConfigProperty(name = "users.session.access-lifespan-seconds", defaultValue = "900")
    var accessLifespanSeconds: Long = 900

    @ConfigProperty(name = "users.session.refresh-lifespan-seconds", defaultValue = "604800")
    var refreshLifespanSeconds: Long = 604800

    private val random = SecureRandom()
    private val revokedJtis = java.util.concurrent.ConcurrentHashMap<String, Long>()

    suspend fun issue(user: User): AuthenticationDTO {
        val jti = UUID.randomUUID().toString()
        val access = tokens.generateJWT(user, jti, accessLifespanSeconds)
        val refresh = newRefreshToken()
        persistRefresh(user.email ?: "", refresh, jti)
        val dto = AuthenticationDTO()
        dto.user = mapper.toEntity(user)
        dto.token = access
        dto.refreshToken = refresh
        dto.expiresIn = accessLifespanSeconds
        return dto
    }

    suspend fun rotate(refreshToken: String): AuthenticationDTO {
        val current = findRefresh(refreshToken) ?: throw IllegalArgumentException("Invalid refresh token")
        if (current.revoked || current.expiresAtEpochMs <= System.currentTimeMillis()) {
            throw IllegalArgumentException("Invalid refresh token")
        }
        current.revoked = true
        Panache.withTransaction { current.persist<RefreshSessionEntity>() }.awaitSuspending()
        revokeJti(current.accessJti, System.currentTimeMillis() + accessLifespanSeconds * 1000)
        val user =
            userPersistence.findUserByEmail(current.userEmail)
                ?: throw IllegalArgumentException("Invalid refresh token")
        return issue(user)
    }

    suspend fun logout(
        refreshToken: String?,
        accessJti: String?,
    ) {
        if (!refreshToken.isNullOrBlank()) {
            val current = findRefresh(refreshToken)
            if (current != null) {
                current.revoked = true
                Panache.withTransaction { current.persist<RefreshSessionEntity>() }.awaitSuspending()
                revokeJti(current.accessJti, System.currentTimeMillis() + accessLifespanSeconds * 1000)
            }
        }
        if (!accessJti.isNullOrBlank()) {
            revokeJti(accessJti, System.currentTimeMillis() + accessLifespanSeconds * 1000)
        }
    }

    suspend fun revokeAll(email: String) {
        val user = userPersistence.findUserByEmail(email) ?: return
        user.sessionVersion += 1
        userPersistence.updateUser(user)
        Panache
            .withTransaction {
                refreshSessions.update("revoked = true where userEmail = ?1", email)
            }.awaitSuspending()
    }

    fun isAccessRevoked(jti: String?): Boolean {
        if (jti.isNullOrBlank()) {
            return false
        }
        val expiresAt = revokedJtis[jti] ?: return false
        if (expiresAt <= System.currentTimeMillis()) {
            revokedJtis.remove(jti)
            return false
        }
        return true
    }

    fun isAccessSessionCurrentUni(token: String): Uni<Boolean> {
        val jti = accessJti(token)
        if (isAccessRevoked(jti)) {
            return Uni.createFrom().item(false)
        }
        val email = claim(token, "email") ?: claim(token, "upn") ?: return Uni.createFrom().item(true)
        val version = claim(token, "sessionVersion")?.toIntOrNull() ?: return Uni.createFrom().item(true)
        return Panache.withSession {
            users.find("email", email).firstResult<UserEntity>().map { entity ->
                entity != null && entity.sessionVersion == version
            }
        }
    }

    fun accessJti(token: String): String? = claim(token, "jti")

    private fun claim(
        token: String,
        name: String,
    ): String? =
        try {
            val payload = token.split(".")[1]
            val json = String(Base64.getUrlDecoder().decode(payload))
            Regex("\"$name\"\\s*:\\s*\"?([^\",}]+)\"?").find(json)?.groupValues?.get(1)
        } catch (_: Exception) {
            null
        }

    private suspend fun persistRefresh(
        email: String,
        refreshToken: String,
        jti: String,
    ) {
        val entity = RefreshSessionEntity()
        entity.tokenHash = DigestUtils.sha256Hex(refreshToken)
        entity.userEmail = email
        entity.accessJti = jti
        entity.expiresAtEpochMs = System.currentTimeMillis() + refreshLifespanSeconds * 1000
        entity.revoked = false
        Panache.withTransaction { entity.persist<RefreshSessionEntity>() }.awaitSuspending()
    }

    private suspend fun findRefresh(refreshToken: String): RefreshSessionEntity? {
        val hash = DigestUtils.sha256Hex(refreshToken)
        return Panache
            .withSession {
                refreshSessions.find("tokenHash", hash).firstResult()
            }.awaitSuspending()
    }

    private suspend fun revokeJti(
        jti: String,
        expiresAt: Long,
    ) {
        val entity = RevokedAccessTokenEntity()
        if (revokedJtis.containsKey(jti)) {
            return
        }
        entity.jti = jti
        entity.expiresAtEpochMs = expiresAt
        revokedJtis[jti] = expiresAt
        Panache.withTransaction { entity.persist<RevokedAccessTokenEntity>() }.awaitSuspending()
    }

    private fun newRefreshToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
