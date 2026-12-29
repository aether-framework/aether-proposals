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


package de.splatgames.aether.proposals.server.agent.token;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The stored agent tokens, in table {@code agent_token}.
 *
 * <p>Rows are found by the SHA-256 hash of the token; the token itself is never stored. Callers run in their own
 * transactions.
 *
 * <p>Thread safety: stateless apart from the thread-safe {@link JdbcClient}; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class AgentTokenRows {

    /**
     * The columns every query reads.
     */
    @NotNull
    private static final String COLUMNS = "id, account_id, name, scope, hint, created_at, expires_at, last_used_at, "
            + "revoked_at";

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the repository.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public AgentTokenRows(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Stores a new token.
     *
     * @param account the person it acts for
     * @param token   the token
     * @param hash    the SHA-256 hash of the token's secret, as 64 hex digits
     */
    public void insert(@NotNull final UUID account, @NotNull final AgentToken token, @NotNull final String hash) {
        this.jdbc.sql("INSERT INTO agent_token (id, account_id, name, scope, token_hash, hint, created_at, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .param(token.id()).param(account).param(token.name()).param(token.scope().name()).param(hash)
                .param(token.hint()).param(Timestamp.from(token.createdAt())).param(timestamp(token.expiresAt()))
                .update();
    }

    /**
     * Lists the tokens of a person, newest first, revoked ones included.
     *
     * @param account the person
     * @return the tokens
     */
    @NotNull
    @Unmodifiable
    public List<AgentToken> list(@NotNull final UUID account) {
        return List.copyOf(this.jdbc.sql("SELECT " + COLUMNS + " FROM agent_token WHERE account_id = ? "
                + "ORDER BY created_at DESC, id").param(account).query(AgentTokenRows::map).list());
    }

    /**
     * Counts the tokens of a person that are not revoked.
     *
     * @param account the person
     * @return how many
     */
    public long countUnrevoked(@NotNull final UUID account) {
        return this.jdbc.sql("SELECT count(*) FROM agent_token WHERE account_id = ? AND revoked_at IS NULL")
                .param(account).query(Long.class).single();
    }

    /**
     * Finds the not revoked token of a person with a name, compared without case.
     *
     * @param account the person
     * @param name    the name
     * @return the token, or empty
     */
    @NotNull
    public Optional<AgentToken> findUnrevokedByName(@NotNull final UUID account, @NotNull final String name) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM agent_token WHERE account_id = ? AND lower(name) = ? "
                        + "AND revoked_at IS NULL")
                .param(account).param(name.toLowerCase(Locale.ROOT)).query(AgentTokenRows::map).optional();
    }

    /**
     * Finds a token of a person by its id and locks its row until the transaction ends.
     *
     * @param account the person
     * @param id      the token's id
     * @return the token, or empty if the person has no such token
     */
    @NotNull
    public Optional<AgentToken> lock(@NotNull final UUID account, @NotNull final UUID id) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM agent_token WHERE account_id = ? AND id = ? FOR UPDATE")
                .param(account).param(id).query(AgentTokenRows::map).optional();
    }

    /**
     * Finds a token by the hash of its secret.
     *
     * @param hash the SHA-256 hash, as 64 hex digits
     * @return the token and the id of its person, or empty
     */
    @NotNull
    public Optional<Owned> findByHash(@NotNull final String hash) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM agent_token WHERE token_hash = ?").param(hash)
                .query((row, number) -> new Owned(row.getObject("account_id", UUID.class), map(row, number)))
                .optional();
    }

    /**
     * Marks a token revoked.
     *
     * @param id the token's id
     * @param at when
     */
    public void revoke(@NotNull final UUID id, @NotNull final Instant at) {
        this.jdbc.sql("UPDATE agent_token SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL")
                .param(Timestamp.from(at)).param(id).update();
    }

    /**
     * Revokes every token of a person that is not revoked yet.
     *
     * @param account the person's account id
     * @param at      when
     * @return the tokens just revoked, as they were before
     */
    @NotNull
    @Unmodifiable
    public List<AgentToken> revokeAll(@NotNull final UUID account, @NotNull final Instant at) {
        return List.copyOf(this.jdbc.sql("UPDATE agent_token SET revoked_at = ? WHERE account_id = ? "
                        + "AND revoked_at IS NULL RETURNING " + COLUMNS)
                .param(Timestamp.from(at)).param(account).query(AgentTokenRows::map).list());
    }

    /**
     * Records that a token was used, unless that was already recorded less than a minute ago, so busy agents do not
     * write a row on every call.
     *
     * @param id the token's id
     * @param at when
     */
    public void touch(@NotNull final UUID id, @NotNull final Instant at) {
        this.jdbc.sql("UPDATE agent_token SET last_used_at = ? WHERE id = ? AND (last_used_at IS NULL "
                        + "OR last_used_at < ?)")
                .param(Timestamp.from(at)).param(id).param(Timestamp.from(at.minusSeconds(60))).update();
    }

    /**
     * Converts an instant into a statement parameter.
     *
     * @param at the instant, or {@code null}
     * @return the timestamp, or {@code null}
     */
    @Nullable
    private static Timestamp timestamp(@Nullable final Instant at) {
        return at == null ? null : Timestamp.from(at);
    }

    /**
     * Converts a timestamp column into an instant.
     *
     * @param row    the row
     * @param column the column
     * @return the instant, or {@code null}
     * @throws SQLException if the column cannot be read
     */
    @Nullable
    private static Instant instant(@NotNull final ResultSet row, @NotNull final String column) throws SQLException {
        final Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    /**
     * Reads a token from a row.
     *
     * @param row    the row
     * @param number the row's number
     * @return the token
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static AgentToken map(@NotNull final ResultSet row, final int number) throws SQLException {
        return new AgentToken(row.getObject("id", UUID.class), row.getString("name"),
                AgentTokenScope.valueOf(row.getString("scope")), row.getString("hint"),
                Objects.requireNonNull(instant(row, "created_at")), instant(row, "expires_at"),
                instant(row, "last_used_at"), instant(row, "revoked_at"));
    }

    /**
     * A token with the id of its person.
     *
     * @param account the person's account id
     * @param token   the token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Owned(@NotNull UUID account, @NotNull AgentToken token) {

        /**
         * Checks the components.
         *
         * @param account the person's account id
         * @param token   the token
         * @throws NullPointerException if a component is {@code null}
         */
        public Owned {
            Objects.requireNonNull(account, "account");
            Objects.requireNonNull(token, "token");
        }
    }
}
