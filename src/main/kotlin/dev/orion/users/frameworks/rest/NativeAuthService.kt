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

import dev.orion.users.adapters.gateways.entities.AuthorizationCodeEntity
import dev.orion.users.adapters.gateways.repository.AuthorizationCodeRepository
import dev.orion.users.adapters.presenters.AuthenticationDTO
import dev.orion.users.application.port.out.UserPersistencePort
import io.quarkus.hibernate.reactive.panache.Panache
import io.smallrye.mutiny.coroutines.awaitSuspending
import jakarta.enterprise.context.ApplicationScoped
import jakarta.inject.Inject
import org.apache.commons.codec.digest.DigestUtils
import org.eclipse.microprofile.config.inject.ConfigProperty
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Authorization Code + PKCE support for native clients.
 */
@ApplicationScoped
class NativeAuthService {
    @Inject
    lateinit var codes: AuthorizationCodeRepository

    @Inject
    lateinit var userPersistence: UserPersistencePort

    @Inject
    lateinit var sessionService: SessionService

    @ConfigProperty(name = "users.oauth.client-ids", defaultValue = "bella-vscode")
    lateinit var clientIds: String

    @ConfigProperty(
        name = "users.oauth.redirect-uris",
        defaultValue = "vscode://orion-services.bella-vscode,http://127.0.0.1,http://localhost",
    )
    lateinit var redirectUris: String

    @ConfigProperty(name = "users.oauth.code-ttl-seconds", defaultValue = "60")
    var codeTtlSeconds: Long = 60

    private val random = SecureRandom()

    fun validateAuthorizeRequest(
        responseType: String?,
        clientId: String?,
        redirectUri: String?,
        codeChallenge: String?,
        codeChallengeMethod: String?,
    ) {
        if (responseType != "code") {
            throw IllegalArgumentException("Unsupported response type")
        }
        if (clientId.isNullOrBlank() || !allowedClients().contains(clientId)) {
            throw IllegalArgumentException("Unknown client")
        }
        if (redirectUri.isNullOrBlank() || !isAllowedRedirect(redirectUri)) {
            throw IllegalArgumentException("Invalid redirect URI")
        }
        if (codeChallenge.isNullOrBlank() || codeChallengeMethod != "S256") {
            throw IllegalArgumentException("PKCE S256 is required")
        }
    }

    suspend fun issueCode(
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        email: String,
    ): String {
        val raw = newCode()
        val entity = AuthorizationCodeEntity()
        entity.codeHash = DigestUtils.sha256Hex(raw)
        entity.clientId = clientId
        entity.redirectUri = redirectUri
        entity.codeChallenge = codeChallenge
        entity.userEmail = email
        entity.expiresAtEpochMs = System.currentTimeMillis() + codeTtlSeconds.coerceAtLeast(1) * 1000
        entity.used = false
        Panache.withTransaction { entity.persist<AuthorizationCodeEntity>() }.awaitSuspending()
        return raw
    }

    suspend fun exchange(
        clientId: String,
        redirectUri: String,
        code: String,
        codeVerifier: String,
    ): AuthenticationDTO {
        if (clientId.isBlank() || !allowedClients().contains(clientId)) {
            throw IllegalArgumentException("Unknown client")
        }
        if (!isAllowedRedirect(redirectUri)) {
            throw IllegalArgumentException("Invalid redirect URI")
        }
        val entity =
            Panache
                .withSession {
                    codes.find("codeHash", DigestUtils.sha256Hex(code)).firstResult()
                }.awaitSuspending()
                ?: throw IllegalArgumentException("Invalid authorization code")
        if (entity.used || entity.expiresAtEpochMs <= System.currentTimeMillis()) {
            throw IllegalArgumentException("Invalid authorization code")
        }
        if (entity.clientId != clientId || entity.redirectUri != redirectUri) {
            throw IllegalArgumentException("Invalid authorization code")
        }
        if (!pkceMatches(codeVerifier, entity.codeChallenge)) {
            throw IllegalArgumentException("Invalid authorization code")
        }
        entity.used = true
        Panache.withTransaction { entity.persist<AuthorizationCodeEntity>() }.awaitSuspending()
        val user =
            userPersistence.findUserByEmail(entity.userEmail)
                ?: throw IllegalArgumentException("Invalid authorization code")
        return sessionService.issue(user)
    }

    fun redirectWithCode(
        redirectUri: String,
        code: String,
        state: String?,
    ): String {
        val separator = if (redirectUri.contains("?")) "&" else "?"
        val encodedCode = java.net.URLEncoder.encode(code, Charsets.UTF_8)
        val builder = StringBuilder(redirectUri).append(separator).append("code=").append(encodedCode)
        if (!state.isNullOrBlank()) {
            builder.append("&state=").append(java.net.URLEncoder.encode(state, Charsets.UTF_8))
        }
        return builder.toString()
    }

    private fun allowedClients(): Set<String> =
        clientIds
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    private fun isAllowedRedirect(redirectUri: String): Boolean {
        val allowed =
            redirectUris
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        return allowed.any { prefix ->
            redirectUri == prefix ||
                redirectUri.startsWith("$prefix/") ||
                redirectUri.startsWith("$prefix?") ||
                loopbackMatch(prefix, redirectUri)
        }
    }

    private fun loopbackMatch(
        prefix: String,
        redirectUri: String,
    ): Boolean {
        if (prefix != "http://127.0.0.1" && prefix != "http://localhost") {
            return false
        }
        return try {
            val uri = URI(redirectUri)
            uri.scheme == "http" && (uri.host == "127.0.0.1" || uri.host == "localhost")
        } catch (_: Exception) {
            false
        }
    }

    private fun pkceMatches(
        verifier: String,
        challenge: String,
    ): Boolean {
        if (verifier.length < 43 || verifier.length > 128) {
            return false
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val computed = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        return MessageDigest.isEqual(computed.toByteArray(), challenge.toByteArray())
    }

    private fun newCode(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
