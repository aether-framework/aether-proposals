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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the sign-in providers.
 *
 * <h2>Thread safety</h2>
 * Stateless and safe for concurrent use; the caller's transaction applies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ProviderRows {

    /**
     * The columns of a provider.
     */
    @NotNull
    private static final String COLUMNS = "id, provider_key, type, preset, label, enabled, issuer, client_id, "
            + "client_secret, authorization_uri, token_uri, jwk_set_uri, user_info_uri, iss_parameter, "
            + "allow_new_accounts, created_at, updated_at, version";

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
    public ProviderRows(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns every provider in label order.
     *
     * @return the providers
     */
    @NotNull
    public List<SignInProvider> all() {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM sign_in_provider ORDER BY lower(label), provider_key")
                .query(ProviderRows::map).list();
    }

    /**
     * Finds a provider by its key.
     *
     * @param key the key
     * @return the provider, or empty
     */
    @NotNull
    public Optional<SignInProvider> findByKey(@NotNull final String key) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM sign_in_provider WHERE provider_key = ?").param(key)
                .query(ProviderRows::map).optional();
    }

    /**
     * Finds a provider by its id.
     *
     * @param id the id
     * @return the provider, or empty
     */
    @NotNull
    public Optional<SignInProvider> findById(@NotNull final UUID id) {
        return this.jdbc.sql("SELECT " + COLUMNS + " FROM sign_in_provider WHERE id = ?").param(id)
                .query(ProviderRows::map).optional();
    }

    /**
     * Inserts a provider.
     *
     * @param provider the provider
     * @throws org.springframework.dao.DuplicateKeyException if the key is taken
     */
    public void insert(@NotNull final SignInProvider provider) {
        this.jdbc.sql("INSERT INTO sign_in_provider (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, "
                        + "?, ?, ?, ?, ?)")
                .param(provider.id()).param(provider.key()).param(provider.type().name())
                .param(provider.preset().name()).param(provider.label()).param(provider.enabled())
                .param(provider.issuer()).param(provider.clientId()).param(provider.sealedSecret())
                .param(provider.authorizationUri()).param(provider.tokenUri()).param(provider.jwkSetUri())
                .param(provider.userInfoUri()).param(provider.issParameter()).param(provider.allowNewAccounts())
                .param(Timestamp.from(provider.createdAt())).param(Timestamp.from(provider.updatedAt()))
                .param(provider.version()).update();
    }

    /**
     * Stores a changed provider if its version is still the stored one, and counts the version up.
     *
     * @param provider the provider with the new values and the version it is based on
     * @return whether the row was changed; {@code false} if another change came first
     */
    public boolean update(@NotNull final SignInProvider provider) {
        return this.jdbc.sql("UPDATE sign_in_provider SET label = ?, enabled = ?, issuer = ?, client_id = ?, "
                        + "client_secret = ?, authorization_uri = ?, token_uri = ?, jwk_set_uri = ?, "
                        + "user_info_uri = ?, iss_parameter = ?, allow_new_accounts = ?, updated_at = ?, "
                        + "version = version + 1 WHERE id = ? AND version = ?")
                .param(provider.label()).param(provider.enabled()).param(provider.issuer())
                .param(provider.clientId()).param(provider.sealedSecret()).param(provider.authorizationUri())
                .param(provider.tokenUri()).param(provider.jwkSetUri()).param(provider.userInfoUri())
                .param(provider.issParameter()).param(provider.allowNewAccounts())
                .param(Timestamp.from(provider.updatedAt())).param(provider.id()).param(provider.version())
                .update() == 1;
    }

    /**
     * Deletes a provider and, through the foreign key, the identities connected with it.
     *
     * @param id the provider
     * @return whether a row was deleted
     */
    public boolean delete(@NotNull final UUID id) {
        return this.jdbc.sql("DELETE FROM sign_in_provider WHERE id = ?").param(id).update() == 1;
    }

    /**
     * Maps a row.
     *
     * @param row    the row
     * @param number its number
     * @return the provider
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static SignInProvider map(@NotNull final ResultSet row, final int number) throws SQLException {
        return new SignInProvider(row.getObject("id", UUID.class), row.getString("provider_key"),
                ProviderType.valueOf(row.getString("type")), ProviderPreset.valueOf(row.getString("preset")),
                row.getString("label"), row.getBoolean("enabled"), row.getString("issuer"),
                row.getString("client_id"), row.getString("client_secret"), row.getString("authorization_uri"),
                row.getString("token_uri"), row.getString("jwk_set_uri"), row.getString("user_info_uri"),
                row.getBoolean("iss_parameter"), row.getBoolean("allow_new_accounts"),
                row.getTimestamp("created_at").toInstant(), row.getTimestamp("updated_at").toInstant(),
                row.getLong("version"));
    }
}
