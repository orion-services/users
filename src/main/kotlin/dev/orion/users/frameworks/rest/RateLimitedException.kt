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

import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response

/**
 * HTTP 429 returned when login or 2FA attempts exceed the configured window.
 */
class RateLimitedException(
    retryAfterSeconds: Long,
) : WebApplicationException(
        Response
            .status(TOO_MANY_REQUESTS)
            .header("Retry-After", retryAfterSeconds.coerceAtLeast(1).toString())
            .type(MediaType.APPLICATION_JSON)
            .entity(
                mapOf(
                    "violations" to listOf(mapOf("message" to MESSAGE)),
                    "error" to MESSAGE,
                ),
            ).build(),
    ) {
    companion object {
        const val MESSAGE = "Too many attempts"
        const val TOO_MANY_REQUESTS = 429
    }
}
