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

package de.splatgames.aether.proposals.server.identity.provider;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A sign-in provider as administrators see it; the client secret is never answered, only whether there is one.
 *
 * @param key              the name in addresses
 * @param type             how the server talks to it
 * @param preset           the preset it was made from
 * @param label            the name on the sign-in page
 * @param enabled          whether people can sign in with it
 * @param issuer           the issuer, or GitHub's base address
 * @param clientId         the client id
 * @param hasClientSecret  whether a client secret is stored
 * @param allowNewAccounts whether a person without an account may create one by signing in
 * @param redirectUri      the callback address to register at the provider, or {@code null} without a public address
 * @param identities       how many accounts have connected an identity of it
 * @param createdAt        when it was set up
 * @param updatedAt        when it last changed
 * @param version          the version, for changes
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "A sign-in provider.")
public record ProviderView(@NotNull @Schema(description = "The name in addresses; never changes.") String key,
                           @NotNull @Schema(description = "How the server talks to it.") ProviderType type,
                           @NotNull @Schema(description = "The preset it was made from.") ProviderPreset preset,
                           @NotNull @Schema(description = "The name on the sign-in page.") String label,
                           @Schema(description = "Whether people can sign in with it.") boolean enabled,
                           @NotNull @Schema(description = "The OpenID Connect issuer, or GitHub's base address.")
                           String issuer,
                           @NotNull @Schema(description = "The client id the provider gave.") String clientId,
                           @Schema(description = "Whether a client secret is stored; the secret is never answered.")
                           boolean hasClientSecret,
                           @Schema(description = "Whether a person without an account may create one by signing "
                                   + "in, as far as the registration mode allows.") boolean allowNewAccounts,
                           @Nullable @Schema(description = "The callback address to register at the provider; null "
                                   + "while the instance has no public address.", nullable = true)
                           String redirectUri,
                           @Schema(description = "How many accounts have connected an identity of it.")
                           int identities,
                           @NotNull @Schema(description = "When it was set up.") Instant createdAt,
                           @NotNull @Schema(description = "When it last changed.") Instant updatedAt,
                           @Schema(description = "The version, for changes that must not overwrite another's.")
                           long version) {

    /**
     * Checks the required components.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProviderView {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(preset, "preset");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
