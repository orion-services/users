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
import org.jboss.logging.Logger
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory sliding-window limiter for password and 2FA attempts.
 * Failures are counted per account and per client IP.
 */
@ApplicationScoped
class LoginAttemptLimiter {
    enum class Kind {
        LOGIN,
        TWO_FACTOR,
        RECOVER,
    }

    @ConfigProperty(name = "users.rate-limit.window-seconds", defaultValue = "900")
    var windowSeconds: Long = 900

    @ConfigProperty(name = "users.rate-limit.login.max-account", defaultValue = "5")
    var loginMaxAccount: Int = 5

    @ConfigProperty(name = "users.rate-limit.login.max-ip", defaultValue = "20")
    var loginMaxIp: Int = 20

    @ConfigProperty(name = "users.rate-limit.2fa.max-account", defaultValue = "3")
    var twoFactorMaxAccount: Int = 3

    @ConfigProperty(name = "users.rate-limit.2fa.max-ip", defaultValue = "10")
    var twoFactorMaxIp: Int = 10

    @ConfigProperty(name = "users.rate-limit.progressive-delay-ms", defaultValue = "250")
    var progressiveDelayMs: Long = 250

    @ConfigProperty(name = "users.rate-limit.recover.max-account", defaultValue = "3")
    var recoverMaxAccount: Int = 3

    @ConfigProperty(name = "users.rate-limit.recover.max-ip", defaultValue = "10")
    var recoverMaxIp: Int = 10

    private val log: Logger = Logger.getLogger(LoginAttemptLimiter::class.java)
    private val accountFailures = ConcurrentHashMap<String, ArrayDeque<Long>>()
    private val ipFailures = ConcurrentHashMap<String, ArrayDeque<Long>>()

    internal var clock: () -> Long = { System.currentTimeMillis() }

    fun check(
        kind: Kind,
        ip: String,
        account: String,
    ) {
        val now = clock()
        val retryAfter = retryAfterSeconds(kind, ip, account, now)
        if (retryAfter > 0) {
            log.warnf(
                "Blocked %s attempt ip=%s account=%s retryAfter=%ds",
                kind.name.lowercase(),
                ip,
                normalizeAccount(account),
                retryAfter,
            )
            throw RateLimitedException(retryAfter)
        }
    }

    fun delayMillis(
        kind: Kind,
        ip: String,
        account: String,
    ): Long {
        val now = clock()
        val failures =
            maxOf(
                count(accountFailures, accountKey(kind, account), now),
                count(ipFailures, ipKey(kind, ip), now),
            )
        if (failures <= 0 || progressiveDelayMs <= 0) {
            return 0
        }
        return (failures * progressiveDelayMs).coerceAtMost(MAX_DELAY_MS)
    }

    fun recordFailure(
        kind: Kind,
        ip: String,
        account: String,
    ) {
        val now = clock()
        add(accountFailures, accountKey(kind, account), now)
        add(ipFailures, ipKey(kind, ip), now)
    }

    fun recordSuccess(
        kind: Kind,
        ip: String,
        account: String,
    ) {
        accountFailures.remove(accountKey(kind, account))
        ipFailures[ipKey(kind, ip)]?.let { prune(it, clock()) }
    }

    fun reset() {
        accountFailures.clear()
        ipFailures.clear()
    }

    private fun retryAfterSeconds(
        kind: Kind,
        ip: String,
        account: String,
        now: Long,
    ): Long {
        val accountRetry = retryAfter(accountFailures, accountKey(kind, account), maxAccount(kind), now)
        val ipRetry = retryAfter(ipFailures, ipKey(kind, ip), maxIp(kind), now)
        return maxOf(accountRetry, ipRetry)
    }

    private fun retryAfter(
        store: ConcurrentHashMap<String, ArrayDeque<Long>>,
        key: String,
        max: Int,
        now: Long,
    ): Long {
        val stamps = store[key] ?: return 0
        synchronized(stamps) {
            prune(stamps, now)
            if (stamps.size < max) {
                return 0
            }
            val oldest = stamps.first()
            val remainingMs = windowMillis() - (now - oldest)
            return ((remainingMs + 999) / 1000).coerceAtLeast(1)
        }
    }

    private fun count(
        store: ConcurrentHashMap<String, ArrayDeque<Long>>,
        key: String,
        now: Long,
    ): Int {
        val stamps = store[key] ?: return 0
        synchronized(stamps) {
            prune(stamps, now)
            return stamps.size
        }
    }

    private fun add(
        store: ConcurrentHashMap<String, ArrayDeque<Long>>,
        key: String,
        now: Long,
    ) {
        val stamps = store.computeIfAbsent(key) { ArrayDeque() }
        synchronized(stamps) {
            prune(stamps, now)
            stamps.addLast(now)
        }
    }

    private fun prune(
        stamps: ArrayDeque<Long>,
        now: Long,
    ) {
        val cutoff = now - windowMillis()
        while (stamps.isNotEmpty() && stamps.first() <= cutoff) {
            stamps.removeFirst()
        }
    }

    private fun windowMillis(): Long = windowSeconds.coerceAtLeast(1) * 1000

    private fun maxAccount(kind: Kind): Int =
        when (kind) {
            Kind.TWO_FACTOR -> twoFactorMaxAccount
            Kind.RECOVER -> recoverMaxAccount
            Kind.LOGIN -> loginMaxAccount
        }

    private fun maxIp(kind: Kind): Int =
        when (kind) {
            Kind.TWO_FACTOR -> twoFactorMaxIp
            Kind.RECOVER -> recoverMaxIp
            Kind.LOGIN -> loginMaxIp
        }

    private fun accountKey(
        kind: Kind,
        account: String,
    ): String = "${kind.name}:${normalizeAccount(account)}"

    private fun ipKey(
        kind: Kind,
        ip: String,
    ): String = "${kind.name}:$ip"

    private fun normalizeAccount(account: String): String = account.trim().lowercase()

    companion object {
        private const val MAX_DELAY_MS = 2000L
    }
}
