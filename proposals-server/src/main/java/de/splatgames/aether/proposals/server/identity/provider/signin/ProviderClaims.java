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

package de.splatgames.aether.proposals.server.identity.provider.signin;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What a provider said about the person who signed in.
 *
 * @param issuer        the provider's issuer, or GitHub's base address
 * @param subject       the person's stable id at the provider
 * @param email         the address in lower case, or {@code null}
 * @param emailVerified whether the provider verified the address
 * @param name          the person's name, or {@code null}
 * @param username      the person's name at the provider, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProviderClaims(@NotNull String issuer,
                             @NotNull String subject,
                             @Nullable String email,
                             boolean emailVerified,
                             @Nullable String name,
                             @Nullable String username) {

    /**
     * Checks the required components.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProviderClaims {
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(subject, "subject");
    }

    /**
     * Returns the address if the provider verified it.
     *
     * @return the verified address, or {@code null}
     */
    @Nullable
    public String verifiedEmail() {
        return this.emailVerified ? this.email : null;
    }

    /**
     * Returns a claim as text.
     *
     * @param value the claim
     * @return its text, or {@code null} if it is absent or blank
     */
    @Nullable
    public static String text(@Nullable final Object value) {
        if (value == null) {
            return null;
        }
        final String text = value.toString().strip();
        return text.isEmpty() ? null : text;
    }

    /**
     * Returns whether a claim is {@code true}.
     *
     * @param value the claim
     * @return {@code true} for a boolean {@code true} or the text {@code "true"}
     */
    public static boolean yes(@Nullable final Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    /**
     * Returns the claims without the address.
     *
     * @return the issuer and the subject
     */
    @NotNull
    @Override
    public String toString() {
        return "ProviderClaims[" + this.issuer + ", " + this.subject + "]";
    }
}
