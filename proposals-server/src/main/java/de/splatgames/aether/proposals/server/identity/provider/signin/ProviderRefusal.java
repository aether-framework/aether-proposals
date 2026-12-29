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

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A sign-in or a connection through a provider that was refused; the browser goes back to the page it came from with
 * the reason's code.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProviderRefusal extends RuntimeException {

    /**
     * The serial version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Why it was refused.
     */
    @NotNull
    private final Reason reason;

    /**
     * Creates a refusal.
     *
     * @param reason  why
     * @param message what happened, for the log
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public ProviderRefusal(@NotNull final Reason reason, @NotNull final String message) {
        super(message);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * Returns why it was refused.
     *
     * @return the reason
     */
    @NotNull
    public Reason reason() {
        return this.reason;
    }

    /**
     * Why a sign-in or a connection through a provider was refused. Each has a code the pages know; the codes never
     * change.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reason {

        /**
         * No account here is connected to the provider account, and none may be created through it.
         */
        UNKNOWN("unknown"),

        /**
         * No account is connected, but one has the provider's verified address: its owner signs in to it first and
         * connects the provider there.
         */
        LINK_EXISTING("link-existing"),

        /**
         * The connected account is disabled.
         */
        DISABLED("disabled"),

        /**
         * The provider account is connected to another account already.
         */
        TAKEN("taken"),

        /**
         * The account has connected another account of this provider already.
         */
        ALREADY("already"),

        /**
         * The provider's answer did not check out: state, nonce, issuer, signature or the token exchange.
         */
        FAILED("failed"),

        /**
         * The person canceled at the provider, or the provider refused.
         */
        CANCELED("canceled"),

        /**
         * The sign-in took too long, was started in another browser, or the browser is no longer signed in as the
         * account that started a connection.
         */
        EXPIRED("expired"),

        /**
         * The provider is turned off.
         */
        OFF("provider-off"),

        /**
         * The invitation being accepted was used, withdrawn or has expired, or registration was closed meanwhile.
         */
        INVITATION("invitation"),

        /**
         * The account's second factor is a passkey, and passkeys cannot be checked while the instance has no public
         * address; the sign-in is refused rather than finished without it.
         */
        PASSKEYS_UNAVAILABLE("passkeys-unavailable");

        /**
         * The code the pages know.
         */
        @NotNull
        private final String code;

        /**
         * Creates a reason.
         *
         * @param code the code the pages know
         */
        Reason(@NotNull final String code) {
            this.code = code;
        }

        /**
         * Returns the code the pages know.
         *
         * @return the code, such as {@code link-existing}
         */
        @NotNull
        public String code() {
            return this.code;
        }
    }
}
