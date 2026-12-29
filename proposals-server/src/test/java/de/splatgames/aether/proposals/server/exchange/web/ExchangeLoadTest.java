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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.testing.SettableClock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks the bounds on exports and imports: how many run at once, that a turn is freed also when the work fails, and
 * the rate of exports for anybody.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExchangeLoadTest {

    /**
     * A person who is signed in.
     */
    @NotNull
    private static final Actor PERSON = Actor.person(PersonId.of(UUID.randomUUID()));

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("never more than two exports and one import run at once, whatever arrives, and every turn is freed "
            + "also when the work fails")
    void boundsWorkAtOnce(final long seed) throws Exception {
        final Random random = new Random(seed);
        final ExchangeLoad load = new ExchangeLoad(new SignInThrottle(new SettableClock()), Duration.ofSeconds(30));
        final AtomicInteger exporting = new AtomicInteger();
        final AtomicInteger importing = new AtomicInteger();
        final AtomicInteger mostExporting = new AtomicInteger();
        final AtomicInteger mostImporting = new AtomicInteger();
        final int tasks = 20 + random.nextInt(20);
        final ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            final List<Future<?>> futures = new ArrayList<>();
            for (int index = 0; index < tasks; index++) {
                final boolean export = random.nextBoolean();
                final boolean fails = random.nextInt(4) == 0;
                final long work = random.nextInt(3);
                futures.add(pool.submit(() -> {
                    try {
                        if (export) {
                            load.export(PERSON, "192.0.2.1", () -> run(exporting, mostExporting, work, fails));
                        } else {
                            load.importing(() -> run(importing, mostImporting, work, fails));
                        }
                    } catch (final IllegalStateException expected) {
                        // The work failed on purpose; its turn must be free again.
                    }
                }));
            }
            for (final Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(mostExporting.get()).isBetween(1, ExchangeLoad.EXPORTS_AT_ONCE);
        assertThat(mostImporting.get()).isBetween(0, ExchangeLoad.IMPORTS_AT_ONCE);
        assertThat(load.importing(() -> "free")).as("every turn came back").isEqualTo("free");
        assertThat(load.export(PERSON, null, () -> "free")).isEqualTo("free");
    }

    @Test
    @DisplayName("a request that finds the exports busy past its wait is refused with 429, and runs once a turn is "
            + "free")
    void busyIsRefused() throws Exception {
        final ExchangeLoad load = new ExchangeLoad(new SignInThrottle(new SettableClock()), Duration.ofMillis(50));
        final CountDownLatch running = new CountDownLatch(ExchangeLoad.EXPORTS_AT_ONCE);
        final CountDownLatch release = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(ExchangeLoad.EXPORTS_AT_ONCE);
        try {
            final List<Future<String>> holders = new ArrayList<>();
            for (int index = 0; index < ExchangeLoad.EXPORTS_AT_ONCE; index++) {
                holders.add(pool.submit(() -> load.export(PERSON, null, () -> {
                    running.countDown();
                    await(release);
                    return "done";
                })));
            }
            assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> load.export(PERSON, null, () -> "late"))
                    .isInstanceOfSatisfying(ApiException.class, refused ->
                            assertThat(refused.status().value()).isEqualTo(429));
            assertThat(load.importing(() -> "imports have their own turn")).isNotNull();
            release.countDown();
            for (final Future<String> holder : holders) {
                assertThat(holder.get(10, TimeUnit.SECONDS)).isEqualTo("done");
            }
            assertThat(load.export(PERSON, null, () -> "now")).isEqualTo("now");
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("exports for anybody are rated per address; a signed-in person and another address are not held "
            + "back, and the rate lets the address in again after the wait")
    void anonymousExportsAreRated() {
        final SettableClock clock = new SettableClock();
        final ExchangeLoad load = new ExchangeLoad(new SignInThrottle(clock), Duration.ZERO);
        for (int index = 0; index < ExchangeLoad.ANONYMOUS_EXPORTS.perAddress(); index++) {
            assertThat(load.export(null, "192.0.2.1", () -> "zip")).isEqualTo("zip");
        }
        assertThatThrownBy(() -> load.export(null, "192.0.2.1", () -> "zip"))
                .isInstanceOfSatisfying(ApiException.class, refused ->
                        assertThat(refused.status().value()).isEqualTo(429));
        assertThat(load.export(PERSON, "192.0.2.1", () -> "member")).isEqualTo("member");
        assertThat(load.export(null, "192.0.2.2", () -> "neighbor")).isEqualTo("neighbor");
        clock.advance(ExchangeLoad.ANONYMOUS_EXPORTS.addressRefill());
        assertThat(load.export(null, "192.0.2.1", () -> "again")).isEqualTo("again");
    }

    /**
     * Runs a piece of work, recording how many run at once.
     *
     * @param running how many run now
     * @param most    the most that ran at once
     * @param millis  how long the work takes
     * @param fails   whether the work fails at its end
     * @return a value
     * @throws IllegalStateException if {@code fails}
     */
    @NotNull
    private static String run(@NotNull final AtomicInteger running, @NotNull final AtomicInteger most,
                              final long millis, final boolean fails) {
        most.accumulateAndGet(running.incrementAndGet(), Math::max);
        try {
            Thread.sleep(millis);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            running.decrementAndGet();
        }
        if (fails) {
            throw new IllegalStateException("fails on purpose");
        }
        return "ok";
    }

    /**
     * Waits for a latch without a checked exception.
     *
     * @param latch the latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Returns the seeds to run, from {@code proposals.seeds}: a number, or {@code all} for 200.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", "6");
        return LongStream.range(0, setting.equals("all") ? 200 : Long.parseLong(setting));
    }
}
