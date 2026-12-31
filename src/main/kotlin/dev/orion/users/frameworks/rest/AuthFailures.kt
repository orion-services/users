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

import dev.orion.users.domain.model.EmailNotValidatedException
import jakarta.ws.rs.core.Response

/**
 * Maps authentication failures to HTTP errors, preserving 403 when the
 * password is correct but the e-mail is still pending confirmation.
 */
fun authenticationFailure(
    error: Throwable,
    defaultMessage: String,
    defaultStatus: Response.Status = Response.Status.UNAUTHORIZED,
): ServiceException {
    val pending = findEmailNotValidated(error)
    if (pending != null) {
        return ServiceException(EmailNotValidatedException.MESSAGE, Response.Status.FORBIDDEN)
    }
    return ServiceException(error.message ?: defaultMessage, defaultStatus)
}

private fun findEmailNotValidated(error: Throwable): EmailNotValidatedException? {
    var current: Throwable? = error
    val seen = mutableSetOf<Throwable>()
    while (current != null && seen.add(current)) {
        if (current is EmailNotValidatedException) {
            return current
        }
        current = current.cause
    }
    return null
}
