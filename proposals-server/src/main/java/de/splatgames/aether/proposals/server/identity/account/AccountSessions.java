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

import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.serializer.support.DeserializingConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ends the stored browser sessions of an account.
 *
 * <p>The session store indexes every session by the username of the account signed in with it, so the sessions of one
 * account are found without reading any session. A deleted session is gone at its browser's next request.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AccountSessions {

    /**
     * The most sessions {@link #list} shows; an account with more has signed in far more often than a person does.
     */
    public static final int LIST_LIMIT = 100;

    /**
     * The session attribute of the browser's user agent at the sign-in, cut to {@link #USER_AGENT_LIMIT} characters,
     * so the list of sessions can name the browser.
     */
    @NotNull
    public static final String USER_AGENT = "proposals.signIn.userAgent";

    /**
     * The most characters of a user agent a session keeps.
     */
    public static final int USER_AGENT_LIMIT = 512;

    /**
     * Reads stored attributes back the way the session store writes them.
     */
    @NotNull
    private static final DeserializingConverter DESERIALIZER = new DeserializingConverter();

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The other kinds of access that end together with the sessions after a takeover.
     */
    @NotNull
    private final List<DelegatedAccess> delegated;

    /**
     * Creates the component without other kinds of access, for tests of the sessions alone.
     *
     * @param jdbc the database
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public AccountSessions(@NotNull final JdbcClient jdbc) {
        this(jdbc, List.of());
    }

    /**
     * Creates the component.
     *
     * @param jdbc      the database
     * @param delegated the other kinds of access that end together with the sessions after a takeover
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public AccountSessions(@NotNull final JdbcClient jdbc, @NotNull final List<DelegatedAccess> delegated) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.delegated = List.copyOf(delegated);
    }

    /**
     * Ends every delegated access of an account, such as its agent tokens, in the caller's transaction. Called by
     * every step that cleans up after a takeover, next to ending the sessions.
     *
     * @param account the account
     * @param reason  why, for the security log
     * @return how many were ended
     * @throws NullPointerException if an argument is {@code null}
     */
    @Transactional
    public int revokeDelegated(@NotNull final Account account, @NotNull final DelegatedAccess.Reason reason) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(reason, "reason");
        int ended = 0;
        for (final DelegatedAccess access : this.delegated) {
            ended += access.revokeAll(account, reason);
        }
        return ended;
    }

    /**
     * Ends one other session of an account, picked by the handle {@link #list} gave it.
     *
     * @param username  the account's username
     * @param handle    the session's handle from the list
     * @param currentId the id of the asking browser's session, which this never ends
     * @return whether a session was ended
     * @throws ApiException with status 409 if the handle names the asking browser's own session
     */
    @Transactional
    public boolean endOne(@NotNull final String username, @NotNull final String handle,
                          @NotNull final String currentId) {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(currentId, "currentId");
        final List<Stored> stored = this.jdbc.sql("SELECT primary_id, session_id FROM spring_session "
                        + "WHERE principal_name = ? FOR UPDATE")
                .param(username)
                .query((row, number) -> new Stored(row.getString("primary_id"), row.getString("session_id")))
                .list();
        for (final Stored session : stored) {
            if (MessageDigest.isEqual(handleOf(session.primaryId()).getBytes(StandardCharsets.US_ASCII),
                    handle.getBytes(StandardCharsets.US_ASCII))) {
                if (session.sessionId().equals(currentId)) {
                    throw ApiException.conflict("This is the session of this browser; sign out here instead");
                }
                return this.jdbc.sql("DELETE FROM spring_session WHERE primary_id = ? AND principal_name = ?")
                        .param(session.primaryId()).param(username).update() > 0;
            }
        }
        return false;
    }

    /**
     * Cuts a user agent to what a session keeps.
     *
     * @param header the {@code User-Agent} header, or {@code null}
     * @return the stripped value, at most {@link #USER_AGENT_LIMIT} characters, or {@code null} if there is none
     */
    @Nullable
    public static String userAgentOf(@Nullable final String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        final String stripped = header.strip();
        return stripped.length() > USER_AGENT_LIMIT ? stripped.substring(0, USER_AGENT_LIMIT) : stripped;
    }

    /**
     * Gives a session's handle: a digest of its row key, enough to pick it in the list and useless to take it over.
     *
     * @param primaryId the session's row key
     * @return the handle, URL-safe
     */
    @NotNull
    private static String handleOf(@NotNull final String primaryId) {
        try {
            final byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("session-handle:" + primaryId).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(digest, 18));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is missing", exception);
        }
    }

    /**
     * Reads the user agent a session kept, if any. The value is written by the session store's own serializer, so it is
     * read back with it; anything other than a string is ignored.
     *
     * @param bytes the stored attribute, or {@code null}
     * @return the user agent, or {@code null}
     */
    @Nullable
    private static String userAgentFrom(@Nullable final byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        try {
            final Object value = DESERIALIZER.convert(bytes);
            return value instanceof String agent ? userAgentOf(agent) : null;
        } catch (final RuntimeException exception) {
            return null;
        }
    }

    /**
     * A stored session's two keys.
     *
     * @param primaryId the row key
     * @param sessionId the id the browser's cookie carries
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stored(@NotNull String primaryId, @NotNull String sessionId) {
    }

    /**
     * Ends every session of an account.
     *
     * @param username the account's username
     * @return the number of ended sessions
     */
    @Transactional
    public int endAll(@NotNull final String username) {
        return this.jdbc.sql("DELETE FROM spring_session WHERE principal_name = ?")
                .param(Objects.requireNonNull(username, "username")).update();
    }

    /**
     * Ends every session of an account but one.
     *
     * @param username the account's username
     * @param keepId   the id of the session that stays, usually the current one
     * @return the number of ended sessions
     */
    @Transactional
    public int endOthers(@NotNull final String username, @NotNull final String keepId) {
        return this.jdbc.sql("DELETE FROM spring_session WHERE principal_name = ? AND session_id <> ?")
                .param(Objects.requireNonNull(username, "username")).param(Objects.requireNonNull(keepId, "keepId"))
                .update();
    }

    /**
     * Counts the sessions of an account.
     *
     * @param username the account's username
     * @return the number of stored sessions
     */
    @Transactional(readOnly = true)
    public int count(@NotNull final String username) {
        return this.jdbc.sql("SELECT count(*) FROM spring_session WHERE principal_name = ?")
                .param(Objects.requireNonNull(username, "username")).query(Integer.class).single();
    }

    /**
     * Lists the sessions of an account, the most recently used first.
     *
     * <p>The list carries no session ids: knowing another session's id would be enough to take it over. Each entry
     * has a handle instead, a digest of the row key, that picks the session for {@link #endOne} and nothing else.
     *
     * @param username  the account's username
     * @param currentId the id of the asking browser's session, marked as the current one
     * @return the sessions, at most {@link #LIST_LIMIT}
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<Entry> list(@NotNull final String username, @NotNull final String currentId) {
        Objects.requireNonNull(currentId, "currentId");
        return this.jdbc.sql("SELECT s.primary_id, s.session_id, s.creation_time, s.last_access_time, s.expiry_time, "
                        + "a.attribute_bytes FROM spring_session s LEFT JOIN spring_session_attributes a "
                        + "ON a.session_primary_id = s.primary_id AND a.attribute_name = ? "
                        + "WHERE s.principal_name = ? ORDER BY s.last_access_time DESC, s.primary_id LIMIT ?")
                .param(USER_AGENT).param(Objects.requireNonNull(username, "username")).param(LIST_LIMIT)
                .query((row, number) -> new Entry(handleOf(row.getString("primary_id")),
                        currentId.equals(row.getString("session_id")),
                        Instant.ofEpochMilli(row.getLong("creation_time")),
                        Instant.ofEpochMilli(row.getLong("last_access_time")),
                        Instant.ofEpochMilli(row.getLong("expiry_time")),
                        userAgentFrom(row.getBytes("attribute_bytes"))))
                .list();
    }

    /**
     * One session of an account, as {@link #list} shows it.
     *
     * @param handle       picks the session for {@link #endOne}; a digest, no session id
     * @param current      whether it is the asking browser's session
     * @param createdAt    when it began, at the sign-in
     * @param lastActiveAt when it was last used
     * @param expiresAt    when it ends unless it is used before
     * @param userAgent    the browser's user agent at the sign-in, or {@code null} if none was kept
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull String handle, boolean current, @NotNull Instant createdAt,
                        @NotNull Instant lastActiveAt, @NotNull Instant expiresAt, @Nullable String userAgent) {

        /**
         * Checks the handle and the instants.
         *
         * @param handle       picks the session for {@link #endOne}; no session id
         * @param current      whether it is the asking browser's session
         * @param createdAt    when it began
         * @param lastActiveAt when it was last used
         * @param expiresAt    when it ends
         * @param userAgent    the browser's user agent at the sign-in, or {@code null} if none was kept
         */
        public Entry {
            Objects.requireNonNull(handle, "handle");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(lastActiveAt, "lastActiveAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }
    }
}
