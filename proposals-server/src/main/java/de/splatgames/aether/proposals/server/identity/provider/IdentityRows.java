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

package de.splatgames.aether.proposals.server.identity.provider;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the accounts' provider identities.
 *
 * <h2>Thread safety</h2>
 * Stateless and safe for concurrent use; the caller's transaction applies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class IdentityRows {

    /**
     * The columns of an identity.
     */
    @NotNull
    private static final String COLUMNS = "id, account_id, provider_id, issuer, subject, shown_name, connected_at, "
            + "last_used_at";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the repository.
     *
     * @param jdbc the database
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public IdentityRows(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Finds the identity of a person at a provider.
     *
     * @param providerId the provider
     * @param issuer     the issuer
     * @param subject    the person's id at the provider
     * @return the identity, or empty if no account connected it
     */
    @NotNull
    public Optional<Identity> find(@NotNull final UUID providerId,
                                   @NotNull final String issuer,
                                   @NotNull final String subject) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM account_identity WHERE provider_id = ? AND issuer = ? AND "
                        + "subject = ?")
                .param(providerId).param(issuer).param(subject).query(IdentityRows::map).optional();
    }

    /**
     * Finds an account's identity at a provider.
     *
     * @param providerId the provider
     * @param accountId  the account
     * @return the identity, or empty
     */
    @NotNull
    public Optional<Identity> findOfAccount(@NotNull final UUID providerId, @NotNull final UUID accountId) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM account_identity WHERE provider_id = ? AND account_id = ?")
                .param(providerId).param(accountId).query(IdentityRows::map).optional();
    }

    /**
     * Lists an account's identities.
     *
     * @param accountId the account
     * @return the identities, oldest first
     */
    @NotNull
    public List<Identity> ofAccount(@NotNull final UUID accountId) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM account_identity WHERE account_id = ? ORDER BY connected_at")
                .param(accountId).query(IdentityRows::map).list();
    }

    /**
     * Inserts an identity.
     *
     * @param identity the identity
     * @throws org.springframework.dao.DuplicateKeyException if the identity or the account's identity at the
     *                                                        provider exists already
     */
    public void insert(@NotNull final Identity identity) {
        this.jdbc.sql("INSERT INTO account_identity (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .param(identity.id()).param(identity.accountId()).param(identity.providerId())
                .param(identity.issuer()).param(identity.subject()).param(identity.shownName())
                .param(Timestamp.from(identity.connectedAt()))
                .param(identity.lastUsedAt() == null ? null : Timestamp.from(identity.lastUsedAt())).update();
    }

    /**
     * Records a sign-in through an identity.
     *
     * @param id        the identity
     * @param shownName the name the provider gave now, or {@code null} to keep the stored one
     * @param at        when
     */
    public void used(@NotNull final UUID id, @Nullable final String shownName, @NotNull final Instant at) {
        this.jdbc.sql("UPDATE account_identity SET shown_name = COALESCE(?, shown_name), last_used_at = ? WHERE id = ?")
                .param(shownName).param(Timestamp.from(at)).param(id).update();
    }

    /**
     * Deletes an identity.
     *
     * @param id the identity
     * @return whether a row was deleted
     */
    public boolean delete(@NotNull final UUID id) {
        return this.jdbc.sql("DELETE FROM account_identity WHERE id = ?").param(id).update() == 1;
    }

    /**
     * Maps a row.
     *
     * @param row    the row
     * @param number its number
     * @return the identity
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Identity map(@NotNull final ResultSet row, final int number) throws SQLException {
        final Timestamp used = row.getTimestamp("last_used_at");
        return new Identity(row.getObject("id", UUID.class), row.getObject("account_id", UUID.class),
                row.getObject("provider_id", UUID.class), row.getString("issuer"), row.getString("subject"),
                row.getString("shown_name"), row.getTimestamp("connected_at").toInstant(),
                used == null ? null : used.toInstant());
    }
}
