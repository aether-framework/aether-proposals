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

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How the server talks to a sign-in provider.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ProviderType {

    /**
     * OpenID Connect: the endpoints come from the issuer's discovery document, and the person from a signed ID token.
     */
    OIDC("openid profile email"),

    /**
     * GitHub or GitHub Enterprise Server: plain OAuth 2.0, the person from GitHub's user API and the verified primary
     * address from its e-mail API.
     */
    GITHUB("read:user user:email");

    /**
     * The address of github.com, which is also the issuer the server records for its identities.
     */
    @NotNull
    public static final String GITHUB_COM = "https://github.com";

    /**
     * The API of github.com.
     */
    @NotNull
    public static final String GITHUB_API = "https://api.github.com";

    /**
     * The scopes the server asks for, separated by spaces.
     */
    @NotNull
    private final String scopes;

    /**
     * Creates a type.
     *
     * @param scopes the scopes, separated by spaces
     */
    ProviderType(@NotNull final String scopes) {
        this.scopes = scopes;
    }

    /**
     * Returns the scopes the server asks for.
     *
     * @return the scopes
     */
    @NotNull
    @Unmodifiable
    public List<String> scopes() {
        return List.of(this.scopes.split(" "));
    }

    /**
     * Returns the address of GitHub's API for a GitHub base address.
     *
     * @param base {@link #GITHUB_COM} or the address of a GitHub Enterprise Server, without a trailing slash
     * @return {@link #GITHUB_API} for github.com, else the base with {@code /api/v3}
     */
    @NotNull
    public static String githubApi(@NotNull final String base) {
        return GITHUB_COM.equals(base) ? GITHUB_API : base + "/api/v3";
    }
}
