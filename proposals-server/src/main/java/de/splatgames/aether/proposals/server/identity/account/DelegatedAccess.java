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

package de.splatgames.aether.proposals.server.identity.account;

import org.jetbrains.annotations.NotNull;

/**
 * Access a person handed to someone else that does not live in a browser session, such as the tokens of their agents.
 *
 * <p>The steps that clean up after a takeover (a password reset or change, signing out everywhere else, an
 * administrator disabling the account) end every such access together with the sessions, through
 * {@link AccountSessions#revokeDelegated(Account, Reason)}, in the same transaction. An implementation logs each
 * access it ends with the reason.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface DelegatedAccess {

    /**
     * Ends every access of an account that is not ended yet.
     *
     * @param account the account
     * @param reason  why, for the security log
     * @return how many were ended
     * @throws NullPointerException if an argument is {@code null}
     */
    int revokeAll(@NotNull final Account account, @NotNull final Reason reason);

    /**
     * Why every delegated access of an account ends.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Reason {

        /**
         * The password was set anew with a reset link.
         */
        PASSWORD_RESET("password-reset"),

        /**
         * The person changed their password.
         */
        PASSWORD_CHANGED("password-changed"),

        /**
         * The person signed out everywhere else.
         */
        SESSIONS_ENDED("sessions-ended"),

        /**
         * An administrator disabled the account.
         */
        ACCOUNT_DISABLED("account-disabled");

        /**
         * The reason as the security log writes it.
         */
        @NotNull
        private final String code;

        /**
         * Creates a reason.
         *
         * @param code the reason as the security log writes it
         */
        Reason(@NotNull final String code) {
            this.code = code;
        }

        /**
         * Returns the reason as the security log writes it.
         *
         * @return the code, such as {@code password-reset}
         */
        @NotNull
        public String code() {
            return this.code;
        }
    }
}
