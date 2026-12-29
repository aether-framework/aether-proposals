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

package de.splatgames.aether.proposals.server.identity.account.web.v1;

import de.splatgames.aether.proposals.server.identity.account.AccountState;
import de.splatgames.aether.proposals.server.identity.account.AccountView;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response bodies of the account controllers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AccountBodies {

    /**
     * Not instantiable.
     */
    private AccountBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A change of the signed-in person's profile.
     *
     * @param displayName the new display name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A change of the own profile.")
    public record ProfileChange(@Nullable @Schema(description = "The new display name, 1 to 100 characters.",
            example = "Ada Lovelace") String displayName) {
    }

    /**
     * A change of the signed-in person's password.
     *
     * @param currentPassword the current password; ignored for an account without one
     * @param newPassword     the new password
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A change of the own password.")
    public record PasswordChange(@Nullable @Schema(description = "The current password; not needed for an account "
                                         + "without one.") String currentPassword,
                                 @Nullable @Schema(description = "The new password, at least 12 characters, not a "
                                         + "common one.") String newPassword) {

        /**
         * Returns the change without the passwords.
         *
         * @return a text that hides them
         */
        @NotNull
        @Override
        public String toString() {
            return "PasswordChange[hidden]";
        }
    }

    /**
     * An administrator's change of an account.
     *
     * @param role    the new role, or {@code null} to keep it
     * @param state   the new state, or {@code null} to keep it
     * @param version the version the change is based on, or {@code null} to change whatever is stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An administrator's change of an account's role or state.")
    public record AccountChange(@Nullable @Schema(description = "The new role; absent to keep it.", nullable = true)
                                InstanceRole role,
                                @Nullable @Schema(description = "The new state; absent to keep it.", nullable = true)
                                AccountState state,
                                @Nullable @Schema(description = "The version the change is based on; a different "
                                        + "stored version answers 409.", nullable = true) Long version) {
    }

    /**
     * An administrator's change of an account's e-mail address.
     *
     * @param email   the new address
     * @param version the version the change is based on, or {@code null} to change whatever is stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An administrator's change of an account's e-mail address.")
    public record EmailChange(@Nullable @Schema(description = "The new address.", example = "max@example.org")
                              String email,
                              @Nullable @Schema(description = "The version the change is based on; a different "
                                      + "stored version answers 409.", nullable = true) Long version) {
    }

    /**
     * A page of accounts.
     *
     * @param items      the accounts, by username
     * @param nextCursor the cursor of the next page, or {@code null} on the last page
     * @param next       the link of the next page, or {@code null} on the last page
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A page of accounts, by username.")
    public record AccountPage(@NotNull @Unmodifiable @Schema(description = "The accounts.") List<AccountView> items,
                              @Nullable @Schema(description = "The cursor of the next page; null on the last page.",
                                      nullable = true) String nextCursor,
                              @Nullable @Schema(description = "The link of the next page; null on the last page.",
                                      nullable = true) String next) {

        /**
         * Copies the accounts.
         *
         * @throws NullPointerException if {@code items} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public AccountPage {
            items = List.copyOf(items);
        }
    }

    /**
     * An account an administrator creates.
     *
     * @param username    the username
     * @param displayName the name shown to others, or {@code null} for the username
     * @param email       the address the set-up link goes to
     * @param role        the role on the instance, or {@code null} for a member
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An account an administrator creates. It gets no password: a one-time link mailed to the "
            + "address signs it in once to set a password or add a passkey.")
    public record NewAccountRequest(@Nullable @Schema(description = "The username: 3 to 32 lower-case letters, digits, "
                                            + "dots, hyphens or underscores.", example = "ada") String username,
                                    @Nullable @Schema(description = "The name shown to others; absent for the "
                                            + "username.", nullable = true) String displayName,
                                    @Nullable @Schema(description = "The e-mail address the link goes to.",
                                            example = "ada@example.org") String email,
                                    @Nullable @Schema(description = "The role on the instance; absent for MEMBER.",
                                            nullable = true) InstanceRole role) {
    }

    /**
     * A set-up link made for an account.
     *
     * @param account   the account
     * @param link      the link to pass on, or {@code null} when it was mailed
     * @param expiresAt until when the link works
     * @param mailed    whether the link was mailed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An account and its set-up link.")
    public record SetUpLink(@NotNull @Schema(description = "The account.") AccountView account,
                            @Nullable @Schema(description = "The link, only when the instance cannot send mail: pass "
                                    + "it on to the person. When the link was mailed it is absent, so only the "
                                    + "address's owner holds it.", nullable = true) URI link,
                            @NotNull @Schema(description = "Until when the link works.") Instant expiresAt,
                            @Schema(description = "Whether the link was mailed.") boolean mailed) {

        /**
         * Returns the body without the link, which carries a secret token.
         *
         * @return a text for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "SetUpLink[" + this.account.username() + ", mailed=" + this.mailed + "]";
        }
    }

    /**
     * A password reset link an administrator made for an account.
     *
     * @param account   the account
     * @param link      the link to pass on, or {@code null} when it was mailed
     * @param expiresAt until when the link works
     * @param mailed    whether the link was mailed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An account and its password reset link.")
    public record ResetLink(@NotNull @Schema(description = "The account.") AccountView account,
                            @Nullable @Schema(description = "The link, only when no mail went out: pass it on to "
                                    + "the person. When the link was mailed it is absent, so only the address's "
                                    + "owner holds it.", nullable = true) URI link,
                            @NotNull @Schema(description = "Until when the link works.") Instant expiresAt,
                            @Schema(description = "Whether the link was mailed.") boolean mailed) {

        /**
         * Returns the body without the link, which carries a secret token.
         *
         * @return a text for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "ResetLink[" + this.account.username() + ", mailed=" + this.mailed + "]";
        }
    }
}
