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
 * Reads and writes the table {@code account}.
 *
 * <p>Every method runs in the caller's transaction, or in one statement of its own without one. Unique constraints on
 * {@code username} and {@code email} are the last word on uniqueness: a concurrent insert that loses throws
 * {@link org.springframework.dao.DuplicateKeyException}, which {@link Accounts} turns into a {@code 409}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class AccountRows {

    /**
     * The columns every query reads, in the order {@link #map(ResultSet, int)} expects them.
     */
    @NotNull
    private static final String COLUMNS = "id, username, display_name, email, password_hash, instance_role, state, "
            + "created_at, last_sign_in_at, version";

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
    public AccountRows(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Finds an account by id.
     *
     * @param id the id
     * @return the account, or empty
     */
    @NotNull
    public Optional<Account> findById(@NotNull final UUID id) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM account WHERE id = ?").param(id)
                .query(AccountRows::map).optional();
    }

    /**
     * Finds an account by id and locks its row until the transaction ends.
     *
     * @param id the id
     * @return the account, or empty
     */
    @NotNull
    public Optional<Account> lock(@NotNull final UUID id) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM account WHERE id = ? FOR UPDATE").param(id)
                .query(AccountRows::map).optional();
    }

    /**
     * Finds an account by username.
     *
     * @param username the username, compared in lower case
     * @return the account, or empty
     */
    @NotNull
    public Optional<Account> findByUsername(@NotNull final String username) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM account WHERE username = ?")
                .param(username.toLowerCase(Locale.ROOT)).query(AccountRows::map).optional();
    }

    /**
     * Finds an account by e-mail address.
     *
     * @param email the address, compared in lower case
     * @return the account, or empty
     */
    @NotNull
    public Optional<Account> findByEmail(@NotNull final String email) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM account WHERE email = ?")
                .param(email.strip().toLowerCase(Locale.ROOT)).query(AccountRows::map).optional();
    }

    /**
     * Finds the account a sign-in names: by username, or by e-mail address when the text contains {@code @}.
     *
     * @param login the username or the address
     * @return the account, or empty
     */
    @NotNull
    public Optional<Account> findByLogin(@NotNull final String login) {
        final String text = login.strip();
        return text.indexOf('@') >= 0 ? this.findByEmail(text) : this.findByUsername(text);
    }

    /**
     * Tells whether any account exists.
     *
     * @return {@code true} once the first account was created
     */
    public boolean any() {
        return this.jdbc.sql("SELECT EXISTS (SELECT 1 FROM account)").query(Boolean.class).single();
    }

    /**
     * Tells whether a username is taken.
     *
     * @param username the username
     * @return {@code true} if an account has it
     */
    public boolean usernameTaken(@NotNull final String username) {
        return this.jdbc.sql("SELECT EXISTS (SELECT 1 FROM account WHERE username = ?)")
                .param(username.toLowerCase(Locale.ROOT)).query(Boolean.class).single();
    }

    /**
     * Counts the active administrators other than one account who can sign in: with a password, a passkey or a
     * connected sign-in provider. An administrator who has not set up a way to sign in yet cannot run the instance,
     * so they do not count.
     *
     * @param except the account to leave out, such as the one about to lose the role
     * @return the number of other active administrators with a way to sign in
     */
    public long countUsableAdministratorsExcept(@NotNull final UUID except) {
        return this.jdbc.sql("SELECT count(*) FROM account a WHERE a.instance_role = 'ADMINISTRATOR' AND a.state = "
                        + "'ACTIVE' AND a.id <> ? AND (a.password_hash IS NOT NULL OR EXISTS (SELECT 1 FROM "
                        + "account_identity i WHERE i.account_id = a.id) OR EXISTS (SELECT 1 FROM user_credentials c "
                        + "JOIN user_entities e ON e.id = c.user_entity_user_id WHERE e.name = a.username))")
                .param(except).query(Long.class).single();
    }

    /**
     * Returns a page of accounts in username order.
     *
     * @param after the last username of the previous page, or {@code null} for the first page
     * @param limit the most accounts to return
     * @return the accounts
     */
    @NotNull
    @Unmodifiable
    public List<Account> page(@Nullable final String after, final int limit) {
        return List.copyOf(this.jdbc.sql("SELECT " + COLUMNS + " FROM account WHERE username > ? ORDER BY username "
                + "LIMIT ?").param(after == null ? "" : after).param(limit).query(AccountRows::map).list());
    }

    /**
     * Returns a page of the accounts whose username, display name or address contains a text, in username order.
     *
     * @param text  the text, matched without regard to case; {@code %} and {@code _} match themselves
     * @param after the last username of the previous page, or {@code null} for the first page
     * @param limit the most accounts to return
     * @return the accounts
     */
    @NotNull
    @Unmodifiable
    public List<Account> search(@NotNull final String text, @Nullable final String after, final int limit) {
        final String pattern = "%" + text.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_") + "%";
        return List.copyOf(this.jdbc.sql("SELECT " + COLUMNS + " FROM account WHERE username > ? AND (username LIKE ? "
                        + "OR lower(display_name) LIKE ? OR coalesce(email, '') LIKE ?) ORDER BY username LIMIT ?")
                .param(after == null ? "" : after).param(pattern).param(pattern).param(pattern).param(limit)
                .query(AccountRows::map).list());
    }

    /**
     * Stores a new account.
     *
     * @param account the account
     * @throws org.springframework.dao.DuplicateKeyException if the username or the address is taken
     */
    public void insert(@NotNull final Account account) {
        this.jdbc.sql("INSERT INTO account (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .param(account.id()).param(account.username()).param(account.displayName()).param(account.email())
                .param(account.passwordHash()).param(account.role().name()).param(account.state().name())
                .param(Timestamp.from(account.createdAt()))
                .param(account.lastSignInAt() == null ? null : Timestamp.from(account.lastSignInAt()))
                .param(account.version()).update();
    }

    /**
     * Replaces an account's password hash.
     *
     * @param id   the account
     * @param hash the new hash, or {@code null} to remove the password
     * @return the number of changed rows
     */
    public int updatePassword(@NotNull final UUID id, @Nullable final String hash) {
        return this.jdbc.sql("UPDATE account SET password_hash = ?, version = version + 1 WHERE id = ?").param(hash)
                .param(id).update();
    }

    /**
     * Replaces an account's e-mail address.
     *
     * @param id    the account
     * @param email the new address, checked and in lower case
     * @return the number of changed rows
     * @throws org.springframework.dao.DuplicateKeyException if another account has the address
     */
    public int updateEmail(@NotNull final UUID id, @NotNull final String email) {
        return this.jdbc.sql("UPDATE account SET email = ?, version = version + 1 WHERE id = ?").param(email)
                .param(id).update();
    }

    /**
     * Replaces an account's e-mail address if the account still has the given version.
     *
     * @param id      the account
     * @param email   the new address, checked and in lower case
     * @param version the version the change is based on
     * @return the number of changed rows: 0 if the account changed meanwhile
     * @throws org.springframework.dao.DuplicateKeyException if another account has the address
     */
    public int updateEmail(@NotNull final UUID id, @NotNull final String email, final long version) {
        return this.jdbc.sql("UPDATE account SET email = ?, version = version + 1 WHERE id = ? AND version = ?")
                .param(email).param(id).param(version).update();
    }

    /**
     * Replaces an account's display name.
     *
     * @param id          the account
     * @param displayName the new name
     * @return the number of changed rows
     */
    public int updateDisplayName(@NotNull final UUID id, @NotNull final String displayName) {
        return this.jdbc.sql("UPDATE account SET display_name = ?, version = version + 1 WHERE id = ?")
                .param(displayName).param(id).update();
    }

    /**
     * Replaces an account's role and state, if the row still has the expected version.
     *
     * @param id      the account
     * @param role    the new role
     * @param state   the new state
     * @param version the version the change is based on
     * @return the number of changed rows: 0 if the account changed in the meantime or is gone
     */
    public int updateRoleAndState(@NotNull final UUID id,
                                  @NotNull final InstanceRole role,
                                  @NotNull final AccountState state,
                                  final long version) {
        return this.jdbc.sql("UPDATE account SET instance_role = ?, state = ?, version = version + 1 WHERE id = ? "
                + "AND version = ?").param(role.name()).param(state.name()).param(id).param(version).update();
    }

    /**
     * Records a finished sign-in.
     *
     * @param id the account
     * @param at when
     */
    public void recordSignIn(@NotNull final UUID id, @NotNull final Instant at) {
        this.jdbc.sql("UPDATE account SET last_sign_in_at = ? WHERE id = ?").param(Timestamp.from(at)).param(id)
                .update();
    }

    /**
     * Maps a row.
     *
     * @param row    the result set on the row
     * @param number the row's number
     * @return the account
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    static Account map(@NotNull final ResultSet row, final int number) throws SQLException {
        final Timestamp last = row.getTimestamp("last_sign_in_at");
        return new Account(row.getObject("id", UUID.class), row.getString("username"), row.getString("display_name"),
                row.getString("email"), row.getString("password_hash"),
                InstanceRole.valueOf(row.getString("instance_role")), AccountState.valueOf(row.getString("state")),
                row.getTimestamp("created_at").toInstant(), last == null ? null : last.toInstant(),
                row.getLong("version"));
    }
}
