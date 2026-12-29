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

package de.splatgames.aether.proposals.server.notification.mail;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Sends the daily digests in the background, from a set hour of the day in UTC on.
 *
 * <p>The runner looks every few minutes; since a person gets at most one digest a day, looking again sends only the
 * digests not sent yet, for example after a restart or a failed run. A failed run is logged and tried at the next look.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class DigestRunner implements SmartLifecycle {

    /**
     * How often the runner looks.
     */
    @NotNull
    public static final Duration EVERY = Duration.ofMinutes(10);

    /**
     * How long after the start the runner first looks.
     */
    @NotNull
    private static final Duration FIRST = Duration.ofMinutes(2);

    /**
     * The log.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(DigestRunner.class);

    /**
     * The digests.
     */
    @NotNull
    private final DailyDigests digests;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * The hour of the day in UTC from which the day's digests go out, 0 to 23.
     */
    private final int hour;

    /**
     * The timer, while running.
     */
    @Nullable
    private volatile ScheduledExecutorService timer;

    /**
     * The scheduled looks, while running.
     */
    @Nullable
    private volatile ScheduledFuture<?> runs;

    /**
     * Creates the runner.
     *
     * @param digests the digests
     * @param clock   the clock
     * @param hour    the hour of the day in UTC from which the day's digests go out, 0 to 23
     * @throws NullPointerException     if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code hour} is out of range
     */
    public DigestRunner(@NotNull final DailyDigests digests, @NotNull final Clock clock,
                        @Value("${proposals.notifications.digest-hour:7}") final int hour) {
        this.digests = Objects.requireNonNull(digests, "digests");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (hour < 0 || hour > 23) {
            throw new IllegalArgumentException("proposals.notifications.digest-hour is 0 to 23, not " + hour);
        }
        this.hour = hour;
    }

    /**
     * Starts the timer.
     */
    @Override
    public synchronized void start() {
        if (this.timer != null) {
            return;
        }
        final ScheduledExecutorService started = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("notification-digests").factory());
        this.runs = started.scheduleWithFixedDelay(this::run, FIRST.toSeconds(), EVERY.toSeconds(), TimeUnit.SECONDS);
        this.timer = started;
    }

    /**
     * Stops the timer; a running look is interrupted.
     */
    @Override
    public synchronized void stop() {
        final ScheduledExecutorService running = this.timer;
        final ScheduledFuture<?> scheduled = this.runs;
        if (scheduled != null) {
            scheduled.cancel(true);
            this.runs = null;
        }
        if (running != null) {
            running.shutdownNow();
            this.timer = null;
        }
    }

    /**
     * Tells whether the timer runs.
     *
     * @return {@code true} between start and stop
     */
    @Override
    public boolean isRunning() {
        return this.timer != null;
    }

    /**
     * Sends the day's digests if the hour has come.
     */
    private void run() {
        try {
            final ZonedDateTime now = this.clock.instant().atZone(ZoneOffset.UTC);
            if (now.getHour() < this.hour) {
                this.digests.sendSwitched();
                return;
            }
            final LocalDate day = now.toLocalDate();
            final int sent = this.digests.send(day);
            if (sent > 0) {
                LOGGER.info("Sent {} daily notification digests for {}", sent, day);
            }
        } catch (final RuntimeException exception) {
            LOGGER.warn("Sending the daily notification digests failed; they are tried again in {}", EVERY,
                    exception);
        }
    }
}
