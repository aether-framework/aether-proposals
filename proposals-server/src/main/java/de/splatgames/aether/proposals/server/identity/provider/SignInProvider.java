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

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A stored sign-in provider.
 *
 * @param id               the row's id
 * @param key              the name in addresses, which never changes
 * @param type             how the server talks to it
 * @param preset           the preset it was made from
 * @param label            the name on the sign-in page
 * @param enabled          whether people can sign in with it
 * @param issuer           the issuer of OpenID Connect, or GitHub's base address
 * @param clientId         the client id the provider gave
 * @param sealedSecret     the client secret, sealed, or {@code null} for a public client
 * @param authorizationUri where the browser signs in
 * @param tokenUri         where the server exchanges the code
 * @param jwkSetUri        the provider's signing keys, or {@code null} for GitHub
 * @param userInfoUri      where the server reads the person, or {@code null}
 * @param issParameter     whether the provider names itself in its answers, which the server then requires
 * @param allowNewAccounts whether a person without an account may create one by signing in
 * @param createdAt        when it was set up
 * @param updatedAt        when it last changed
 * @param version          the optimistic lock
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SignInProvider(@NotNull UUID id,
                             @NotNull String key,
                             @NotNull ProviderType type,
                             @NotNull ProviderPreset preset,
                             @NotNull String label,
                             boolean enabled,
                             @NotNull String issuer,
                             @NotNull String clientId,
                             @Nullable String sealedSecret,
                             @NotNull String authorizationUri,
                             @NotNull String tokenUri,
                             @Nullable String jwkSetUri,
                             @Nullable String userInfoUri,
                             boolean issParameter,
                             boolean allowNewAccounts,
                             @NotNull Instant createdAt,
                             @NotNull Instant updatedAt,
                             long version) {

    /**
     * Checks the required components.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SignInProvider {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(preset, "preset");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(authorizationUri, "authorizationUri");
        Objects.requireNonNull(tokenUri, "tokenUri");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }

    /**
     * Returns the provider without its sealed secret.
     *
     * @return the key and the type
     */
    @NotNull
    @Override
    public String toString() {
        return "SignInProvider[" + this.key + ", " + this.type + "]";
    }
}
