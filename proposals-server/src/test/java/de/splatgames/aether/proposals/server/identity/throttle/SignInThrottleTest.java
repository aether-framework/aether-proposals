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

package de.splatgames.aether.proposals.server.identity.throttle;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.testing.SettableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks the sign-in throttle: free failures, doubling waits, caps, forgetting, what a success clears, and that a
 * stranger can never lock a real person out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SignInThrottleTest {

    @Test
    @DisplayName("one account from one address waits after five failures, one second first, doubling up to 15 minutes")
    void pairWaitsDouble() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        throttle.succeeded("aiko", "192.0.2.1");
        for (int attempt = 0; attempt < 4; attempt++) {
            throttle.failed("aiko", "192.0.2.1");
        }
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ZERO);

        throttle.failed("aiko", "192.0.2.1");
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.wait("AIKO ", "192.0.2.1")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.wait("leo", "192.0.2.1")).isEqualTo(Duration.ZERO);

        throttle.failed("aiko", "192.0.2.1");
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ofSeconds(2));
        clock.advance(Duration.ofMillis(500));
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ofMillis(1500));

        for (int attempt = 0; attempt < 20; attempt++) {
            throttle.failed("aiko", "192.0.2.1");
        }
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(SignInThrottle.MAX_PAIR_WAIT);
        clock.advance(SignInThrottle.MAX_PAIR_WAIT);
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("per account, failures from anywhere make strange addresses wait longer, up to five minutes")
    void accountWaitGrows() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 4; attempt++) {
            throttle.failed("aiko", "203.0.113." + attempt);
        }
        assertThat(throttle.wait("aiko", "192.0.2.200")).isEqualTo(Duration.ZERO);
        throttle.failed("aiko", "203.0.113.4");
        assertThat(throttle.wait("aiko", "192.0.2.200")).isEqualTo(SignInThrottle.ACCOUNT_SLOWDOWN);
        throttle.failed("aiko", "203.0.113.5");
        assertThat(throttle.wait("aiko", "192.0.2.200")).isEqualTo(SignInThrottle.ACCOUNT_SLOWDOWN.multipliedBy(2));

        for (int attempt = 0; attempt < 500; attempt++) {
            throttle.failed("aiko", "203.0.113." + attempt % 250);
        }
        assertThat(throttle.wait("aiko", "192.0.2.200")).isEqualTo(SignInThrottle.MAX_ACCOUNT_WAIT);
        clock.advance(SignInThrottle.MAX_ACCOUNT_WAIT);
        assertThat(throttle.wait("aiko", "192.0.2.200")).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("a stranger failing for an account from many addresses never holds back its known address")
    void strangerCannotLockOutTheKnownAddress() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        throttle.succeeded("aiko", "198.51.100.7");
        for (int attempt = 0; attempt < 200; attempt++) {
            throttle.failed("aiko", "203.0.113." + attempt % 250);
        }

        assertThat(throttle.wait("aiko", "198.51.100.7")).isEqualTo(Duration.ZERO);
        clock.advance(SignInThrottle.KNOWN_ADDRESS_FOR);
        for (int attempt = 0; attempt < SignInThrottle.FREE_ACCOUNT_FAILURES; attempt++) {
            throttle.failed("aiko", "203.0.113.1");
        }
        assertThat(throttle.wait("aiko", "198.51.100.7")).as("known only for a while")
                .isEqualTo(SignInThrottle.ACCOUNT_SLOWDOWN);
    }

    @Test
    @DisplayName("an address waits after twenty failures, up to 15 minutes, for accounts that already failed from it")
    void addressWaits() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 19; attempt++) {
            throttle.failed("user" + attempt, "192.0.2.1");
        }
        assertThat(throttle.wait("user3", "192.0.2.1")).isEqualTo(Duration.ZERO);
        throttle.failed("user19", "192.0.2.1");
        assertThat(throttle.wait("user3", "192.0.2.1")).as("an account that failed from here")
                .isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.wait("user3", "192.0.2.2")).isEqualTo(Duration.ZERO);

        for (int attempt = 0; attempt < 20; attempt++) {
            throttle.failed("other" + attempt, "192.0.2.1");
        }
        assertThat(throttle.wait("user3", "192.0.2.1")).isEqualTo(SignInThrottle.MAX_ADDRESS_WAIT);
    }

    @Test
    @DisplayName("people behind one address do not keep each other out below the address budget")
    void sharedAddressBelowTheBudget() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < SignInThrottle.ADDRESS_BUDGET - 1; attempt++) {
            throttle.failed("person" + attempt, "192.0.2.1");
        }
        assertThat(throttle.wait("admin", "192.0.2.1")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait("person7", "192.0.2.1")).as("a second guess for the same account")
                .isEqualTo(SignInThrottle.MAX_ADDRESS_WAIT);
    }

    @Test
    @DisplayName("only a finished sign-in clears counts: the account's and its count from that address")
    void successClearsTheAccountOnly() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 20; attempt++) {
            throttle.failed("aiko", "192.0.2.1");
        }
        throttle.failed("leo", "192.0.2.1");
        throttle.succeeded("Aiko", "192.0.2.1");

        assertThat(throttle.wait("aiko", "192.0.2.7")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait("leo", "192.0.2.1")).as("the address keeps its count")
                .isEqualTo(Duration.ofSeconds(2));
    }

    @Test
    @DisplayName("sitting out the longest wait does not bring the free attempts back; a day without failures does")
    void forgets() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        throttle.succeeded("aiko", "192.0.2.1");
        for (int attempt = 0; attempt < 7; attempt++) {
            throttle.failed("aiko", "192.0.2.1");
        }
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ofSeconds(4));

        clock.advance(SignInThrottle.MAX_PAIR_WAIT.plusNanos(1_000));
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ZERO);
        throttle.failed("aiko", "192.0.2.1");
        assertThat(throttle.wait("aiko", "192.0.2.1")).as("the eighth failure waits")
                .isEqualTo(Duration.ofSeconds(8));

        clock.advance(SignInThrottle.FORGET_AFTER.plusNanos(1_000));
        throttle.failed("aiko", "192.0.2.1");
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("second-factor attempts are counted before the check, per account and method, until one finishes")
    void secondFactorAttempts() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < SignInThrottle.FREE_SECOND_FACTOR_FAILURES; attempt++) {
            assertThat(throttle.secondFactorAttempt("aiko", "totp")).isEqualTo(Duration.ZERO);
        }
        assertThat(throttle.secondFactorAttempt("aiko", "totp")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.secondFactorAttempt("leo", "totp")).as("another account").isEqualTo(Duration.ZERO);
        assertThat(throttle.secondFactorAttempt("aiko", "recovery-code")).as("another method")
                .isEqualTo(Duration.ZERO);
        assertThat(throttle.wait("aiko", "192.0.2.1")).as("the password").isEqualTo(Duration.ZERO);

        for (int round = 0; round < 40; round++) {
            clock.advance(SignInThrottle.MAX_SECOND_FACTOR_WAIT);
            throttle.secondFactorAttempt("aiko", "totp");
        }
        assertThat(throttle.secondFactorAttempt("aiko", "totp")).as("capped at an hour")
                .isEqualTo(SignInThrottle.MAX_SECOND_FACTOR_WAIT);
        throttle.succeeded("aiko", null);
        assertThat(throttle.secondFactorAttempt("aiko", "totp")).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("failed passkey sign-ins hold back passkeys from that address only, never a password")
    void passkeysCountOnTheirOwn() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < SignInThrottle.FREE_PASSKEY_FAILURES; attempt++) {
            assertThat(throttle.passkeyWait("192.0.2.1")).isEqualTo(Duration.ZERO);
            throttle.passkeyFailed("192.0.2.1");
        }
        assertThat(throttle.passkeyWait("192.0.2.1")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.passkeyWait("192.0.2.2")).isEqualTo(Duration.ZERO);
        throttle.failed("aiko", "192.0.2.1");
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait("leo", "192.0.2.1")).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("a refusal is reported once a minute, and requests of a kind are counted per address")
    void reportsAndRequests() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        assertThat(throttle.firstRefusal("password", "aiko", "192.0.2.1")).isTrue();
        assertThat(throttle.firstRefusal("password", "aiko", "192.0.2.1")).isFalse();
        assertThat(throttle.firstRefusal("password", "aiko", "192.0.2.2")).isTrue();
        clock.advance(SignInThrottle.REPORT_EVERY);
        assertThat(throttle.firstRefusal("password", "aiko", "192.0.2.1")).isTrue();

        for (int attempt = 0; attempt < SignInThrottle.FREE_REQUESTS; attempt++) {
            assertThat(throttle.request("forgot", "192.0.2.1")).isEqualTo(Duration.ZERO);
        }
        assertThat(throttle.request("forgot", "192.0.2.1")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.request("forgot", "192.0.2.2")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait("aiko", "192.0.2.1")).as("requests never hold back a sign-in")
                .isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("beyond ten thousand entries, counts below their free failures go first; waits stay")
    void boundsMemory() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        throttle.failed("single", null);
        for (int attempt = 0; attempt < 5; attempt++) {
            throttle.failed("first", null);
        }
        assertThat(throttle.wait("first", null)).isEqualTo(SignInThrottle.ACCOUNT_SLOWDOWN);

        for (int account = 0; account < SignInThrottle.MAX_ENTRIES; account++) {
            throttle.failed("account" + account, null);
        }
        clock.advance(Duration.ofHours(4));
        throttle.failed("first", null);
        assertThat(throttle.wait("first", null)).as("the count was kept")
                .isEqualTo(SignInThrottle.ACCOUNT_SLOWDOWN.multipliedBy(2));
        for (int attempt = 0; attempt < 4; attempt++) {
            throttle.failed("single", null);
        }
        assertThat(throttle.wait("single", null)).as("a count below the free failures was dropped")
                .isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("beyond the hard bound even counts in a wait go, the least recently touched first")
    void hardBound() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 5; attempt++) {
            throttle.failed("first", null);
        }
        for (int account = 0; account < SignInThrottle.MAX_KEPT_ENTRIES; account++) {
            for (int attempt = 0; attempt < 5; attempt++) {
                throttle.failed("account" + account, null);
            }
        }
        clock.advance(Duration.ofHours(23));
        throttle.failed("first", null);
        assertThat(throttle.wait("first", null)).isEqualTo(Duration.ZERO);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("one address trying one password against many accounts waits after the address budget")
    void sprayFromOneAddressWaits(final long seed) {
        final Random random = new Random(seed);
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        final String address = "198.51.100." + random.nextInt(250);
        final String neighbor = "neighbor" + random.nextInt(1_000);
        throttle.succeeded(neighbor, address);
        final int accounts = SignInThrottle.ADDRESS_BUDGET + random.nextInt(3 * SignInThrottle.ADDRESS_BUDGET);
        int refused = 0;
        for (int index = 0; index < accounts; index++) {
            final String account = "victim-" + seed + "-" + index + "-" + random.nextInt(1_000_000);
            if (!throttle.wait(account, address).isZero()) {
                refused++;
                continue;
            }
            throttle.failed(account, address);
            clock.advance(Duration.ofMillis(random.nextInt(50)));
        }
        assertThat(accounts - refused).as("failures let through at speed (seed %d)", seed)
                .isLessThanOrEqualTo(SignInThrottle.ADDRESS_BUDGET + 1);
        assertThat(throttle.wait("fresh-" + seed, address)).as("a fresh account from the address (seed %d)", seed)
                .isPositive();
        assertThat(throttle.wait("fresh-" + seed, "192.0.2.9")).as("another address (seed %d)", seed)
                .isEqualTo(Duration.ZERO);
        assertThat(throttle.wait(neighbor, address)).as("a person who signs in from there (seed %d)", seed)
                .isEqualTo(Duration.ZERO);
        clock.advance(SignInThrottle.ADDRESS_REFILL.multipliedBy(SignInThrottle.ADDRESS_BUDGET));
        assertThat(throttle.wait("fresh-" + seed, address)).as("the budget refills (seed %d)", seed)
                .isEqualTo(Duration.ZERO);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("ten thousand and one made-up accounts never clear a count that is in a wait")
    void junkNeverClearsAWait(final long seed) {
        final Random random = new Random(seed);
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        final String address = "203.0.113." + random.nextInt(250);
        final int failures = SignInThrottle.FREE_PAIR_FAILURES + 10 + random.nextInt(10);
        for (int attempt = 0; attempt < failures; attempt++) {
            throttle.failed("aiko", address);
        }
        assertThat(throttle.wait("aiko", address)).isEqualTo(SignInThrottle.MAX_PAIR_WAIT);

        for (int junk = 0; junk <= SignInThrottle.MAX_ENTRIES; junk++) {
            throttle.failed("junk-" + random.nextInt(Integer.MAX_VALUE), "192.0.2." + random.nextInt(250));
        }
        clock.advance(Duration.ofHours(2));
        throttle.failed("aiko", address);
        assertThat(throttle.wait("aiko", address)).as("the pair kept its count (seed %d)", seed)
                .isEqualTo(SignInThrottle.MAX_PAIR_WAIT);
    }

    @Test
    @DisplayName("past the global failure budget a new address waits, a known address does not")
    void globalBudget() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        throttle.succeeded("aiko", "198.51.100.7");
        for (int attempt = 0; attempt < SignInThrottle.GLOBAL_BUDGET; attempt++) {
            throttle.failed("guess" + attempt, "10.0." + attempt / 250 + "." + attempt % 250);
        }
        assertThat(throttle.wait("leo", "192.0.2.77")).isEqualTo(SignInThrottle.GLOBAL_REFILL);
        assertThat(throttle.wait("aiko", "198.51.100.7")).isEqualTo(Duration.ZERO);
        clock.advance(SignInThrottle.GLOBAL_REFILL);
        assertThat(throttle.wait("leo", "192.0.2.77")).isEqualTo(Duration.ZERO);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("rated work: no address ever gets more than its budget plus its refills, all together never more "
            + "than the overall budget plus its refills, and a returned wait is enough")
    void ratedWorkHoldsItsBudgets(final long seed) {
        final Random random = new Random(seed);
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        final Rate rate = new Rate("test", 2 + random.nextInt(6), Duration.ofSeconds(1 + random.nextInt(20)),
                10 + random.nextInt(20), Duration.ofMillis(100 + random.nextInt(900)));
        final List<String> addresses = List.of("192.0.2.1", "192.0.2.2", "2001:db8::1", "198.51.100.9");
        final Map<String, List<Instant>> granted = new HashMap<>();
        final List<Instant> all = new ArrayList<>();
        for (int step = 0; step < 600; step++) {
            if (random.nextInt(4) == 0) {
                clock.advance(Duration.ofMillis(random.nextInt(3_000)));
            }
            final String address = random.nextInt(10) == 0 ? null : addresses.get(random.nextInt(addresses.size()));
            final Duration wait = throttle.spend(rate, address);
            if (wait.isZero()) {
                granted.computeIfAbsent(String.valueOf(address), ignored -> new ArrayList<>()).add(clock.instant());
                all.add(clock.instant());
            } else {
                assertThat(wait).isLessThanOrEqualTo(rate.overallRefill().multipliedBy(rate.overall())
                        .plus(rate.addressRefill().multipliedBy(rate.perAddress())));
                if (random.nextInt(5) == 0) {
                    clock.advance(wait);
                    final Duration again = throttle.spend(rate, address);
                    assertThat(again).as("after the wait it was told").isEqualTo(Duration.ZERO);
                    granted.computeIfAbsent(String.valueOf(address), ignored -> new ArrayList<>())
                            .add(clock.instant());
                    all.add(clock.instant());
                }
            }
        }
        granted.forEach((address, times) -> {
            if (!address.equals("null")) {
                assertWithin(times, rate.perAddress(), rate.addressRefill());
            }
        });
        assertWithin(all, rate.overall(), rate.overallRefill());
        assertThat(all).as("the budgets let work through at all").hasSizeGreaterThan(rate.perAddress());
    }

    @Test
    @DisplayName("rated work: one address spending its budget holds back neither another address nor another kind")
    void ratedWorkKeepsAddressesApart() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        final Rate rate = new Rate("export", 3, Duration.ofSeconds(30), 100, Duration.ofMillis(10));
        for (int index = 0; index < 3; index++) {
            assertThat(throttle.spend(rate, "192.0.2.1")).isEqualTo(Duration.ZERO);
        }
        assertThat(throttle.spend(rate, "192.0.2.1")).isEqualTo(Duration.ofSeconds(30));
        assertThat(throttle.spend(rate, "192.0.2.2")).isEqualTo(Duration.ZERO);
        assertThat(throttle.spend(new Rate("other", 3, Duration.ofSeconds(30), 100, Duration.ofMillis(10)),
                "192.0.2.1")).isEqualTo(Duration.ZERO);
        clock.advance(Duration.ofSeconds(30));
        assertThat(throttle.spend(rate, "192.0.2.1")).isEqualTo(Duration.ZERO);
    }

    /**
     * Checks that every window of grants holds at most the budget plus the refills that fit into it.
     *
     * @param times  the times of the grants, in order
     * @param budget the requests at speed
     * @param refill how long one request takes to come back
     */
    private static void assertWithin(@NotNull final List<Instant> times, final int budget,
                                     @NotNull final Duration refill) {
        for (int first = 0; first < times.size(); first++) {
            for (int last = first; last < times.size(); last++) {
                final long refills = Duration.between(times.get(first), times.get(last)).toNanos()
                        / refill.toNanos();
                assertThat(last - first + 1L).as("grants %d..%d", first, last).isLessThanOrEqualTo(budget + refills);
            }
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
