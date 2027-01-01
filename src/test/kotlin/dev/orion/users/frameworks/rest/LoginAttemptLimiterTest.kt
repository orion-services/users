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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class LoginAttemptLimiterTest {
    private lateinit var limiter: LoginAttemptLimiter
    private var now = 1_000_000L

    @BeforeEach
    fun setUp() {
        limiter = LoginAttemptLimiter()
        limiter.windowSeconds = 10
        limiter.loginMaxAccount = 3
        limiter.loginMaxIp = 5
        limiter.twoFactorMaxAccount = 2
        limiter.twoFactorMaxIp = 4
        limiter.progressiveDelayMs = 100
        limiter.clock = { now }
    }

    @Test
    fun blocksAccountAfterMaxLoginFailures() {
        repeat(3) {
            limiter.check(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
            limiter.recordFailure(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
        }
        val error =
            assertThrows(RateLimitedException::class.java) {
                limiter.check(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
            }
        assertEquals(429, error.response.status)
        assertTrue(error.response.getHeaderString("Retry-After").toLong() >= 1)
    }

    @Test
    fun unlocksAccountAfterWindow() {
        repeat(3) {
            limiter.recordFailure(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
        }
        now += 10_001
        limiter.check(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
    }

    @Test
    fun twoFactorLimitIsStricterThanLogin() {
        limiter.recordFailure(LoginAttemptLimiter.Kind.TWO_FACTOR, "1.1.1.1", "user@test.com")
        limiter.recordFailure(LoginAttemptLimiter.Kind.TWO_FACTOR, "1.1.1.1", "user@test.com")
        assertThrows(RateLimitedException::class.java) {
            limiter.check(LoginAttemptLimiter.Kind.TWO_FACTOR, "1.1.1.1", "user@test.com")
        }
        limiter.check(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
    }

    @Test
    fun successClearsAccountFailures() {
        limiter.recordFailure(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
        limiter.recordFailure(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
        limiter.recordSuccess(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
        limiter.check(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
        assertEquals(0, limiter.delayMillis(LoginAttemptLimiter.Kind.LOGIN, "9.9.9.9", "user@test.com"))
    }

    @Test
    fun progressiveDelayGrowsWithFailures() {
        limiter.recordFailure(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
        assertEquals(100, limiter.delayMillis(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com"))
        limiter.recordFailure(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com")
        assertEquals(200, limiter.delayMillis(LoginAttemptLimiter.Kind.LOGIN, "1.1.1.1", "user@test.com"))
    }
}
