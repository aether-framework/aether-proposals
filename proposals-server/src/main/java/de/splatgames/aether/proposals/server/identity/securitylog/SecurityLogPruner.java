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

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Runs {@link SecurityLogRetention#prune()} a minute after the start and then every {@link #EVERY}, on a daemon
 * thread of its own.
 *
 * <p>A failed run is logged and tried again at the next turn; it never stops the server.
 *
 * <h2>Thread safety</h2>
 * Started and stopped by Spring; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class SecurityLogPruner implements SmartLifecycle {

    /**
     * How often the log is pruned.
     */
    @NotNull
    public static final Duration EVERY = Duration.ofHours(6);

    /**
     * The wait after the start before the first run, so the start itself is not slowed down.
     */
    @NotNull
    private static final Duration FIRST = Duration.ofMinutes(1);

    /**
     * The log of the server.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(SecurityLogPruner.class);

    /**
     * Deletes the old entries.
     */
    @NotNull
    private final SecurityLogRetention retention;

    /**
     * The timer, while running.
     */
    @Nullable
    private volatile ScheduledExecutorService timer;

    /**
     * The scheduled runs, while running.
     */
    @Nullable
    private volatile ScheduledFuture<?> runs;

    /**
     * Creates the pruner.
     *
     * @param retention deletes the old entries
     * @throws NullPointerException if {@code retention} is {@code null}
     */
    public SecurityLogPruner(@NotNull final SecurityLogRetention retention) {
        this.retention = Objects.requireNonNull(retention, "retention");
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
                Thread.ofPlatform().daemon().name("security-log-pruner").factory());
        this.runs = started.scheduleWithFixedDelay(this::run, FIRST.toSeconds(), EVERY.toSeconds(), TimeUnit.SECONDS);
        this.timer = started;
    }

    /**
     * Stops the timer; a run under way is interrupted between batches at the latest.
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
     * @return {@code true} between {@link #start()} and {@link #stop()}
     */
    @Override
    public boolean isRunning() {
        return this.timer != null;
    }

    /**
     * Runs one pruning, logging a failure instead of throwing it, which would end the timer.
     */
    private void run() {
        try {
            final int deleted = this.retention.prune();
            if (deleted > 0) {
                LOGGER.info("Deleted {} security log entries older than the retention time", deleted);
            }
        } catch (final RuntimeException exception) {
            LOGGER.warn("Pruning the security log failed; it is tried again in {}", EVERY, exception);
        }
    }
}
