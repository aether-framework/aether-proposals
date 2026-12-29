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

package de.splatgames.aether.proposals.server.identity.setup;

import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.net.URI;
import java.net.URISyntaxException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The settings of the instance an administrator changes at run time, kept in the table {@code instance_setting}, and
 * the locks for check-then-change work.
 *
 * <h2>The public address</h2>
 * The address people open the instance at, such as {@code https://proposals.example.org}. Links in e-mails, the relying
 * party of passkeys and the return address of sign-in providers are made from it; when it starts with {@code https},
 * session and CSRF cookies are marked {@code Secure}, also behind a proxy that ends TLS. An administrator sets it at
 * run time; until then, the one configured as {@code proposals.public-address} ({@code PROPOSALS_PUBLIC_ADDRESS}) is
 * used, the same one the foot of every mail links to.
 *
 * <h2>Locks</h2>
 * {@link #lock(String)} locks one of the rows named {@code lock.*} until the transaction ends, so that a check and the
 * change that depends on it run alone: two first-run setups, or two administrators taking each other's role.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use. Values are read from the database, except the public address, which every request needs:
 * it is kept in memory and read again after every change through {@link #set(String, String, UUID)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class InstanceSettings {

    /**
     * The name of the setting with the public address.
     */
    @NotNull
    public static final String PUBLIC_ADDRESS = "public.address";

    /**
     * The name of the lock the first-run setup holds.
     */
    @NotNull
    public static final String SETUP_LOCK = "lock.setup";

    /**
     * The name of the lock every change of an administrator's role or state holds.
     */
    @NotNull
    public static final String ADMINISTRATORS_LOCK = "lock.administrators";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The clock changes are stamped with.
     */
    @NotNull
    private final Clock clock;

    /**
     * The public address as last read, or {@code null} until it is read.
     */
    @NotNull
    private final AtomicReference<CachedAddress> address = new AtomicReference<>();

    /**
     * The public address from the configuration ({@code proposals.public-address}), normalized; empty if none is
     * configured. It stands until an administrator sets one, which then wins.
     */
    @NotNull
    private final String configuredAddress;

    /**
     * Creates the settings.
     *
     * @param jdbc              the database
     * @param clock             the clock changes are stamped with
     * @param configuredAddress the public address from {@code proposals.public-address}, or empty
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the configured address is neither empty nor an http or https address
     */
    public InstanceSettings(@NotNull final JdbcClient jdbc,
                            @NotNull final Clock clock,
                            @NotNull @Value("${proposals.public-address:}") final String configuredAddress) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.clock = Objects.requireNonNull(clock, "clock");
        final String configured = Objects.requireNonNull(configuredAddress, "configuredAddress").strip();
        try {
            this.configuredAddress = configured.isEmpty() ? "" : normalizeAddress(configured);
        } catch (final ApiException exception) {
            throw new IllegalArgumentException("proposals.public-address must be an http or https address such as "
                    + "https://proposals.example.org", exception);
        }
    }

    /**
     * Reads a setting.
     *
     * @param name the setting's name
     * @return the value, or empty if it was never set
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<String> get(@NotNull final String name) {
        return this.jdbc.sql("SELECT setting_value FROM instance_setting WHERE name = ?").param(name)
                .query(String.class).optional();
    }

    /**
     * Stores a setting.
     *
     * @param name  the setting's name; never one of the locks
     * @param value the value
     * @param by    the account that changed it, or {@code null} for the server
     * @throws IllegalArgumentException if {@code name} names a lock
     */
    @Transactional
    public void set(@NotNull final String name, @NotNull final String value, @Nullable final UUID by) {
        if (name.startsWith("lock.")) {
            throw new IllegalArgumentException("The row " + name + " is a lock, not a setting");
        }
        this.jdbc.sql("INSERT INTO instance_setting (name, setting_value, updated_at, updated_by) VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT (name) DO UPDATE SET setting_value = EXCLUDED.setting_value, "
                        + "updated_at = EXCLUDED.updated_at, updated_by = EXCLUDED.updated_by")
                .param(name).param(value).param(Timestamp.from(this.clock.instant())).param(by).update();
        if (PUBLIC_ADDRESS.equals(name)) {
            this.address.set(null);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new ForgetAddress());
            }
        }
    }

    /**
     * Locks one of the {@code lock.*} rows until the caller's transaction ends.
     *
     * @param name the lock's name
     * @throws IllegalStateException if no transaction is active or the lock row is missing
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(@NotNull final String name) {
        final Optional<String> row = this.jdbc.sql("SELECT name FROM instance_setting WHERE name = ? FOR UPDATE")
                .param(name).query(String.class).optional();
        if (row.isEmpty()) {
            throw new IllegalStateException("The lock row " + name + " is missing from instance_setting");
        }
    }

    /**
     * Returns the public address: the one an administrator set, else the one of {@code proposals.public-address}.
     *
     * @return the address without a trailing slash, or empty if none is set or configured
     */
    @NotNull
    public Optional<URI> publicAddress() {
        CachedAddress cached = this.address.get();
        if (cached == null) {
            cached = new CachedAddress(this.get(PUBLIC_ADDRESS).filter(text -> !text.isEmpty())
                    .or(() -> Optional.of(this.configuredAddress).filter(text -> !text.isEmpty())).map(URI::create)
                    .orElse(null));
            if (!TransactionSynchronizationManager.isActualTransactionActive()) {
                this.address.compareAndSet(null, cached);
            }
        }
        return Optional.ofNullable(cached.value());
    }

    /**
     * Returns the public address or refuses the request that needs it.
     *
     * @param what what needs the address, for the refusal, for example {@code Passkeys}
     * @return the address without a trailing slash
     * @throws ApiException with status 409 and the type {@link ProblemType#PUBLIC_ADDRESS_MISSING} if no address is set
     */
    @NotNull
    public URI requirePublicAddress(@NotNull final String what) {
        return this.publicAddress().orElseThrow(() -> ApiException.conflict(ProblemType.PUBLIC_ADDRESS_MISSING,
                what + " need the instance's public "
                + "address; an administrator sets it in the instance settings"));
    }

    /**
     * Tells whether the instance is reached over {@code https}.
     *
     * @return {@code true} if the public address starts with {@code https}
     */
    public boolean secure() {
        return this.publicAddress().map(address -> "https".equals(address.getScheme())).orElse(false);
    }

    /**
     * Checks and normalizes a public address: {@code http} or {@code https}, a host, no user, query or fragment; the
     * scheme and host in lower case, without a trailing slash.
     *
     * @param text the address as sent
     * @return the normalized address
     * @throws ApiException with status 422 if it is no such address
     */
    @NotNull
    public static String normalizeAddress(@Nullable final String text) {
        final String value = text == null ? "" : text.strip();
        final URI uri;
        try {
            uri = new URI(value);
        } catch (final URISyntaxException exception) {
            throw invalidAddress(value);
        }
        final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!("http".equals(scheme) || "https".equals(scheme)) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw invalidAddress(value);
        }
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (uri.getPort() < 0 ? "" : ":" + uri.getPort())
                + path;
    }

    /**
     * Returns the refusal of an address that is not one.
     *
     * @param value the address as sent
     * @return the exception
     */
    @NotNull
    private static ApiException invalidAddress(@NotNull final String value) {
        return ApiException.invalid("publicAddress", "public-address-invalid", "\""
                + (value.length() > 80 ? value.substring(0, 80) + "..." : value)
                + "\" is no public address; it looks like https://proposals.example.org");
    }

    /**
     * Forgets the cached public address when a transaction that changed it ends, since a reader may have cached the
     * old value while the change was uncommitted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class ForgetAddress implements TransactionSynchronization {

        /**
         * Creates the synchronization.
         */
        ForgetAddress() {
            // There is no state to initialize.
        }

        /**
         * Forgets the address.
         *
         * @param status how the transaction ended
         */
        @Override
        public void afterCompletion(final int status) {
            InstanceSettings.this.address.set(null);
        }
    }

    /**
     * The public address as read once.
     *
     * @param value the address, or {@code null} if none is set
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CachedAddress(@Nullable URI value) {
    }
}
