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
package dev.orion.users.application.usecases

import dev.orion.users.application.port.`in`.ResendValidationEmailUCI
import dev.orion.users.application.port.out.UserPersistencePort
import dev.orion.users.domain.model.User
import jakarta.enterprise.context.ApplicationScoped
import jakarta.inject.Inject
import org.apache.commons.validator.routines.EmailValidator

@ApplicationScoped
open class ResendValidationEmailUC
    @Inject
    constructor(
        private val userPersistence: UserPersistencePort,
    ) : ResendValidationEmailUCI {
        override suspend fun resendValidationEmail(email: String): User? {
            if (email.isBlank() || !EmailValidator.getInstance().isValid(email)) {
                throw IllegalArgumentException("Blank arguments or invalid e-mail")
            }
            val user = userPersistence.findUserByEmail(email) ?: return null
            if (user.emailValid) {
                return null
            }
            return userPersistence.renewEmailValidationCode(email)
        }
    }
