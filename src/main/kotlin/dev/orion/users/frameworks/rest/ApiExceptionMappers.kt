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

import jakarta.validation.ConstraintViolationException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.Response
import jakarta.ws.rs.ext.ExceptionMapper
import jakarta.ws.rs.ext.Provider

/**
 * Returns generic JSON errors without parameter names or stack traces.
 */
@Provider
class ConstraintViolationExceptionMapper : ExceptionMapper<ConstraintViolationException> {
    override fun toResponse(exception: ConstraintViolationException): Response =
        Response
            .status(Response.Status.BAD_REQUEST)
            .type(MediaType.APPLICATION_JSON)
            .entity(mapOf("error" to "Invalid request"))
            .build()
}

@Provider
class FallbackExceptionMapper : ExceptionMapper<Exception> {
    override fun toResponse(exception: Exception): Response {
        if (exception is WebApplicationException) {
            val original = exception.response
            if (original.hasEntity() && original.mediaType != null) {
                return original
            }
            val status = original.status
            val message =
                when (status) {
                    401 -> "Unauthorized"
                    403 -> "Forbidden"
                    404 -> "Not found"
                    else -> "Request failed"
                }
            return Response
                .status(status)
                .type(MediaType.APPLICATION_JSON)
                .entity(mapOf("error" to message))
                .build()
        }
        return Response
            .status(Response.Status.INTERNAL_SERVER_ERROR)
            .type(MediaType.APPLICATION_JSON)
            .entity(mapOf("error" to "Internal server error"))
            .build()
    }
}
