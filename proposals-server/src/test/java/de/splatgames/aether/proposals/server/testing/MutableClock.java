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
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;

/**
 * The server's clock in tests: the system clock plus an offset a test moves forward, for expiries and waits.
 *
 * <p>A test that moves it calls {@link #reset()} afterwards, since the server and its clock are shared by every test
 * class of the test JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MutableClock extends Clock {

    /**
     * The offset to the system clock.
     */
    @NotNull
    private final AtomicReference<Duration> offset = new AtomicReference<>(Duration.ZERO);

    /**
     * Creates the clock at the system time.
     */
    public MutableClock() {
        // Starts without an offset.
    }

    /**
     * Moves the clock forward.
     *
     * @param amount how far
     */
    public void advance(@NotNull final Duration amount) {
        this.offset.updateAndGet(current -> current.plus(amount));
    }

    /**
     * Brings the clock back to the system time.
     */
    public void reset() {
        this.offset.set(Duration.ZERO);
    }

    /**
     * Returns the zone, UTC.
     *
     * @return UTC
     */
    @NotNull
    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    /**
     * Returns this clock; it has only one zone.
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
     * Returns the system time plus the offset.
     *
     * @return the time
     */
    @NotNull
    @Override
    public Instant instant() {
        return Instant.now().plus(this.offset.get());
    }
}
