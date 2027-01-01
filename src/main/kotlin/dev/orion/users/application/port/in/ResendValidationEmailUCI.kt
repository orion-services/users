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
package dev.orion.users.application.port.`in`

import dev.orion.users.domain.model.User

/** Inbound port: resend the e-mail validation link. */
interface ResendValidationEmailUCI {
    /**
     * Validates the e-mail format and, when the account exists and is still
     * pending, renews the validation code.
     *
     * @return the user with the new code, or `null` when no e-mail should be sent
     * @throws IllegalArgumentException if the e-mail is blank or invalid
     */
    suspend fun resendValidationEmail(email: String): User?
}
