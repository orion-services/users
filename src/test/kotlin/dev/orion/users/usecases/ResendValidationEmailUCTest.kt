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
package dev.orion.users.usecases

import dev.orion.users.application.port.out.UserPersistencePort
import dev.orion.users.application.usecases.ResendValidationEmailUC
import dev.orion.users.domain.model.User
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class ResendValidationEmailUCTest {
    @Test
    @DisplayName("Rejects a blank e-mail")
    fun rejectsBlankEmail() {
        val persistence = InMemoryUserPersistence()
        val uc = ResendValidationEmailUC(persistence)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { uc.resendValidationEmail("") }
        }
        assertEquals(0, persistence.renewCalls)
    }

    @Test
    @DisplayName("Rejects an invalid e-mail")
    fun rejectsInvalidEmail() {
        val persistence = InMemoryUserPersistence()
        val uc = ResendValidationEmailUC(persistence)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { uc.resendValidationEmail("not-an-email") }
        }
        assertEquals(0, persistence.renewCalls)
    }

    @Test
    @DisplayName("Renews the code for a pending account")
    fun renewsPendingAccount() {
        val persistence = InMemoryUserPersistence()
        val pending = pendingUser("pending@example.com")
        persistence.users[pending.email!!] = pending
        val oldCode = pending.emailValidationCode
        val uc = ResendValidationEmailUC(persistence)

        val result = runBlocking { uc.resendValidationEmail(pending.email!!) }

        assertNotNull(result)
        assertEquals(1, persistence.renewCalls)
        assertNotEquals(oldCode, result!!.emailValidationCode)
    }

    @Test
    @DisplayName("Does not resend for an already confirmed account")
    fun skipsConfirmedAccount() {
        val persistence = InMemoryUserPersistence()
        val confirmed = pendingUser("confirmed@example.com")
        confirmed.emailValid = true
        persistence.users[confirmed.email!!] = confirmed
        val uc = ResendValidationEmailUC(persistence)

        val result = runBlocking { uc.resendValidationEmail(confirmed.email!!) }

        assertNull(result)
        assertEquals(0, persistence.renewCalls)
        assertEquals(true, persistence.users[confirmed.email!!]!!.emailValid)
    }

    @Test
    @DisplayName("Does not resend when the account does not exist")
    fun skipsMissingAccount() {
        val persistence = InMemoryUserPersistence()
        val uc = ResendValidationEmailUC(persistence)

        val result = runBlocking { uc.resendValidationEmail("missing@example.com") }

        assertNull(result)
        assertEquals(0, persistence.renewCalls)
    }

    private fun pendingUser(email: String): User {
        val user = User()
        user.name = "Pending"
        user.email = email
        user.emailValid = false
        return user
    }

    private class InMemoryUserPersistence : UserPersistencePort {
        val users = mutableMapOf<String, User>()
        var renewCalls = 0

        override suspend fun createUser(user: User): User = user

        override suspend fun findUserByEmail(email: String): User? = users[email]

        override suspend fun authenticate(
            email: String,
            passwordHash: String,
        ): User? = null

        override suspend fun updateEmail(
            email: String,
            newEmail: String,
        ): User = throw UnsupportedOperationException()

        override suspend fun validateEmail(
            email: String,
            code: String,
        ): User = throw UnsupportedOperationException()

        override suspend fun renewEmailValidationCode(email: String): User? {
            renewCalls++
            val user = users[email] ?: return null
            if (user.emailValid) {
                return null
            }
            user.setEmailValidationCode()
            return user
        }

        override suspend fun changePassword(
            password: String,
            newPassword: String,
            email: String,
        ): User = throw UnsupportedOperationException()

        override suspend fun recoverPassword(email: String): String = throw UnsupportedOperationException()

        override suspend fun setPassword(
            email: String,
            newPasswordHash: String,
        ): User = throw UnsupportedOperationException()

        override suspend fun deleteUser(email: String) = throw UnsupportedOperationException()

        override suspend fun updateUser(user: User): User = throw UnsupportedOperationException()

        override suspend fun listAllUsers(): List<User> = users.values.toList()
    }
}
