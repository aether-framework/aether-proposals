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

package de.splatgames.aether.proposals.server.identity.registration.web.v1;

import de.splatgames.aether.proposals.server.identity.account.AccountRules;
import de.splatgames.aether.proposals.server.identity.registration.Invitation;
import de.splatgames.aether.proposals.server.identity.registration.InvitedProject;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the registration API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RegistrationBodies {

    /**
     * Not instantiable.
     */
    private RegistrationBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * How new accounts come about on the instance.
     *
     * @param mode          the registration mode
     * @param mailAvailable whether the instance can send e-mail
     * @param rules         the rules a username and a password must meet, so a form can show them before it is sent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "How new accounts come about on the instance.")
    public record Status(@NotNull @Schema(description = "OPEN: anybody registers; INVITATION: only invited "
                                 + "addresses register; CLOSED: nobody registers on their own. In every mode "
                                 + "administrators create accounts and their invitations work.")
                         RegistrationMode mode,
                         @Schema(description = "Whether the instance can send e-mail; self-registration needs it.")
                         boolean mailAvailable,
                         @NotNull @Schema(description = "The rules a username and a password must meet, for a form "
                                 + "to show before anything is sent.") Rules rules) {

        /**
         * Checks the required components.
         *
         * @throws NullPointerException if {@code mode} or {@code rules} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Status {
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(rules, "rules");
        }
    }

    /**
     * The rules every new account meets, as the server checks them on registration, invitation, reset and set-up.
     *
     * <p>Beyond the lengths, a username is lower-case ASCII letters, digits, {@code .}, {@code _} and {@code -},
     * starting with a letter; a password is not the username and not one of the commonly used passwords. Lengths of
     * passwords count Unicode code points.
     *
     * @param usernameMinLength the fewest characters of a username
     * @param usernameMaxLength the most characters of a username
     * @param passwordMinLength the fewest characters of a password
     * @param passwordMaxLength the most characters of a password
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The rules every new account meets. A username is lower-case ASCII letters, digits, '.', "
            + "'_' and '-', starting with a letter; a password is not the username and not a commonly used one.")
    public record Rules(@Schema(description = "The fewest characters of a username.", example = "3")
                        int usernameMinLength,
                        @Schema(description = "The most characters of a username.", example = "32")
                        int usernameMaxLength,
                        @Schema(description = "The fewest characters (code points) of a password.", example = "12")
                        int passwordMinLength,
                        @Schema(description = "The most characters (code points) of a password.", example = "256")
                        int passwordMaxLength) {

        /**
         * The rules this server checks.
         */
        @NotNull
        public static final Rules CURRENT = new Rules(AccountRules.MIN_USERNAME, AccountRules.MAX_USERNAME,
                AccountRules.MIN_PASSWORD, AccountRules.MAX_PASSWORD);
    }

    /**
     * What a person sends to register.
     *
     * @param email       the address to confirm
     * @param username    the username
     * @param displayName the display name, or {@code null} for the username
     * @param password    the password
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A registration.")
    public record Registration(@Nullable @Schema(description = "The e-mail address; the confirmation link goes "
                                       + "there.", example = "ada@example.org") String email,
                               @Nullable @Schema(description = "The username: 3 to 32 lower-case letters, digits, "
                                       + "dots, dashes or underscores.", example = "ada") String username,
                               @Nullable @Schema(description = "The display name; the username if absent.",
                                       nullable = true) String displayName,
                               @Nullable @Schema(description = "The password, at least 12 characters.")
                               String password) {

        /**
         * Returns the registration without the password.
         *
         * @return the address and the username
         */
        @NotNull
        @Override
        public String toString() {
            return "Registration[" + this.email + ", " + this.username + "]";
        }
    }

    /**
     * The confirmation of a registration.
     *
     * @param token    the token from the link
     * @param username another username, if the registered one was taken meanwhile; {@code null} keeps it
     * @param password the password chosen at the registration
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The confirmation of a registration.")
    public record Confirmation(@Nullable @Schema(description = "The token: the part of the link after #.")
                               String token,
                               @Nullable @Schema(description = "Another username, if the registered one was taken "
                                       + "meanwhile; absent keeps it.", nullable = true) String username,
                               @Nullable @Schema(description = "The password chosen at the registration.")
                               String password) {

        /**
         * Returns the confirmation without the token and the password.
         *
         * @return the username
         */
        @NotNull
        @Override
        public String toString() {
            return "Confirmation[" + this.username + "]";
        }
    }

    /**
     * An invitation link to look at.
     *
     * @param token the token from the link
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An invitation link to look at.")
    public record InvitationToken(@Nullable @Schema(description = "The token: the part of the link after #.")
                                  String token) {

        /**
         * Returns the body without the token.
         *
         * @return a fixed text
         */
        @NotNull
        @Override
        public String toString() {
            return "InvitationToken[]";
        }
    }

    /**
     * What an invitation link invites.
     *
     * @param email     the invited address
     * @param expiresAt until when the link works
     * @param invitedBy the display name of who sent it, or {@code null} if that account is gone
     * @param project   the project the person joins on accepting, with the role, or {@code null}
     * @param server    the server's name, or {@code null} if none is set
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "What an invitation link invites.")
    public record Invited(@NotNull @Schema(description = "The invited address; the account gets it.") String email,
                          @NotNull @Schema(description = "Until when the link works.") Instant expiresAt,
                          @Nullable @Schema(description = "The display name of who sent the invitation; absent if "
                                  + "that account is gone.", nullable = true, example = "Dana Weber") String invitedBy,
                          @Nullable @Schema(description = "The project the person joins on accepting, with the role; "
                                  + "absent for an invitation that only creates the account.", nullable = true)
                          InvitedProject project,
                          @Nullable @Schema(description = "The server's name; absent if none is set.",
                                  nullable = true, example = "Splat Studio") String server) {
    }

    /**
     * The acceptance of an invitation.
     *
     * @param token       the token from the link
     * @param username    the username
     * @param displayName the display name, or {@code null} for the username
     * @param password    the password
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The acceptance of an invitation: the new account.")
    public record Acceptance(@Nullable @Schema(description = "The token: the part of the link after #.")
                             String token,
                             @Nullable @Schema(description = "The username.", example = "ada") String username,
                             @Nullable @Schema(description = "The display name; the username if absent.",
                                     nullable = true) String displayName,
                             @Nullable @Schema(description = "The password, at least 12 characters.")
                             String password) {

        /**
         * Returns the acceptance without the token and the password.
         *
         * @return the username
         */
        @NotNull
        @Override
        public String toString() {
            return "Acceptance[" + this.username + "]";
        }
    }

    /**
     * The address to invite.
     *
     * @param email the address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The address to invite.")
    public record NewInvitation(@Nullable @Schema(description = "The e-mail address.", example = "ada@example.org")
                                String email) {
    }

    /**
     * A sent invitation.
     *
     * @param invitation the invitation
     * @param link       its link, to pass on another way; {@code null} when it was mailed
     * @param mailed     whether a mail went to the address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A sent invitation and its link.")
    public record SentInvitation(@NotNull @Schema(description = "The invitation.") Invitation invitation,
                                 @Nullable @Schema(description = "The link, only when no mail went out; whoever "
                                         + "opens it can create the account, so pass it only to the invited person. "
                                         + "A mailed link is never shown, so it exists in one place.",
                                         nullable = true) URI link,
                                 @Schema(description = "Whether a mail with the link went to the address; false "
                                         + "when the instance cannot send e-mail.") boolean mailed) {

        /**
         * Returns the invitation without its link.
         *
         * @return the invitation
         */
        @NotNull
        @Override
        public String toString() {
            return "SentInvitation[" + this.invitation + ", mailed=" + this.mailed + "]";
        }
    }
}
