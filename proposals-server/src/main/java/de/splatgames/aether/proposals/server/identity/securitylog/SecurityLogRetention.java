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

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps the security log to the retention time the administrator sets, by deleting older entries.
 *
 * <p>The retention is the instance setting {@value #SETTING}, in days, between {@value #MIN_DAYS} and
 * {@value #MAX_DAYS}; {@value #DEFAULT_DAYS} when none is stored. {@link SecurityLogPruner} calls {@link #prune()}
 * regularly. Entries are deleted oldest first in batches of {@value #BATCH}, each batch in a transaction of its own, so
 * a large backlog never holds a long lock and writing new entries never waits for it. Each run that deleted something
 * leaves one entry of {@link SecurityEventKind#SECURITY_LOG_PRUNED}, so the deletion itself stays visible.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread. Two runs at once delete each entry once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SecurityLogRetention {

    /**
     * The name of the instance setting with the retention in days.
     */
    @NotNull
    public static final String SETTING = "security-log.retention-days";

    /**
     * The retention when none is set.
     */
    public static final int DEFAULT_DAYS = 365;

    /**
     * The shortest retention an administrator may set.
     */
    public static final int MIN_DAYS = 30;

    /**
     * The longest retention an administrator may set: ten years.
     */
    public static final int MAX_DAYS = 3650;

    /**
     * The most entries one batch deletes.
     */
    public static final int BATCH = 5000;

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The security log, for the entry about the deletion.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Runs each batch in a transaction of its own.
     */
    @NotNull
    private final TransactionTemplate batches;

    /**
     * Creates the component.
     *
     * @param jdbc         the database
     * @param events       the security log
     * @param clock        tells the time
     * @param transactions runs each batch in a transaction of its own
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecurityLogRetention(@NotNull final JdbcClient jdbc,
                                @NotNull final SecurityEvents events,
                                @NotNull final Clock clock,
                                @NotNull final PlatformTransactionManager transactions) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.batches = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
    }

    /**
     * Returns the retention.
     *
     * @return the days entries are kept; {@link #DEFAULT_DAYS} if none or an unusable value is stored
     */
    @Transactional(readOnly = true)
    public int days() {
        final String stored = this.jdbc.sql("SELECT setting_value FROM instance_setting WHERE name = ?")
                .param(SETTING).query(String.class).optional().orElse("");
        try {
            final int days = Integer.parseInt(stored.strip());
            return days >= MIN_DAYS && days <= MAX_DAYS ? days : DEFAULT_DAYS;
        } catch (final NumberFormatException unset) {
            return DEFAULT_DAYS;
        }
    }

    /**
     * Checks a retention an administrator wants to set.
     *
     * @param days the days
     * @return {@code days}
     * @throws IllegalArgumentException if it is outside {@value #MIN_DAYS} to {@value #MAX_DAYS}
     */
    public static int requireDays(final int days) {
        if (days < MIN_DAYS || days > MAX_DAYS) {
            throw new IllegalArgumentException("The security log is kept " + MIN_DAYS + " to " + MAX_DAYS
                    + " days, not " + days);
        }
        return days;
    }

    /**
     * Deletes the entries older than the retention.
     *
     * @return how many entries were deleted
     */
    public int prune() {
        final int days = this.days();
        final Instant cutoff = this.clock.instant().minus(Duration.ofDays(days));
        int deleted = 0;
        while (true) {
            final Integer batch = this.batches.execute(status -> this.jdbc.sql("DELETE FROM security_event WHERE id "
                            + "IN (SELECT id FROM security_event WHERE occurred_at < ? ORDER BY id LIMIT ? FOR UPDATE "
                            + "SKIP LOCKED)")
                    .param(Timestamp.from(cutoff)).param(BATCH).update());
            final int count = batch == null ? 0 : batch;
            deleted += count;
            if (count < BATCH) {
                break;
            }
        }
        if (deleted > 0) {
            this.events.event(SecurityEventKind.SECURITY_LOG_PRUNED).detail("deleted", deleted)
                    .detail("retentionDays", days).recordAlone();
        }
        return deleted;
    }
}
