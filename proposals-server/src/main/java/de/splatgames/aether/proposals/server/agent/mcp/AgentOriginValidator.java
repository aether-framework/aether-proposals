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

package de.splatgames.aether.proposals.server.agent.mcp;

import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HeaderAccessor;
import io.modelcontextprotocol.server.transport.ServerHttpHeaderValidator;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Lets a browser page reach the agent endpoint only from the instance's own origin.
 *
 * <p>A request with an {@code Origin} header is accepted only if the origin is the instance's public address (scheme,
 * host and port); without a public address, no origin is. Requests without the header, which agents outside a browser
 * send, pass. The check itself is the SDK's {@link DefaultServerTransportSecurityValidator}, built anew whenever an
 * administrator changes the public address.
 *
 * <p>Thread safety: safe for concurrent use; the validator for the current origin is swapped atomically.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AgentOriginValidator implements ServerHttpHeaderValidator {

    /**
     * Knows the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The SDK validator for the origin it was built for.
     */
    @NotNull
    private final AtomicReference<Built> current = new AtomicReference<>();

    /**
     * Creates the validator.
     *
     * @param settings knows the public address
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    AgentOriginValidator(@NotNull final InstanceSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Checks a request's headers.
     *
     * @param headers the request's headers
     * @throws ServerTransportSecurityException with status 403 if the request comes from a page of another origin
     */
    @Override
    public void validate(@NotNull final HeaderAccessor headers) throws ServerTransportSecurityException {
        final String origin = this.settings.publicAddress().map(AgentOriginValidator::origin).orElse(null);
        Built built = this.current.get();
        if (built == null || !Objects.equals(built.origin(), origin)) {
            built = new Built(origin, DefaultServerTransportSecurityValidator.builder()
                    .allowedOrigins(origin == null ? List.of() : List.of(origin)).build());
            this.current.set(built);
        }
        built.validator().validate(headers);
    }

    /**
     * Returns the origin of an address: scheme, host and, if given, port.
     *
     * @param address the address
     * @return the origin, such as {@code https://proposals.example.org}
     */
    @NotNull
    static String origin(@NotNull final URI address) {
        return address.getScheme() + "://" + address.getHost() + (address.getPort() < 0 ? "" : ":" + address.getPort());
    }

    /**
     * The SDK validator for one origin.
     *
     * @param origin    the origin it accepts, or {@code null} for none
     * @param validator the validator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Built(@Nullable String origin, @NotNull DefaultServerTransportSecurityValidator validator) {
    }
}
