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

package de.splatgames.aether.proposals.server.exchange.web;

import de.splatgames.aether.proposals.server.identity.throttle.Rate;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Bounds the memory exports and imports take: each builds or unpacks a whole archive in memory, several megabytes
 * with its copies, so a flood of them could stop the server.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>At most {@value #EXPORTS_AT_ONCE} exports run at once and at most {@value #IMPORTS_AT_ONCE} import; a request
 *       that finds them busy waits up to {@link #SLOT_WAIT} for its turn, then is refused with 429 and a
 *       {@code Retry-After}, so memory stays bounded however many requests arrive.</li>
 *   <li>Exports for somebody who is not signed in, of public projects, are rated per address and overall by
 *       {@link #ANONYMOUS_EXPORTS}; people who are signed in are not rated, only queued.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ExchangeLoad {

    /**
     * How many exports run at once.
     */
    public static final int EXPORTS_AT_ONCE = 2;

    /**
     * How many imports run at once.
     */
    public static final int IMPORTS_AT_ONCE = 1;

    /**
     * How long a request waits for a running export or import to finish before it is refused.
     */
    @NotNull
    public static final Duration SLOT_WAIT = Duration.ofSeconds(10);

    /**
     * How often anybody who is not signed in may export: 30 at speed per address, then one every 30 seconds; 120 at
     * speed from all addresses together, then one a second.
     */
    @NotNull
    public static final Rate ANONYMOUS_EXPORTS = new Rate("export", 30, Duration.ofSeconds(30), 120,
            Duration.ofSeconds(1));

    /**
     * Rates exports for anybody.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * How long a request waits for its turn.
     */
    @NotNull
    private final Duration slotWait;

    /**
     * The turns of exports.
     */
    @NotNull
    private final Semaphore exports = new Semaphore(EXPORTS_AT_ONCE, true);

    /**
     * The turns of imports.
     */
    @NotNull
    private final Semaphore imports = new Semaphore(IMPORTS_AT_ONCE, true);

    /**
     * Creates the bounds.
     *
     * @param throttle rates exports for anybody
     * @throws NullPointerException if {@code throttle} is {@code null}
     */
    @Autowired
    public ExchangeLoad(@NotNull final SignInThrottle throttle) {
        this(throttle, SLOT_WAIT);
    }

    /**
     * Creates the bounds with another wait for a turn, for tests.
     *
     * @param throttle rates exports for anybody
     * @param slotWait how long a request waits for its turn; not negative
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code slotWait} is negative
     */
    ExchangeLoad(@NotNull final SignInThrottle throttle, @NotNull final Duration slotWait) {
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.slotWait = Objects.requireNonNull(slotWait, "slotWait");
        if (slotWait.isNegative()) {
            throw new IllegalArgumentException("The wait for a turn must not be negative");
        }
    }

    /**
     * Runs an export in its turn, after rating it if nobody is signed in.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param address the client's address, or {@code null} if unknown
     * @param work    the export
     * @param <T>     what the export gives
     * @return what the export gave
     * @throws NullPointerException if {@code work} is {@code null}
     * @throws ApiException         with status 429 if the address or everybody exported too often, or the exports
     *                              stayed busy for {@link #SLOT_WAIT}; any exception of {@code work}
     */
    @NotNull
    public <T> T export(@Nullable final Actor actor, @Nullable final String address, @NotNull final Supplier<T> work) {
        Objects.requireNonNull(work, "work");
        if (actor == null) {
            final Duration wait = this.throttle.spend(ANONYMOUS_EXPORTS, address);
            if (!wait.isZero()) {
                throw ApiException.tooManyRequests("Too many exports from here; try again in "
                        + SignInThrottle.words(wait), wait);
            }
        }
        return this.inTurn(this.exports, "exports", work);
    }

    /**
     * Runs an import in its turn.
     *
     * @param work the import
     * @param <T>  what the import gives
     * @return what the import gave
     * @throws NullPointerException if {@code work} is {@code null}
     * @throws ApiException         with status 429 if another import stayed busy for {@link #SLOT_WAIT}; any exception
     *                              of {@code work}
     */
    @NotNull
    public <T> T importing(@NotNull final Supplier<T> work) {
        return this.inTurn(this.imports, "imports", Objects.requireNonNull(work, "work"));
    }

    /**
     * Runs work once a turn is free, and frees the turn after it, also when it fails.
     *
     * @param turns the turns
     * @param what  the plural name of the work, for the refusal
     * @param work  the work
     * @param <T>   what the work gives
     * @return what the work gave
     * @throws ApiException with status 429 if no turn came free in time
     */
    @NotNull
    private <T> T inTurn(@NotNull final Semaphore turns, @NotNull final String what,
                         @NotNull final Supplier<T> work) {
        final boolean acquired;
        try {
            acquired = turns.tryAcquire(this.slotWait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw ApiException.tooManyRequests("The server is stopping; try again in a moment", SLOT_WAIT);
        }
        if (!acquired) {
            throw ApiException.tooManyRequests("The server is busy with other " + what + "; try again in a moment",
                    SLOT_WAIT);
        }
        try {
            return work.get();
        } finally {
            turns.release();
        }
    }
}
