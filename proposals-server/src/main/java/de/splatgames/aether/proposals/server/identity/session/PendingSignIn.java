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

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A sign-in whose first step succeeded and that waits for its second factor, kept in the browser's session.
 *
 * @param accountId   the account
 * @param username    the account's username, for the throttle and the log
 * @param fingerprint a digest of the account's password hash when the first step passed: if the password changes
 *                    meanwhile, the sign-in has to start again
 * @param first       how the first step was taken: {@value #PASSWORD} or {@value #PROVIDER}
 * @param provider    the key of the sign-in provider of a provider sign-in, or {@code null}
 * @param expiresAt   when the second step is no longer accepted
 * @param failures    wrong second factors so far
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PendingSignIn(@NotNull UUID accountId,
                            @NotNull String username,
                            @NotNull String fingerprint,
                            @NotNull String first,
                            @Nullable String provider,
                            @NotNull Instant expiresAt,
                            int failures) implements Serializable {

    /**
     * The first step of a password sign-in.
     */
    @NotNull
    public static final String PASSWORD = "password";

    /**
     * The first step of a sign-in through a provider.
     */
    @NotNull
    public static final String PROVIDER = "provider";

    /**
     * The version of the serialized form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a required component is {@code null}
     * @throws IllegalArgumentException if {@code first} is neither {@value #PASSWORD} nor {@value #PROVIDER}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PendingSignIn {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(fingerprint, "fingerprint");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (!PASSWORD.equals(first) && !PROVIDER.equals(first)) {
            throw new IllegalArgumentException("A first step is password or provider, not " + first);
        }
    }

    /**
     * Returns this sign-in with one more wrong second factor.
     *
     * @return the copy
     */
    @NotNull
    public PendingSignIn failed() {
        return new PendingSignIn(this.accountId, this.username, this.fingerprint, this.first, this.provider,
                this.expiresAt, this.failures + 1);
    }

    /**
     * Returns the sign-in without its fingerprint.
     *
     * @return the username, the first step and the end
     */
    @NotNull
    @Override
    public String toString() {
        return "PendingSignIn[" + this.username + ", " + this.first + ", until " + this.expiresAt + "]";
    }
}
