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


package de.splatgames.aether.proposals.server.testing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;

/**
 * A clock that stands still until a test moves it.
 *
 * <p>Without a start it begins at the current time cut to milliseconds, which PostgreSQL keeps exactly. The class
 * is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestClock extends Clock {

    /**
     * The current instant.
     */
    @NotNull
    private final AtomicReference<Instant> now;

    /**
     * Creates a clock at the current time, cut to milliseconds.
     */
    public TestClock() {
        this(Instant.now().truncatedTo(ChronoUnit.MILLIS));
    }

    /**
     * Creates a clock at an instant.
     *
     * @param start the instant
     */
    public TestClock(@NotNull final Instant start) {
        this.now = new AtomicReference<>(Objects.requireNonNull(start, "start"));
    }

    /**
     * Moves the clock forward.
     *
     * @param step how far
     */
    public void advance(@NotNull final Duration step) {
        this.now.updateAndGet(instant -> instant.plus(step));
    }

    /**
     * Returns UTC.
     *
     * @return UTC
     */
    @NotNull
    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    /**
     * Returns this clock: it always tells UTC.
     *
     * @param zone ignored
     * @return this clock
     */
    @NotNull
    @Override
    public Clock withZone(@NotNull final ZoneId zone) {
        return this;
    }

    /**
     * Returns the current instant.
     *
     * @return the instant the clock stands at
     */
    @NotNull
    @Override
    public Instant instant() {
        return this.now.get();
    }
}
