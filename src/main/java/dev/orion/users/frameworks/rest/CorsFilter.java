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

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.Provider;
import java.io.IOException;

/**
 * CORS Filter to handle Cross-Origin Resource Sharing.
 */
@Provider
@Priority(1)
public final class CorsFilter implements ContainerResponseFilter {

    @Inject
    CorsOrigins corsOrigins;

    @Override
    public void filter(
            final ContainerRequestContext requestContext,
            final ContainerResponseContext responseContext)
            throws IOException {
        MultivaluedMap<String, Object> headers = responseContext.getHeaders();

        headers.remove("Access-Control-Allow-Origin");
        headers.remove("Access-Control-Allow-Credentials");
        headers.remove("Access-Control-Allow-Headers");
        headers.remove("Access-Control-Allow-Methods");
        headers.remove("Access-Control-Max-Age");

        String allowed = corsOrigins.allowedOrigin(requestContext.getHeaderString("Origin"));
        if (allowed == null) {
            return;
        }

        headers.putSingle("Access-Control-Allow-Origin", allowed);
        headers.putSingle("Access-Control-Allow-Credentials", "true");
        headers.putSingle("Access-Control-Allow-Headers", CorsOrigins.ALLOW_HEADERS);
        headers.putSingle("Access-Control-Allow-Methods", CorsOrigins.ALLOW_METHODS);
        headers.putSingle("Access-Control-Max-Age", "3600");
        headers.putSingle("Vary", "Origin");
    }
}
