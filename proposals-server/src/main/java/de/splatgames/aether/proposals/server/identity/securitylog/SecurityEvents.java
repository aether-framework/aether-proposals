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

package de.splatgames.aether.proposals.server.identity.securitylog;

import de.splatgames.aether.proposals.server.identity.account.Account;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes and reads the security log.
 *
 * <h2>Writing</h2>
 * <pre>{@code
 * events.event(SecurityEventKind.PASSWORD_CHANGED).self(account).record();
 * events.event(SecurityEventKind.SIGN_IN_FAILED).subject(known).detail("method", "password").recordAlone();
 * }</pre>
 * {@link Entry#record()} writes in the caller's transaction, so the entry is kept exactly when the change it describes
 * is. {@link Entry#recordAlone()} writes in a transaction of its own, for refusals whose transaction rolls back: a
 * failed
 * sign-in is logged even though nothing else is kept. The address and the {@code User-Agent} of the current request are
 * taken automatically.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use; an {@link Entry} belongs to the thread that made it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class SecurityEvents {

    /**
     * The most characters of one detail value; longer values are cut.
     */
    public static final int MAX_DETAIL_LENGTH = 200;

    /**
     * The most entries of one page.
     */
    public static final int MAX_PAGE = 200;

    /**
     * The most characters of the stored {@code User-Agent}.
     */
    private static final int MAX_USER_AGENT = 256;

    /**
     * The most characters of the stored address.
     */
    private static final int MAX_ADDRESS = 64;

    /**
     * What a detail's name looks like: a camelCase word.
     */
    @NotNull
    private static final Pattern DETAIL_NAME = Pattern.compile("[a-z][A-Za-z0-9]{0,31}");

    /**
     * Writes and reads the details as JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The clock entries are stamped with.
     */
    @NotNull
    private final Clock clock;

    /**
     * Runs a write in the caller's transaction, or in a new one without.
     */
    @NotNull
    private final TransactionTemplate joined;

    /**
     * Runs a write in a transaction of its own.
     */
    @NotNull
    private final TransactionTemplate alone;

    /**
     * Creates the service.
     *
     * @param jdbc         the database
     * @param clock        the clock entries are stamped with
     * @param transactions the transaction manager
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecurityEvents(@NotNull final JdbcClient jdbc,
                          @NotNull final Clock clock,
                          @NotNull final PlatformTransactionManager transactions) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.joined = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.alone = new TransactionTemplate(transactions);
        this.alone.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Starts an entry.
     *
     * @param kind what happened
     * @return the entry, written by {@link Entry#record()} or {@link Entry#recordAlone()}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public Entry event(@NotNull final SecurityEventKind kind) {
        return new Entry(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Returns a page of the log, newest first.
     *
     * @param account only entries whose actor or subject had this username, or {@code null} for all
     * @param kind    only entries of this kind, or {@code null} for all
     * @param before  only entries with a lower number, or {@code null} to start at the newest
     * @param limit   the most entries, 1 to {@value #MAX_PAGE}
     * @return the entries, newest first
     * @throws IllegalArgumentException if {@code limit} is outside 1 to {@value #MAX_PAGE}
     */
    @NotNull
    @Unmodifiable
    public List<SecurityEvent> page(@Nullable final String account,
                                    @Nullable final SecurityEventKind kind,
                                    @Nullable final Long before,
                                    final int limit) {
        if (limit < 1 || limit > MAX_PAGE) {
            throw new IllegalArgumentException("The limit " + limit + " is outside 1 to " + MAX_PAGE);
        }
        final StringBuilder sql = new StringBuilder("SELECT id, occurred_at, kind, actor_username, subject_username, "
                + "address, user_agent, details FROM security_event WHERE TRUE");
        final List<Object> parameters = new ArrayList<>();
        if (account != null) {
            sql.append(" AND (actor_username = ? OR subject_username = ?)");
            parameters.add(account);
            parameters.add(account);
        }
        if (kind != null) {
            sql.append(" AND kind = ?");
            parameters.add(kind.name());
        }
        if (before != null) {
            sql.append(" AND id < ?");
            parameters.add(before);
        }
        sql.append(" ORDER BY id DESC LIMIT ?");
        parameters.add(limit);
        return List.copyOf(this.jdbc.sql(sql.toString()).params(parameters).query((row, number) -> {
            final Map<String, String> details = new LinkedHashMap<>();
            final JsonNode tree = JSON.readTree(row.getString("details"));
            tree.properties().forEach(property -> details.put(property.getKey(), property.getValue().asString()));
            return new SecurityEvent(row.getLong("id"), row.getTimestamp("occurred_at").toInstant(),
                    SecurityEventKind.valueOf(row.getString("kind")), row.getString("actor_username"),
                    row.getString("subject_username"), row.getString("address"), row.getString("user_agent"),
                    details);
        }).list());
    }

    /**
     * Writes an entry.
     *
     * @param entry the entry
     * @param own   whether it gets a transaction of its own
     */
    private void write(@NotNull final Entry entry, final boolean own) {
        final String details = JSON.writeValueAsString(entry.details);
        (own ? this.alone : this.joined).executeWithoutResult(status -> this.jdbc.sql("INSERT INTO security_event "
                        + "(occurred_at, kind, actor_id, actor_username, subject_id, subject_username, address, "
                        + "user_agent, details) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .param(Timestamp.from(this.clock.instant())).param(entry.kind.name())
                .param(entry.actor == null ? null : entry.actor.id())
                .param(entry.actor == null ? null : entry.actor.username())
                .param(entry.subject == null ? null : entry.subject.id())
                .param(entry.subject == null ? null : entry.subject.username()).param(entry.address)
                .param(entry.userAgent).param(details).update());
    }

    /**
     * Makes a text printable and cuts it.
     *
     * @param text      the text, or {@code null}
     * @param maxLength the most characters
     * @return the text without control characters and at most {@code maxLength} long, or {@code null}
     */
    @Nullable
    private static String cut(@Nullable final String text, final int maxLength) {
        if (text == null) {
            return null;
        }
        final String printable = text.replaceAll("\\p{Cntrl}", " ");
        return printable.length() <= maxLength ? printable : printable.substring(0, maxLength);
    }

    /**
     * An entry being written. Each setter returns the entry; {@link #record()} or {@link #recordAlone()} writes it
     * once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public final class Entry {

        /**
         * What happened.
         */
        @NotNull
        private final SecurityEventKind kind;

        /**
         * The details by name, in the order they were added.
         */
        @NotNull
        private final Map<String, String> details = new LinkedHashMap<>();

        /**
         * The address of the current request, or {@code null} outside a request.
         */
        @Nullable
        private final String address;

        /**
         * The {@code User-Agent} of the current request, or {@code null}.
         */
        @Nullable
        private final String userAgent;

        /**
         * The account that acted, or {@code null}.
         */
        @Nullable
        private Account actor;

        /**
         * The account it happened to, or {@code null}.
         */
        @Nullable
        private Account subject;

        /**
         * Whether the entry was written.
         */
        private boolean recorded;

        /**
         * Starts an entry and takes the address and the {@code User-Agent} of the current request.
         *
         * @param kind what happened
         */
        private Entry(@NotNull final SecurityEventKind kind) {
            this.kind = kind;
            final RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
            if (attributes instanceof final ServletRequestAttributes servlet) {
                final HttpServletRequest request = servlet.getRequest();
                this.address = cut(request.getRemoteAddr(), MAX_ADDRESS);
                this.userAgent = cut(request.getHeader("User-Agent"), MAX_USER_AGENT);
            } else {
                this.address = null;
                this.userAgent = null;
            }
        }

        /**
         * Sets the account that acted.
         *
         * @param who the account, or {@code null} for nobody known
         * @return this entry
         */
        @NotNull
        public Entry actor(@Nullable final Account who) {
            this.actor = who;
            return this;
        }

        /**
         * Sets the account it happened to.
         *
         * @param whom the account, or {@code null}
         * @return this entry
         */
        @NotNull
        public Entry subject(@Nullable final Account whom) {
            this.subject = whom;
            return this;
        }

        /**
         * Sets one account as actor and subject, for what a person does to their own account.
         *
         * @param self the account
         * @return this entry
         * @throws NullPointerException if {@code self} is {@code null}
         */
        @NotNull
        public Entry self(@NotNull final Account self) {
            this.actor = Objects.requireNonNull(self, "self");
            this.subject = self;
            return this;
        }

        /**
         * Adds a detail. A {@code null} value adds nothing; a long value is cut to {@value #MAX_DETAIL_LENGTH}
         * characters.
         *
         * @param name  a camelCase word
         * @param value the value, written as text, or {@code null}
         * @return this entry
         * @throws IllegalArgumentException if {@code name} is not a camelCase word
         */
        @NotNull
        public Entry detail(@NotNull final String name, @Nullable final Object value) {
            if (!DETAIL_NAME.matcher(Objects.requireNonNull(name, "name")).matches()) {
                throw new IllegalArgumentException("The detail name " + name + " is not a camelCase word");
            }
            if (value != null) {
                this.details.put(name, Objects.requireNonNull(cut(value.toString(), MAX_DETAIL_LENGTH)));
            }
            return this;
        }

        /**
         * Writes the entry in the caller's transaction.
         *
         * @throws IllegalStateException if the entry was written already
         */
        public void record() {
            this.mark();
            SecurityEvents.this.write(this, false);
        }

        /**
         * Writes the entry in a transaction of its own, so it is kept when the caller's transaction rolls back.
         *
         * @throws IllegalStateException if the entry was written already
         */
        public void recordAlone() {
            this.mark();
            SecurityEvents.this.write(this, true);
        }

        /**
         * Marks the entry as written.
         *
         * @throws IllegalStateException if it was written already
         */
        private void mark() {
            if (this.recorded) {
                throw new IllegalStateException("The entry was recorded already");
            }
            this.recorded = true;
        }
    }
}
