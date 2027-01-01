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
package dev.orion.users.application.port.out

import dev.orion.users.domain.model.User

/**
 * Outbound port: persistence for users.
 * Pure Kotlin — no framework types in the contract.
 */
interface UserPersistencePort {
    suspend fun createUser(user: User): User

    suspend fun findUserByEmail(email: String): User?

    suspend fun authenticate(
        email: String,
        passwordHash: String,
    ): User?

    suspend fun updateEmail(
        email: String,
        newEmail: String,
    ): User

    suspend fun validateEmail(
        email: String,
        code: String,
    ): User

    /**
     * Renews the e-mail validation code for a pending account.
     *
     * @return the user with the new code, or `null` when the e-mail does not
     * exist or the account is already validated
     */
    suspend fun renewEmailValidationCode(email: String): User?

    suspend fun changePassword(
        password: String,
        newPassword: String,
        email: String,
    ): User

    suspend fun recoverPassword(email: String): String

    suspend fun setPassword(
        email: String,
        newPasswordHash: String,
    ): User

    suspend fun deleteUser(email: String)

    suspend fun updateUser(user: User): User

    suspend fun listAllUsers(): List<User>
}
