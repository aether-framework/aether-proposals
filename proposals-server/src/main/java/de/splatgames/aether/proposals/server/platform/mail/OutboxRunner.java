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

package de.splatgames.aether.proposals.server.platform.mail;

import de.splatgames.aether.proposals.server.platform.database.DatabaseTime;
import de.splatgames.aether.proposals.server.platform.mail.delivery.MailEnqueued;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxDelivery;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxStore;
import de.splatgames.aether.proposals.server.platform.mail.delivery.SmtpConnection;
import de.splatgames.aether.proposals.server.platform.mail.digest.MailDigests;
import de.splatgames.aether.proposals.server.platform.mail.template.MailTexts;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Runs the outbox in the background while the server runs.
 *
 * <p>Every {@code proposals.mail.poll} it marks expired mails failed, deletes finished mails older than
 * {@code proposals.mail.retention}, writes the digests that are due, and sends what is due. A new mail is sent right
 * after the transaction that wrote it commits, without waiting for the next round. Up to
 * {@code proposals.mail.workers} mails are on their way at once. A database that is away is logged and tried again in
 * the next round; nothing is lost, since every state is in the database.
 *
 * <p>Without a mail server the rounds still expire, clean up and write digests; mails wait in the outbox until one is
 * set. All times come from the database ({@link DatabaseTime}), so several servers on one database agree on leases and
 * due times even when their own clocks differ.
 *
 * <h2>Thread safety</h2>
 * Safe from any thread; the lifecycle methods are called by Spring.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class OutboxRunner implements SmartLifecycle {

    /**
     * Notes rounds that failed.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxRunner.class);

    /**
     * The guard of a runner without one: sends everything.
     */
    @NotNull
    private static final MailGuard NO_GUARD = (mail, recipient) -> Optional.empty();

    /**
     * How long stopping waits beyond the bound of one try for the round and the mails on their way.
     */
    private static final long FAREWELL_MILLIS = 1_000;

    /**
     * The mail server.
     */
    @NotNull
    private final SmtpConnection smtp;

    /**
     * Holds the mails.
     */
    @NotNull
    private final OutboxStore store;

    /**
     * Writes the mails.
     */
    @NotNull
    private final MailTexts texts;

    /**
     * Intervals and bounds.
     */
    @NotNull
    private final MailSettings settings;

    /**
     * Writes the digests.
     */
    @NotNull
    private final MailDigests digests;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Checks every mail right before it is tried; sends everything unless the application provides one.
     */
    @NotNull
    private final MailGuard guard;

    /**
     * Counts the calls to look for mails, so a worker that is about to end sees a mail that came meanwhile.
     */
    @NotNull
    private final AtomicInteger calls = new AtomicInteger();

    /**
     * One permit for each worker that may run.
     */
    @NotNull
    private final Semaphore free;

    /**
     * Runs the workers, {@code null} while stopped.
     */
    @Nullable
    private volatile ExecutorService workers;

    /**
     * Runs the rounds, {@code null} while stopped.
     */
    @Nullable
    private volatile ScheduledExecutorService timer;

    /**
     * The scheduled rounds, {@code null} while stopped.
     */
    @Nullable
    private volatile ScheduledFuture<?> schedule;

    /**
     * Sends the mails, {@code null} while stopped or without a mail server.
     */
    @Nullable
    private volatile OutboxDelivery delivery;

    /**
     * Whether the lifecycle is started.
     */
    private volatile boolean running;

    /**
     * Creates the runner; Spring instantiates the class while scanning components.
     *
     * @param smtp     the mail server
     * @param store    holds the mails
     * @param texts    writes the mails
     * @param settings intervals and bounds
     * @param digests  writes the digests
     * @param time     the time of the database, which all servers agree on
     * @param guards   the guard the application provides, if any
     */
    @Autowired
    OutboxRunner(@NotNull final SmtpConnection smtp, @NotNull final OutboxStore store, @NotNull final MailTexts texts,
                 @NotNull final MailSettings settings, @NotNull final MailDigests digests,
                 @NotNull final DatabaseTime time, @NotNull final ObjectProvider<MailGuard> guards) {
        this(smtp, store, texts, settings, digests, time.clock(), guards.getIfAvailable(() -> NO_GUARD));
    }

    /**
     * Creates a runner with a given clock.
     *
     * @param smtp     the mail server
     * @param store    holds the mails
     * @param texts    writes the mails
     * @param settings intervals and bounds
     * @param digests  writes the digests
     * @param clock    tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public OutboxRunner(@NotNull final SmtpConnection smtp, @NotNull final OutboxStore store,
                        @NotNull final MailTexts texts, @NotNull final MailSettings settings,
                        @NotNull final MailDigests digests, @NotNull final Clock clock) {
        this(smtp, store, texts, settings, digests, clock, NO_GUARD);
    }

    /**
     * Creates a runner with a given clock and a guard that checks every mail right before it is tried.
     *
     * @param smtp     the mail server
     * @param store    holds the mails
     * @param texts    writes the mails
     * @param settings intervals and bounds
     * @param digests  writes the digests
     * @param clock    tells the time
     * @param guard    may cancel a mail right before it is tried
     * @throws NullPointerException if an argument is {@code null}
     */
    public OutboxRunner(@NotNull final SmtpConnection smtp, @NotNull final OutboxStore store,
                        @NotNull final MailTexts texts, @NotNull final MailSettings settings,
                        @NotNull final MailDigests digests, @NotNull final Clock clock,
                        @NotNull final MailGuard guard) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.smtp = Objects.requireNonNull(smtp, "smtp");
        this.store = Objects.requireNonNull(store, "store");
        this.texts = Objects.requireNonNull(texts, "texts");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.digests = Objects.requireNonNull(digests, "digests");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.free = new Semaphore(settings.workers());
    }

    /**
     * Starts the rounds. Housekeeping (expiry, clean-up, digests) runs on every server; mails are sent only where
     * there is a mail server.
     */
    @Override
    public synchronized void start() {
        if (this.running) {
            return;
        }
        this.running = true;
        if (this.smtp.available()) {
            this.delivery = new OutboxDelivery(this.store, this.texts, this.smtp, this.settings, this.clock,
                    this.guard);
            this.workers = Executors.newVirtualThreadPerTaskExecutor();
        }
        final ScheduledExecutorService rounds = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("mail-outbox").factory());
        this.timer = rounds;
        // The rounds catch every exception themselves, so the returned future never completes with one.
        this.schedule = rounds.scheduleWithFixedDelay(this::round, 0, this.settings.poll().toMillis(),
                TimeUnit.MILLISECONDS);
    }

    /**
     * Stops the rounds, waits for the round and the tries on their way, and returns once no worker runs any more. A
     * try that does not end within its bound is abandoned; its mail keeps its lease and is sent again after the next
     * start.
     */
    @Override
    public synchronized void stop() {
        this.running = false;
        final ScheduledExecutorService rounds = this.timer;
        final OutboxDelivery sending = this.delivery;
        final ExecutorService working = this.workers;
        final ScheduledFuture<?> scheduled = this.schedule;
        if (scheduled != null) {
            scheduled.cancel(false);
        }
        this.schedule = null;
        this.timer = null;
        this.workers = null;
        final long farewell = this.settings.tryTimeout().toMillis() + FAREWELL_MILLIS;
        if (rounds != null) {
            rounds.shutdown();
            awaitQuietly(rounds, farewell);
        }
        if (working != null) {
            working.shutdown();
            if (!awaitQuietly(working, farewell)) {
                LOGGER.info("Mails are still on their way; they are sent again after the next start.");
            }
        }
        if (sending != null) {
            sending.close();
        }
        if (working != null) {
            working.shutdownNow();
            awaitQuietly(working, farewell);
        }
        if (rounds != null) {
            rounds.shutdownNow();
            awaitQuietly(rounds, farewell);
        }
        this.delivery = null;
    }

    /**
     * Tells whether rounds are scheduled.
     *
     * @return {@code true} while started, with or without a mail server
     */
    boolean scheduled() {
        return this.schedule != null;
    }

    /**
     * Tells how often the delivery was woken, for tests that check a wake-up came at once.
     *
     * @return the number of wake-ups since the runner was made
     */
    int wakeUps() {
        return this.calls.get();
    }

    /**
     * Tells whether no worker runs.
     *
     * @return {@code true} if every worker permit is free
     */
    boolean idle() {
        return this.free.availablePermits() == this.settings.workers();
    }

    /**
     * Waits for an executor to end, keeping the interrupt of the calling thread.
     *
     * @param executor the executor, already shut down
     * @param millis   how long to wait at most
     * @return {@code true} if it ended
     */
    private static boolean awaitQuietly(@NotNull final ExecutorService executor, final long millis) {
        try {
            return executor.awaitTermination(millis, TimeUnit.MILLISECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Tells whether the lifecycle is started.
     *
     * @return {@code true} between {@link #start()} and {@link #stop()}
     */
    @Override
    public boolean isRunning() {
        return this.running;
    }

    /**
     * Sends a new mail as soon as its transaction committed; without a transaction at once.
     *
     * @param event tells about the mail
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void enqueued(@NotNull final MailEnqueued event) {
        this.wake();
    }

    /**
     * Has a worker look for due mails, unless all workers are busy; a busy worker looks again before it ends.
     */
    public void wake() {
        this.calls.incrementAndGet();
        final ExecutorService working = this.workers;
        if (working != null && this.delivery != null && this.free.tryAcquire()) {
            try {
                working.execute(this::work);
            } catch (final RejectedExecutionException exception) {
                this.free.release();
            }
        }
    }

    /**
     * Runs one round: expiry, clean-up and digests, then, whatever of that failed, sending. Each step catches its own
     * failure, so one that fails does not keep the others from running.
     */
    void round() {
        try {
            final Instant now = this.clock.instant();
            this.step("expiry", () -> {
                final int expired = this.store.expire(now);
                if (expired > 0) {
                    LOGGER.warn("{} mails could not be sent within their lifetime and are marked failed.", expired);
                }
            });
            this.step("clean-up", () -> this.store.purge(now.minus(this.settings.retention())));
            this.step("digests", () -> this.digests.foldDue(now, this.settings.digestInterval()));
        } finally {
            for (int worker = 0; worker < this.settings.workers(); worker++) {
                this.wake();
            }
        }
    }

    /**
     * Runs one step of a round and logs its failure.
     *
     * @param name what the step does, for the log
     * @param step the step
     */
    private void step(@NotNull final String name, @NotNull final Runnable step) {
        try {
            step.run();
        } catch (final RuntimeException exception) {
            LOGGER.warn("The {} of the mail outbox failed and is repeated in {}: {}.", name, this.settings.poll(),
                    exception.toString());
        }
    }

    /**
     * Sends mails until none is due and nobody called meanwhile.
     */
    private void work() {
        int seen = this.calls.get();
        try {
            while (this.running) {
                final OutboxDelivery sending = this.delivery;
                if (sending == null) {
                    break;
                }
                sending.deliverDue();
                final int now = this.calls.get();
                if (now == seen) {
                    break;
                }
                seen = now;
            }
        } catch (final RuntimeException exception) {
            LOGGER.warn("Sending mails failed and is repeated in the next round: {}.", exception.toString());
        } finally {
            this.free.release();
        }
        if (this.running && seen != this.calls.get()) {
            this.wake();
        }
    }
}
