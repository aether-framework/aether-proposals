/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.proposals.server.identity.session;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Lets an API request through if it is signed in, or if no controller serves its address.
 *
 * <p>Every API address needs a sign-in. An address nobody serves is let through, so it answers {@code 404} for
 * everyone instead of {@code 401} for some: what exists is no secret (the API description is public), and a client
 * that mistyped an address learns that at once. An address that exists for another method counts as served.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SignedInOrUnknown implements AuthorizationManager<RequestAuthorizationContext> {

    /**
     * The handler mapping of the controllers, looked up on first use.
     */
    @NotNull
    private final ObjectProvider<RequestMappingHandlerMapping> controllers;

    /**
     * Creates the manager.
     *
     * @param controllers the handler mapping of the controllers
     * @throws NullPointerException if {@code controllers} is {@code null}
     */
    SignedInOrUnknown(@NotNull final ObjectProvider<RequestMappingHandlerMapping> controllers) {
        this.controllers = Objects.requireNonNull(controllers, "controllers");
    }

    /**
     * Decides a request.
     *
     * @param authentication who makes the request
     * @param context        the request
     * @return granted if the request is signed in or its address is served by no controller
     */
    @NotNull
    @Override
    public AuthorizationResult authorize(@NotNull final Supplier<? extends @Nullable Authentication> authentication,
                                         @NotNull final RequestAuthorizationContext context) {
        final Authentication who = authentication.get();
        final boolean signedIn = who != null && who.isAuthenticated() && !(who instanceof AnonymousAuthenticationToken);
        return new AuthorizationDecision(signedIn || !this.served(context.getRequest()));
    }

    /**
     * Tells whether a controller serves an address.
     *
     * @param request the request
     * @return {@code true} if a controller serves its address, for its method or another
     */
    private boolean served(@NotNull final HttpServletRequest request) {
        final RequestMappingHandlerMapping mapping = this.controllers.getIfAvailable();
        if (mapping == null) {
            return true;
        }
        try {
            final HandlerExecutionChain handler = mapping.getHandler(request);
            return handler != null;
        } catch (final Exception exception) {
            // A method or media type that does not fit: the address exists.
            return true;
        }
    }
}
