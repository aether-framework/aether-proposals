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

package de.splatgames.aether.proposals.server.notification.delivery;

import de.splatgames.aether.proposals.server.notification.inbox.Inbox;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Works through the notification journal on a thread of its own: woken after every change that raised events, and
 * every {@value #SWEEP_SECONDS} seconds besides, for retries and for events another server wrote.
 *
 * <p>When it starts it works through whatever the journal holds, so events committed before a crash or a stop are
 * delivered once the server is back. Once an hour it also deletes inbox entries read longer ago than
 * {@code proposals.notifications.retention} (180 days unless set) and digest records older than
 * {@value #DIGEST_DAYS} days.
 *
 * <p>Thread-safe: all work runs on the one thread, so {@link #drain} returns once everything due before the call was
 * worked through.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class NotificationWorker implements SmartLifecycle {

    /**
     * How often the journal is looked at without being woken, in seconds.
     */
    static final int SWEEP_SECONDS = 30;

    /**
     * How long digest records are kept, in days.
     */
    static final int DIGEST_DAYS = 30;

    /**
     * How many events one round expands before it delivers.
     */
    private static final int EVENTS_PER_ROUND = 50;

    /**
     * How many rounds one wake runs at most, so a flood of events never starves the timer.
     */
    private static final int ROUNDS = 1_000;

    /**
     * How often old entries are deleted.
     */
    @NotNull
    private static final Duration FORGET_EVERY = Duration.ofHours(1);

    /**
     * The log.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationWorker.class);

    /**
     * The delivery.
     */
    @NotNull
    private final Fanout fanout;

    /**
     * The inbox, for deleting old entries.
     */
    @NotNull
    private final Inbox inbox;

    /**
     * The database, for deleting old digest records.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * How long read entries are kept.
     */
    @NotNull
    private final Duration retention;

    /**
     * The thread, {@code null} while stopped.
     */
    @Nullable
    private volatile ScheduledExecutorService thread;

    /**
     * The sweeps, {@code null} while stopped.
     */
    @Nullable
    private volatile ScheduledFuture<?> sweeps;

    /**
     * When old entries were deleted last, {@code null} before the first time.
     */
    @Nullable
    private Instant forgotten;

    /**
     * Creates the worker.
     *
     * @param fanout    the delivery
     * @param inbox     the inbox
     * @param database  the database
     * @param clock     tells the time
     * @param retention how long read entries are kept, at least a day
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code retention} is shorter than a day
     */
    public NotificationWorker(@NotNull final Fanout fanout, @NotNull final Inbox inbox,
                              @NotNull final JdbcClient database, @NotNull final Clock clock,
                              @Value("${proposals.notifications.retention:180d}") @NotNull final Duration retention) {
        this.fanout = Objects.requireNonNull(fanout, "fanout");
        this.inbox = Objects.requireNonNull(inbox, "inbox");
        this.database = Objects.requireNonNull(database, "database");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (Objects.requireNonNull(retention, "retention").compareTo(Duration.ofDays(1)) < 0) {
            throw new IllegalArgumentException("proposals.notifications.retention is at least a day, not "
                    + retention);
        }
        this.retention = retention;
    }

    /**
     * Starts the thread and works through what the journal holds.
     */
    @Override
    public synchronized void start() {
        if (this.thread != null) {
            return;
        }
        final ScheduledExecutorService started = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("notification-worker").factory());
        this.sweeps = started.scheduleWithFixedDelay(this::sweep, 0, SWEEP_SECONDS, TimeUnit.SECONDS);
        this.thread = started;
    }

    /**
     * Stops the thread; what is left in the journal waits for the next start.
     */
    @Override
    public synchronized void stop() {
        final ScheduledExecutorService running = this.thread;
        final ScheduledFuture<?> scheduled = this.sweeps;
        this.thread = null;
        this.sweeps = null;
        if (scheduled != null) {
            scheduled.cancel(false);
        }
        if (running != null) {
            running.shutdownNow();
            try {
                if (!running.awaitTermination(10, TimeUnit.SECONDS)) {
                    LOGGER.warn("The notification worker did not stop within 10 seconds");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Tells whether the thread runs.
     *
     * @return {@code true} while started
     */
    @Override
    public boolean isRunning() {
        return this.thread != null;
    }

    /**
     * Wakes the worker to deliver what is due; does nothing while it is stopped.
     */
    public void kick() {
        final ScheduledExecutorService running = this.thread;
        if (running != null) {
            try {
                running.execute(this::work);
            } catch (final RejectedExecutionException stopping) {
                // Stopping: the journal keeps the events for the next start.
            }
        }
    }

    /**
     * Waits until everything due before the call was worked through.
     *
     * @param timeout how long to wait at most
     * @return {@code true} once done, {@code false} if the worker is stopped or the time ran out
     * @throws NullPointerException if {@code timeout} is {@code null}
     */
    public boolean drain(@NotNull final Duration timeout) {
        final ScheduledExecutorService running = this.thread;
        if (running == null) {
            return false;
        }
        try {
            final Future<?> done = running.submit(this::work);
            done.get(Objects.requireNonNull(timeout, "timeout").toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (final RejectedExecutionException | TimeoutException | ExecutionException exception) {
            return false;
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Works through the journal and, once an hour, deletes what is old.
     */
    private void sweep() {
        this.work();
        final Instant now = this.clock.instant();
        if (this.forgotten == null || !now.isBefore(this.forgotten.plus(FORGET_EVERY))) {
            this.forgotten = now;
            try {
                this.forget(now);
            } catch (final RuntimeException exception) {
                LOGGER.warn("Deleting old notifications failed; it is tried again in an hour", exception);
            }
        }
    }

    /**
     * Deletes read entries older than the retention and old digest records.
     *
     * @param now the time
     * @return how many entries were deleted
     */
    int forget(@NotNull final Instant now) {
        final int gone = this.inbox.forget(now.minus(this.retention));
        this.database.sql("DELETE FROM notification_digest WHERE created_at < ?")
                .param(Timestamp.from(now.minus(Duration.ofDays(DIGEST_DAYS)))).update();
        return gone;
    }

    /**
     * Expands and delivers until nothing is due.
     */
    private void work() {
        try {
            for (int round = 0; round < ROUNDS && !Thread.currentThread().isInterrupted(); round++) {
                final int expanded = this.fanout.expandDue(EVENTS_PER_ROUND);
                int delivered = 0;
                int batch;
                do {
                    batch = this.fanout.deliverDue();
                    delivered += batch;
                } while (batch > 0 && !Thread.currentThread().isInterrupted() && delivered < Fanout.BATCH * 50);
                if (expanded == 0 && delivered == 0) {
                    return;
                }
            }
        } catch (final RuntimeException exception) {
            LOGGER.warn("Delivering notifications failed; it is tried again in {} seconds", SWEEP_SECONDS,
                    exception);
        }
    }
}
