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

package de.splatgames.aether.proposals.server.platform.markdown.highlight;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.NotNull;

/**
 * The moment by which a {@link CodeHighlighter} must be done with a block.
 *
 * <p>{@link CodeHighlighting} stops waiting at the deadline and shows the block plain whatever the highlighter does;
 * a highlighter that looks at {@link #expired()} in its loops, or hands it to a parser as a cancellation signal,
 * also stops working instead of running on unseen.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeHighlighter#highlight(String, HighlightDeadline)
 */
public final class HighlightDeadline {

    /**
     * A deadline that never passes, for tests and tools that highlight without a bound.
     */
    @NotNull
    private static final HighlightDeadline NEVER = new HighlightDeadline(Long.MAX_VALUE, true, System::nanoTime);

    /**
     * The value of the ticker at which the deadline passes.
     */
    private final long at;

    /**
     * Whether the deadline never passes.
     */
    private final boolean never;

    /**
     * The time in nanoseconds, counted as {@link System#nanoTime()} counts.
     */
    @NotNull
    private final LongSupplier ticker;

    /**
     * Creates a deadline.
     *
     * @param at     the value of the ticker at which it passes
     * @param never  whether it never passes, in which case {@code at} is ignored
     * @param ticker the time in nanoseconds
     */
    private HighlightDeadline(final long at, final boolean never, @NotNull final LongSupplier ticker) {
        this.at = at;
        this.never = never;
        this.ticker = ticker;
    }

    /**
     * Returns a deadline that passes after a time from now.
     *
     * @param time how long from now; zero or negative gives a deadline that has passed
     * @return the deadline
     * @throws NullPointerException if {@code time} is {@code null}
     */
    @NotNull
    public static HighlightDeadline after(@NotNull final Duration time) {
        return after(time, System::nanoTime);
    }

    /**
     * Returns a deadline that passes after a time from now, measured by a time source of the caller's.
     *
     * @param time   how long from now; zero or negative gives a deadline that has passed
     * @param ticker the time in nanoseconds
     * @return the deadline
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static HighlightDeadline after(@NotNull final Duration time, @NotNull final LongSupplier ticker) {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(ticker, "ticker");
        return new HighlightDeadline(ticker.getAsLong() + time.toNanos(), false, ticker);
    }

    /**
     * Returns a deadline that never passes.
     *
     * @return the deadline
     */
    @NotNull
    public static HighlightDeadline never() {
        return NEVER;
    }

    /**
     * Tells whether the deadline has passed.
     *
     * @return {@code true} once the time is up; then the work is no longer wanted
     */
    public boolean expired() {
        return !this.never && this.ticker.getAsLong() - this.at >= 0;
    }

    /**
     * Returns the time that is left.
     *
     * @return the time until the deadline, zero once it passed, or a very long time for a deadline that never passes
     */
    @NotNull
    public Duration remaining() {
        if (this.never) {
            return Duration.ofNanos(Long.MAX_VALUE);
        }
        return Duration.ofNanos(Math.max(0, this.at - this.ticker.getAsLong()));
    }

    /**
     * Returns the time that is left, in words for a log.
     *
     * @return the remaining time or {@code never}
     */
    @NotNull
    @Override
    public String toString() {
        return this.never ? "HighlightDeadline[never]" : "HighlightDeadline[" + this.remaining() + " left]";
    }
}
