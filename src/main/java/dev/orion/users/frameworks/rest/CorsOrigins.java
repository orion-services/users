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
package dev.orion.users.frameworks.rest;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Explicit CORS origin allowlist. Credentials are only echoed for listed origins.
 */
@ApplicationScoped
public class CorsOrigins {

    public static final String ALLOW_HEADERS =
            "origin, content-type, accept, authorization, x-requested-with, x-csrf-token";
    public static final String ALLOW_METHODS = "GET, POST, PUT, DELETE, OPTIONS, HEAD, PATCH";

    @ConfigProperty(
            name = "users.cors.origins",
            defaultValue = "http://localhost:8080,http://localhost:8081,http://localhost:5173,https://localhost:8443")
    String origins;

    public String allowedOrigin(final String origin) {
        if (origin == null || origin.isBlank()) {
            return null;
        }
        for (String candidate : origins.split(",")) {
            if (origin.equalsIgnoreCase(candidate.trim())) {
                return origin;
            }
        }
        return null;
    }
}
