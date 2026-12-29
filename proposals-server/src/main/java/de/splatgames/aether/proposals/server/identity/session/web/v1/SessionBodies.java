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

package de.splatgames.aether.proposals.server.identity.session.web.v1;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The request and response bodies of {@link SessionController}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SessionBodies {

    /**
     * Not instantiable.
     */
    private SessionBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A password sign-in.
     *
     * @param login    the username or the e-mail address
     * @param password the password
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A password sign-in.")
    public record PasswordSignIn(@Nullable @Schema(description = "The username or the e-mail address.",
                                         example = "ada") String login,
                                 @Nullable @Schema(description = "The password.") String password) {

        /**
         * Returns the sign-in without the password.
         *
         * @return the login
         */
        @NotNull
        @Override
        public String toString() {
            return "PasswordSignIn[" + this.login + "]";
        }
    }

    /**
     * A code: of the authenticator app, or a recovery code.
     *
     * @param code the code as typed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A code of the authenticator app, or a recovery code.")
    public record Code(@Nullable @Schema(description = "The code as typed.", example = "123456") String code) {

        /**
         * Returns the body without the code.
         *
         * @return a text that hides the code
         */
        @NotNull
        @Override
        public String toString() {
            return "Code[hidden]";
        }
    }

    /**
     * A confirmation that it is still the signed-in person: the password or a code of the authenticator app.
     *
     * @param password the password, or {@code null}
     * @param code     a code of the authenticator app, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A confirmation with the password or a code of the authenticator app; one of the two.")
    public record Confirmation(@Nullable @Schema(description = "The password.") String password,
                               @Nullable @Schema(description = "A code of the authenticator app.") String code) {

        /**
         * Returns the body without its secrets.
         *
         * @return a text that hides them
         */
        @NotNull
        @Override
        public String toString() {
            return "Confirmation[hidden]";
        }
    }

    /**
     * Until when the last proof counts for sensitive changes.
     *
     * @param recentUntil the end of the window
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "Until when sensitive changes are allowed without another confirmation.")
    public record Confirmed(@NotNull @Schema(description = "The end of the window.") Instant recentUntil) {
    }

    /**
     * How many sessions were ended.
     *
     * @param ended the number of ended sessions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "How many sessions were ended.")
    public record Ended(@Schema(description = "The number of ended sessions.") int ended) {
    }

    /**
     * One session of the signed-in account.
     *
     * @param id           the session's handle, to sign it out alone; no session id
     * @param current      whether it is the asking browser's session
     * @param createdAt    when it began
     * @param lastActiveAt when it was last used
     * @param expiresAt    when it ends unless it is used before
     * @param userAgent    the browser's user agent at the sign-in, or {@code null} if none was kept
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "One session of the signed-in account. Sessions carry no session id here, which would be "
            + "enough to take a session over; the id is a handle that only picks the session to sign it out.")
    public record ListedSession(@NotNull @Schema(description = "The session's handle, for DELETE "
            + "/api/v1/session/list/{id}; no session id.") String id,
                                @Schema(description = "Whether it is the session of the asking browser.")
                                boolean current,
                                @NotNull @Schema(description = "When it began, at the sign-in.") Instant createdAt,
                                @NotNull @Schema(description = "When it was last used.") Instant lastActiveAt,
                                @NotNull @Schema(description = "When it ends unless it is used before.")
                                Instant expiresAt,
                                @Nullable @Schema(description = "The browser's user agent at the sign-in, at most 512 "
                                        + "characters; absent if the browser sent none.", nullable = true)
                                String userAgent) {
    }

    /**
     * The sessions of the signed-in account.
     *
     * @param sessions the sessions, the most recently used first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The sessions of the signed-in account.")
    public record SessionList(@NotNull @Unmodifiable @Schema(description = "The sessions, the most recently used "
            + "first; at most 100.") List<ListedSession> sessions) {

        /**
         * Copies the list.
         *
         * @param sessions the sessions
         */
        public SessionList {
            sessions = List.copyOf(sessions);
        }
    }
}
