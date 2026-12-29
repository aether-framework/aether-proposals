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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The kinds of provider the administration offers, each a starting point for the form: the type, a label and, where
 * there is one, the public issuer.
 *
 * <p>A preset is data only: every provider made from one can be changed afterwards like any other. Self-hosted
 * products (Gitea, Forgejo, GitLab on an own server) leave the issuer to the administrator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "A starting point for a sign-in provider.")
public enum ProviderPreset {

    /**
     * Any OpenID Connect provider, such as Keycloak or Authentik.
     */
    GENERIC_OIDC(ProviderType.OIDC, "OpenID Connect", null,
            "The issuer is the address the provider names in its discovery document."),

    /**
     * GitLab.com, or a GitLab of its own with its address as the issuer.
     */
    GITLAB(ProviderType.OIDC, "GitLab", "https://gitlab.com",
            "Create an application under User settings > Applications with the scopes openid, profile and email."),

    /**
     * A Gitea server; its address is the issuer.
     */
    GITEA(ProviderType.OIDC, "Gitea", null,
            "Create an OAuth2 application under Settings > Applications; the issuer is the server's address."),

    /**
     * A Forgejo server; its address is the issuer.
     */
    FORGEJO(ProviderType.OIDC, "Forgejo", null,
            "Create an OAuth2 application under Settings > Applications; the issuer is the server's address."),

    /**
     * Codeberg, the public Forgejo.
     */
    CODEBERG(ProviderType.OIDC, "Codeberg", "https://codeberg.org",
            "Create an OAuth2 application under Settings > Applications on codeberg.org."),

    /**
     * GitHub.com, or a GitHub Enterprise Server with its address.
     */
    GITHUB(ProviderType.GITHUB, "GitHub", ProviderType.GITHUB_COM,
            "Create an OAuth app under Settings > Developer settings > OAuth Apps.");

    /**
     * The type.
     */
    @NotNull
    private final ProviderType type;

    /**
     * The label the form starts with.
     */
    @NotNull
    private final String label;

    /**
     * The public issuer, or {@code null} for a self-hosted product.
     */
    @Nullable
    private final String issuer;

    /**
     * Where the administrator registers the application.
     */
    @NotNull
    private final String hint;

    /**
     * Creates a preset.
     *
     * @param type   the type
     * @param label  the label the form starts with
     * @param issuer the public issuer, or {@code null}
     * @param hint   where the administrator registers the application
     */
    ProviderPreset(@NotNull final ProviderType type,
                   @NotNull final String label,
                   @Nullable final String issuer,
                   @NotNull final String hint) {
        this.type = type;
        this.label = label;
        this.issuer = issuer;
        this.hint = hint;
    }

    /**
     * Returns the type.
     *
     * @return the type
     */
    @NotNull
    public ProviderType type() {
        return this.type;
    }

    /**
     * Returns the label the form starts with.
     *
     * @return the label
     */
    @NotNull
    public String label() {
        return this.label;
    }

    /**
     * Returns the public issuer.
     *
     * @return the issuer, or {@code null} for a self-hosted product
     */
    @Nullable
    public String issuer() {
        return this.issuer;
    }

    /**
     * Returns where the administrator registers the application.
     *
     * @return the hint
     */
    @NotNull
    public String hint() {
        return this.hint;
    }
}
