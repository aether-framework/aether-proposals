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

package de.splatgames.aether.proposals.server.identity.provider.web.v1;

import de.splatgames.aether.proposals.server.identity.provider.ProviderPreset;
import de.splatgames.aether.proposals.server.identity.provider.ProviderType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The bodies of the provider resources.
 *
 * <h2>Thread safety</h2>
 * Every body is immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProviderBodies {

    /**
     * Not instantiable.
     */
    private ProviderBodies() {
    }

    /**
     * A preset as the administration offers it.
     *
     * @param preset the preset
     * @param type   how the server talks to it
     * @param label  the label the form starts with
     * @param issuer the public issuer, or {@code null} for a self-hosted product
     * @param hint   where to register the application
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A starting point for a sign-in provider.")
    public record Preset(@NotNull @Schema(description = "The preset.") ProviderPreset preset,
                         @NotNull @Schema(description = "How the server talks to it.") ProviderType type,
                         @NotNull @Schema(description = "The label the form starts with.") String label,
                         @Nullable @Schema(description = "The public issuer or base address; null for a self-hosted "
                                 + "product, whose address the administrator types.", nullable = true) String issuer,
                         @NotNull @Schema(description = "Where to register the application.") String hint) {

        /**
         * Checks the required components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Preset {
            Objects.requireNonNull(preset, "preset");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(hint, "hint");
        }
    }

    /**
     * A provider on the sign-in page.
     *
     * @param key   the provider's key
     * @param label the label
     * @param type  how the server talks to it, for the icon
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A sign-in provider people can sign in with.")
    public record SignInOption(@NotNull @Schema(description = "The provider's key.") String key,
                               @NotNull @Schema(description = "The label.") String label,
                               @NotNull @Schema(description = "How the server talks to it.") ProviderType type) {

        /**
         * Checks the required components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SignInOption {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Where to send the browser to continue at the provider.
     *
     * @param location the provider's authorization address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "Where to send the browser to continue at the provider.")
    public record Redirect(@NotNull @Schema(description = "The provider's authorization address, with state, PKCE "
            + "challenge and nonce.") URI location) {

        /**
         * Checks the location.
         *
         * @throws NullPointerException if {@code location} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Redirect {
            Objects.requireNonNull(location, "location");
        }
    }

    /**
     * The token of an invitation accepted through a provider.
     *
     * @param token the token from the invitation link
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The token of an invitation link.")
    public record InvitationToken(@Nullable @Schema(description = "The token: the part of the link after #.")
                                  String token) {

        /**
         * Returns the body without the token.
         *
         * @return a text for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "InvitationToken[***]";
        }
    }
}
