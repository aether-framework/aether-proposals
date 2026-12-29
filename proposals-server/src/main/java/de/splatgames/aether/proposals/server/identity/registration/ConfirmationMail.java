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

package de.splatgames.aether.proposals.server.identity.registration;

import java.net.URI;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One mail with a link about an account, for a {@link ConfirmationMailer} to word and send.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @param kind      what the mail is about
 * @param to        the recipient's address, lower case
 * @param link      the link the recipient opens; for {@link Kind#ACCOUNT_EXISTS} the sign-in page
 * @param expiresAt until when the link works; for {@link Kind#ACCOUNT_EXISTS} the time of the request
 * @param language  the language the person asked in, for the wording
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConfirmationMail(@NotNull Kind kind,
                               @NotNull String to,
                               @NotNull URI link,
                               @NotNull Instant expiresAt,
                               @NotNull Locale language) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConfirmationMail {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(link, "link");
        Objects.requireNonNull(expiresAt, "expiresAt");
        Objects.requireNonNull(language, "language");
    }

    /**
     * Returns the mail without its link, which carries a secret token.
     *
     * @return the kind and the recipient
     */
    @NotNull
    @Override
    public String toString() {
        return "ConfirmationMail[" + this.kind + ", " + this.to + "]";
    }

    /**
     * What a mail is about.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * Somebody registered with this address: the link confirms it and creates the account.
         */
        CONFIRM_REGISTRATION,

        /**
         * An administrator invited this address: the link leads to creating the account.
         */
        INVITATION,

        /**
         * Somebody tried to register with an address that has an account already; the mail tells the owner, so the
         * registration form never reveals which addresses have accounts.
         */
        ACCOUNT_EXISTS,

        /**
         * An administrator created an account for this address: the link signs in once, to set a password or add a
         * passkey.
         */
        SET_UP_ACCOUNT,

        /**
         * Somebody asked to reset the password of the account with this address: the link sets a new one.
         */
        RESET_PASSWORD,

        /**
         * The owner of an account asked to use this address instead of the old one: the link confirms the change,
         * opened while signed in to that account.
         */
        CONFIRM_EMAIL_CHANGE
    }
}
