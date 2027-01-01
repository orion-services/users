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

import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

/**
 * CORS Request Filter to handle preflight OPTIONS requests.
 */
@Provider
@PreMatching
public final class CorsRequestFilter implements ContainerRequestFilter {

    @Inject
    CorsOrigins corsOrigins;

    @Override
    public void filter(final ContainerRequestContext requestContext) {
        if (requestContext.getRequest().getMethod().equals("OPTIONS")) {
            Response.ResponseBuilder response = Response.ok();
            String allowed = corsOrigins.allowedOrigin(requestContext.getHeaderString("Origin"));
            if (allowed != null) {
                response.header("Access-Control-Allow-Origin", allowed);
                response.header("Access-Control-Allow-Credentials", "true");
                response.header("Access-Control-Allow-Headers", CorsOrigins.ALLOW_HEADERS);
                response.header("Access-Control-Allow-Methods", CorsOrigins.ALLOW_METHODS);
                response.header("Access-Control-Max-Age", "3600");
                response.header("Vary", "Origin");
            }
            requestContext.abortWith(response.build());
        }
    }
}
