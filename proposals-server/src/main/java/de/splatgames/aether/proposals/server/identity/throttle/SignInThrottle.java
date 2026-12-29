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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Slows down guessing, built so that a stranger can never lock a real person out.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li><strong>Per account and address</strong> (passwords): the first {@value #FREE_PAIR_FAILURES} failures are
 *       free; then the wait starts at one second and doubles up to {@link #MAX_PAIR_WAIT}. This is the hard limit for
 *       one machine guessing one account, and it never holds back the same account from elsewhere.</li>
 *   <li><strong>Per account</strong> (passwords, any address): after {@value #FREE_ACCOUNT_FAILURES} failures, an
 *       attempt waits {@link #ACCOUNT_SLOWDOWN} after the account's last failure, doubling with each further failure
 *       up to {@link #MAX_ACCOUNT_WAIT}: guessing one account from many machines gets slower and slower. An address
 *       the account finished a sign-in from within {@link #KNOWN_ADDRESS_FOR} is not held back by this at all, so the
 *       person keeps signing in from their usual place while strangers fail for their account elsewhere.</li>
 *   <li><strong>Per address</strong> (passwords, accounts that already failed from it): the first
 *       {@value #FREE_ADDRESS_FAILURES} failures are free; then the wait doubles up to {@link #MAX_ADDRESS_WAIT}. It
 *       holds back only an attempt for an account that already failed from this address.</li>
 *   <li><strong>Address budget</strong> (passwords, any account): an address may fail {@value #ADDRESS_BUDGET} times
 *       at speed; after that, one failure per {@link #ADDRESS_REFILL} is let through, so one machine cannot try a
 *       password against every account. People behind one proxy share it, but an honest crowd rarely fails a hundred
 *       times an hour, and an account at an address it finished a sign-in from is never held back by it.</li>
 *   <li><strong>Global budget</strong> (passwords, all addresses): the server lets {@value #GLOBAL_BUDGET} failures
 *       through at speed, then one per {@link #GLOBAL_REFILL}. Every attempt costs a password hash, so this bounds
 *       the work strangers can make the server do; an account at an address it finished a sign-in from is never held
 *       back by it.</li>
 *   <li><strong>Passkeys</strong> (per address): the first {@value #FREE_PASSKEY_FAILURES} failed passkey sign-ins
 *       are free; then the wait doubles up to {@link #MAX_ADDRESS_WAIT}. It holds back only passkey sign-ins from
 *       that address, never a password, and passkey failures never count for an account.</li>
 *   <li><strong>Second factors</strong> (per account and method, across addresses and pending sign-ins): the first
 *       {@value #FREE_SECOND_FACTOR_FAILURES} codes are free; then the wait doubles up to
 *       {@link #MAX_SECOND_FACTOR_WAIT}. Each attempt is counted before its code is checked
 *       ({@link #secondFactorAttempt(String, String)}), so parallel guesses cannot slip past the count. A wait for
 *       the authenticator app never holds back a recovery code or a passkey, nor the account's password; only who
 *       knows the password reaches this step at all.</li>
 *   <li><strong>Requests</strong> per kind and address ({@link #request(String, String)}): the first
 *       {@value #FREE_REQUESTS} are free, then the wait doubles; for requests that cost the server or others something
 *       whether they succeed or not, such as registrations that send mail, or that guess a secret, such as a setup
 *       token.</li>
 *   <li><strong>Rated work</strong> ({@link #spend(Rate, String)}): a budget per kind and address and one per kind
 *       over all addresses, refilled at a steady rate, for work that costs the server memory or rows whether it is
 *       used or not, such as exports for anybody and passkey sign-in starts.</li>
 *   <li>A count is forgotten {@link #FORGET_AFTER} after its last failure. Only a finished sign-in
 *       ({@link #succeeded(String, String)}) clears counts: the account's, its second factors' and its count from that
 *       address, never the address's own. A right password alone clears nothing.</li>
 *   <li>An attempt during a wait is refused without checking the password and does not count.</li>
 * </ul>
 *
 * <h2>Addresses</h2>
 * The address is the one the connection comes from. Behind a reverse proxy that is the proxy's, unless the proxy is
 * named in {@code proposals.trusted-proxies}; then it is the client's address the proxy forwards. Without trusted
 * proxies, everybody behind the proxy shares one address: the per-address rules hold them back together (and the
 * per-account rules still never lock anybody out).
 *
 * <p>Counts live in memory: a restart forgets them, and each server process counts its own. Beyond
 * {@value #MAX_ENTRIES} entries of a kind, the least recently touched count that is still below its free failures is
 * dropped; a count that has reached them (and so is in a wait, or starts one with its next failure) is kept, so a
 * flood of made-up names cannot wash out a wait. Only beyond {@value #MAX_KEPT_ENTRIES} entries are the least recently
 * touched dropped whatever they hold, so the throttle itself cannot exhaust memory; filling that many takes hours of
 * failures through the global budget.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use; every method is synchronized.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SignInThrottle {

    /**
     * The password failures per account that are free.
     */
    public static final int FREE_ACCOUNT_FAILURES = 5;

    /**
     * The password failures per account and address that are free.
     */
    public static final int FREE_PAIR_FAILURES = 5;

    /**
     * The password failures per address that are free.
     */
    public static final int FREE_ADDRESS_FAILURES = 20;

    /**
     * The failed passkey sign-ins per address that are free.
     */
    public static final int FREE_PASSKEY_FAILURES = 20;

    /**
     * The second-factor attempts per account and method that are free.
     */
    public static final int FREE_SECOND_FACTOR_FAILURES = 10;

    /**
     * How many unknown, revoked or expired agent tokens an address may present before it has to wait.
     */
    public static final int FREE_AGENT_TOKEN_FAILURES = 20;

    /**
     * The requests per kind and address that are free.
     */
    public static final int FREE_REQUESTS = 10;

    /**
     * The password failures one address may have at speed, whatever accounts they name.
     */
    public static final int ADDRESS_BUDGET = 100;

    /**
     * How long it takes until one more failure of an address that spent its budget is let through.
     */
    @NotNull
    public static final Duration ADDRESS_REFILL = Duration.ofSeconds(36);

    /**
     * The password failures the whole server lets through at speed.
     */
    public static final int GLOBAL_BUDGET = 600;

    /**
     * How long it takes until one more failure is let through once the global budget is spent.
     */
    @NotNull
    public static final Duration GLOBAL_REFILL = Duration.ofMillis(200);

    /**
     * How long after an account's last failure an attempt from an address it never signed in from waits; it does not
     * grow.
     */
    @NotNull
    public static final Duration ACCOUNT_SLOWDOWN = Duration.ofSeconds(2);

    /**
     * The longest wait per account, for addresses it did not sign in from recently.
     */
    @NotNull
    public static final Duration MAX_ACCOUNT_WAIT = Duration.ofMinutes(5);

    /**
     * How long an address counts as one the account signs in from, after its last finished sign-in there.
     */
    @NotNull
    public static final Duration KNOWN_ADDRESS_FOR = Duration.ofDays(30);

    /**
     * The longest wait per account and address.
     */
    @NotNull
    public static final Duration MAX_PAIR_WAIT = Duration.ofMinutes(15);

    /**
     * The longest wait per address, for passkeys, and per kind of request and address.
     */
    @NotNull
    public static final Duration MAX_ADDRESS_WAIT = Duration.ofMinutes(15);

    /**
     * The longest wait for second-factor attempts.
     */
    @NotNull
    public static final Duration MAX_SECOND_FACTOR_WAIT = Duration.ofHours(1);

    /**
     * How long after its last failure a count is forgotten.
     */
    @NotNull
    public static final Duration FORGET_AFTER = Duration.ofHours(24);

    /**
     * The entries of each kind beyond which counts below their free failures are dropped.
     */
    public static final int MAX_ENTRIES = 10_000;

    /**
     * The entries of each kind beyond which the least recently touched are dropped whatever they hold.
     */
    public static final int MAX_KEPT_ENTRIES = 50_000;

    /**
     * How many of the least recently touched entries are looked at for one to drop.
     */
    private static final int EVICTION_SCAN = 64;

    /**
     * How often a refusal of one kind, account and address is reported to the security log at most.
     */
    @NotNull
    public static final Duration REPORT_EVERY = Duration.ofMinutes(1);

    /**
     * The clock waits are measured with.
     */
    @NotNull
    private final Clock clock;

    /**
     * Password failures per account, least recently touched first.
     */
    @NotNull
    private final Map<String, Failures> accounts = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Password failures per account and address.
     */
    @NotNull
    private final Map<String, Failures> pairs = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Password failures per address.
     */
    @NotNull
    private final Map<String, Failures> addresses = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Failed passkey sign-ins per address.
     */
    @NotNull
    private final Map<String, Failures> passkeys = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Failed agent token presentations per address.
     */
    @NotNull
    private final Map<String, Failures> agentTokens = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Second-factor attempts per account and method.
     */
    @NotNull
    private final Map<String, Failures> secondFactors = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The last report of a refusal per kind, account and address.
     */
    @NotNull
    private final Map<String, Failures> reported = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Requests per kind and address.
     */
    @NotNull
    private final Map<String, Failures> requests = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The password failure budgets per address.
     */
    @NotNull
    private final Map<String, Budget> sprays = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The password failure budget of the whole server.
     */
    @NotNull
    private final Budget global = new Budget();

    /**
     * The budgets of rated work per kind and address ({@link #spend(Rate, String)}), least recently touched first.
     */
    @NotNull
    private final Map<String, Budget> rated = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The budgets of rated work per kind, over all addresses.
     */
    @NotNull
    private final Map<String, Budget> ratedOverall = new HashMap<>();

    /**
     * The last finished sign-in per account and address.
     */
    @NotNull
    private final Map<String, Instant> known = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Creates the throttle.
     *
     * @param clock the clock waits are measured with
     * @throws NullPointerException if {@code clock} is {@code null}
     */
    public SignInThrottle(@NotNull final Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Forgets every count and wait, as a restart of the server does. Tests that send many requests from one address
     * start from it.
     */
    public synchronized void clear() {
        this.accounts.clear();
        this.pairs.clear();
        this.addresses.clear();
        this.passkeys.clear();
        this.agentTokens.clear();
        this.secondFactors.clear();
        this.reported.clear();
        this.requests.clear();
        this.sprays.clear();
        this.global.next = null;
        this.rated.clear();
        this.ratedOverall.clear();
        this.known.clear();
    }

    /**
     * Counts a request of a kind from an address, unless it has to wait.
     *
     * @param kind    the kind of request, such as {@code registration}
     * @param address the client's address, or {@code null} if unknown
     * @return how long the request has to wait; zero if it may go ahead, and then it was counted
     */
    @NotNull
    public synchronized Duration request(@NotNull final String kind, @Nullable final String address) {
        final Instant now = this.clock.instant();
        final String name = kind + "\u0000" + Objects.requireNonNullElse(address, "");
        final Duration wait = remaining(this.requests, name, FREE_REQUESTS, MAX_ADDRESS_WAIT, now);
        if (wait.isZero()) {
            count(this.requests, name, FREE_REQUESTS, now);
        }
        return wait;
    }

    /**
     * Spends one request of rated work from an address, unless it has to wait for the address's or the overall
     * budget of its kind.
     *
     * <p>Beyond {@value #MAX_ENTRIES} addresses of all kinds, the least recently touched address that does not wait
     * is forgotten, never the one just touched; an address in a wait is kept up to {@value #MAX_KEPT_ENTRIES}.
     *
     * @param rate    how often the work may be asked for
     * @param address the client's address, or {@code null} if unknown; then only the overall budget applies
     * @return how long the request has to wait; zero if it may go ahead, and then it was spent
     * @throws NullPointerException if {@code rate} is {@code null}
     */
    @NotNull
    public synchronized Duration spend(@NotNull final Rate rate, @Nullable final String address) {
        Objects.requireNonNull(rate, "rate");
        final Instant now = this.clock.instant();
        final Budget overall = this.ratedOverall.computeIfAbsent(rate.kind(), ignored -> new Budget());
        final String name = address == null ? null : rate.kind() + "\u0000" + address;
        final Budget own = name == null ? null : this.rated.get(name);
        Duration wait = overall.wait(rate.overall(), rate.overallRefill(), now);
        if (own != null) {
            wait = longer(wait, own.wait(rate.perAddress(), rate.addressRefill(), now));
        }
        if (!wait.isZero()) {
            return wait;
        }
        overall.spend(rate.overallRefill(), now);
        if (name != null) {
            final Budget spent = own == null ? new Budget() : own;
            spent.spend(rate.addressRefill(), now);
            this.rated.put(name, spent);
            if (this.rated.size() > MAX_ENTRIES) {
                evict(this.rated, name, budget -> budget.waiting(rate.perAddress(), rate.addressRefill(), now));
            }
        }
        return Duration.ZERO;
    }

    /**
     * Tells whether a refusal is the first of its kind, account and address within {@link #REPORT_EVERY}, so the
     * security log gets one entry per minute instead of one per attempt.
     *
     * @param kind    the kind of attempt
     * @param account the account named, or {@code null}
     * @param address the client's address, or {@code null}
     * @return {@code true} if the refusal should be logged
     */
    public synchronized boolean firstRefusal(@NotNull final String kind,
                                             @Nullable final String account,
                                             @Nullable final String address) {
        final Instant now = this.clock.instant();
        final String name = kind + "\u0000" + Objects.requireNonNullElse(key(account), "") + "\u0000"
                + Objects.requireNonNullElse(address, "");
        final Failures last = this.reported.get(name);
        if (last != null && last.last.plus(REPORT_EVERY).isAfter(now)) {
            return false;
        }
        this.reported.remove(name);
        count(this.reported, name, Integer.MAX_VALUE, now);
        return true;
    }

    /**
     * Returns how long a password attempt for an account has to wait.
     *
     * @param account the account named (username or address as typed)
     * @param address the client's address, or {@code null}
     * @return the longest wait of the counts that apply; zero if the attempt may go ahead
     */
    @NotNull
    public synchronized Duration wait(@NotNull final String account, @Nullable final String address) {
        final Instant now = this.clock.instant();
        final String name = key(account);
        final String pair = pair(name, address);
        Duration longest = remaining(this.pairs, pair, FREE_PAIR_FAILURES, MAX_PAIR_WAIT, now);
        if (!this.knownAddress(pair, now)) {
            longest = longer(longest, slowdown(this.accounts.get(name), now));
            if (address != null) {
                final Budget spray = this.sprays.get(address);
                if (spray != null) {
                    longest = longer(longest, spray.wait(ADDRESS_BUDGET, ADDRESS_REFILL, now));
                }
            }
            longest = longer(longest, this.global.wait(GLOBAL_BUDGET, GLOBAL_REFILL, now));
        }
        if (live(this.pairs, pair, now)) {
            longest = longer(longest, remaining(this.addresses, address, FREE_ADDRESS_FAILURES, MAX_ADDRESS_WAIT,
                    now));
        }
        return longest;
    }

    /**
     * Counts a failed password attempt.
     *
     * @param account the account named
     * @param address the client's address, or {@code null}
     */
    public synchronized void failed(@NotNull final String account, @Nullable final String address) {
        final Instant now = this.clock.instant();
        final String name = key(account);
        count(this.accounts, name, FREE_ACCOUNT_FAILURES, now);
        count(this.pairs, pair(name, address), FREE_PAIR_FAILURES, now);
        count(this.addresses, address, FREE_ADDRESS_FAILURES, now);
        if (address != null) {
            final Budget spray = this.sprays.computeIfAbsent(address, ignored -> new Budget());
            spray.spend(ADDRESS_REFILL, now);
            if (this.sprays.size() > MAX_ENTRIES) {
                evict(this.sprays, address, budget -> budget.waiting(ADDRESS_BUDGET, ADDRESS_REFILL, now));
            }
        }
        this.global.spend(GLOBAL_REFILL, now);
    }

    /**
     * Returns how long a passkey sign-in from an address has to wait.
     *
     * @param address the client's address, or {@code null}
     * @return the wait; zero if the attempt may go ahead
     */
    @NotNull
    public synchronized Duration passkeyWait(@Nullable final String address) {
        return remaining(this.passkeys, address, FREE_PASSKEY_FAILURES, MAX_ADDRESS_WAIT, this.clock.instant());
    }

    /**
     * Counts a failed passkey sign-in.
     *
     * @param address the client's address, or {@code null}
     */
    public synchronized void passkeyFailed(@Nullable final String address) {
        count(this.passkeys, address, FREE_PASSKEY_FAILURES, this.clock.instant());
    }

    /**
     * Returns how long a request with an agent token from an address has to wait.
     *
     * @param address the client's address, or {@code null}
     * @return the wait; zero if the request may go ahead
     */
    @NotNull
    public synchronized Duration agentTokenWait(@Nullable final String address) {
        return remaining(this.agentTokens, address, FREE_AGENT_TOKEN_FAILURES, MAX_ADDRESS_WAIT,
                this.clock.instant());
    }

    /**
     * Counts an agent token that was presented but is unknown, revoked or expired.
     *
     * @param address the client's address, or {@code null}
     */
    public synchronized void agentTokenFailed(@Nullable final String address) {
        count(this.agentTokens, address, FREE_AGENT_TOKEN_FAILURES, this.clock.instant());
    }

    /**
     * Counts a second-factor attempt before its code is checked, unless it has to wait.
     *
     * @param account the account
     * @param method  the second factor, such as {@code totp} or {@code recovery-code}; each counts on its own
     * @return how long the attempt has to wait; zero if it may go ahead, and then it was counted
     */
    @NotNull
    public synchronized Duration secondFactorAttempt(@NotNull final String account, @NotNull final String method) {
        final Instant now = this.clock.instant();
        final String name = key(account) + "\u0000" + Objects.requireNonNull(method, "method");
        final Duration wait = remaining(this.secondFactors, name, FREE_SECOND_FACTOR_FAILURES,
                MAX_SECOND_FACTOR_WAIT, now);
        if (wait.isZero()) {
            count(this.secondFactors, name, FREE_SECOND_FACTOR_FAILURES, now);
        }
        return wait;
    }

    /**
     * Clears the counts of a finished sign-in, the account's, its second factors' and its count from this address, and
     * remembers the address as one the account signs in from.
     *
     * @param account the account
     * @param address the client's address, or {@code null}
     */
    public synchronized void succeeded(@NotNull final String account, @Nullable final String address) {
        final String name = key(account);
        this.accounts.remove(name);
        this.secondFactors.keySet().removeIf(entry -> entry.startsWith(name + "\u0000"));
        final String pair = pair(name, address);
        if (pair != null) {
            this.pairs.remove(pair);
            this.known.put(pair, this.clock.instant());
            if (this.known.size() > MAX_ENTRIES) {
                final Iterator<Instant> oldest = this.known.values().iterator();
                oldest.next();
                oldest.remove();
            }
        }
    }

    /**
     * Writes a wait in words for a refusal.
     *
     * @param wait the wait
     * @return for example {@code 1 second}, {@code 40 seconds} or {@code 15 minutes}
     */
    @NotNull
    public static String words(@NotNull final Duration wait) {
        final long seconds = Math.max(1, wait.plusMillis(999).toSeconds());
        if (seconds < 120) {
            return seconds == 1 ? "1 second" : seconds + " seconds";
        }
        return (seconds + 59) / 60 + " minutes";
    }

    /**
     * Returns the key of an account.
     *
     * @param account the account as typed, or {@code null}
     * @return the stripped text in lower case, or {@code null}
     */
    @Nullable
    private static String key(@Nullable final String account) {
        return account == null ? null : account.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the key of an account and an address.
     *
     * @param account the account's key, or {@code null}
     * @param address the address, or {@code null}
     * @return the key, or {@code null} if either is unknown
     */
    @Nullable
    private static String pair(@Nullable final String account, @Nullable final String address) {
        return account == null || address == null ? null : address + "\u0000" + account;
    }

    /**
     * Returns the longer of two waits.
     *
     * @param one   a wait
     * @param other another wait
     * @return the longer one
     */
    @NotNull
    private static Duration longer(@NotNull final Duration one, @NotNull final Duration other) {
        return one.compareTo(other) >= 0 ? one : other;
    }

    /**
     * Tells whether a key has a count that is not forgotten.
     *
     * @param counts the counts
     * @param key    the key, or {@code null}
     * @param now    the time
     * @return {@code true} if there is a live count
     */
    private static boolean live(@NotNull final Map<String, Failures> counts,
                                 @Nullable final String key,
                                 @NotNull final Instant now) {
        if (key == null) {
            return false;
        }
        final Failures failures = counts.get(key);
        return failures != null && !failures.forgotten(now);
    }

    /**
     * Tells whether the account finished a sign-in from the address recently.
     *
     * @param pair the key of the account and address, or {@code null}
     * @param now  the time
     * @return {@code true} if it did within {@link #KNOWN_ADDRESS_FOR}
     */
    private boolean knownAddress(@Nullable final String pair, @NotNull final Instant now) {
        if (pair == null) {
            return false;
        }
        final Instant last = this.known.get(pair);
        return last != null && last.plus(KNOWN_ADDRESS_FOR).isAfter(now);
    }

    /**
     * Returns how much of an account's slowdown is left.
     *
     * @param failures the account's failures, or {@code null}
     * @param now      the time
     * @return the remaining wait; zero for none
     */
    @NotNull
    private static Duration slowdown(@Nullable final Failures failures, @NotNull final Instant now) {
        if (failures == null || failures.forgotten(now) || failures.count < FREE_ACCOUNT_FAILURES) {
            return Duration.ZERO;
        }
        final int doublings = Math.min(failures.count - FREE_ACCOUNT_FAILURES, 20);
        final Duration wait = ACCOUNT_SLOWDOWN.multipliedBy(1L << doublings);
        final Duration capped = wait.compareTo(MAX_ACCOUNT_WAIT) > 0 ? MAX_ACCOUNT_WAIT : wait;
        final Duration left = Duration.between(now, failures.last.plus(capped));
        return left.isNegative() ? Duration.ZERO : left;
    }

    /**
     * Returns how much of a key's wait is left.
     *
     * @param counts  the counts
     * @param key     the key, or {@code null}
     * @param free    the failures that are free
     * @param longest the longest wait
     * @param now     the time
     * @return the remaining wait; zero for none
     */
    @NotNull
    private static Duration remaining(@NotNull final Map<String, Failures> counts,
                                      @Nullable final String key,
                                      final int free,
                                      @NotNull final Duration longest,
                                      @NotNull final Instant now) {
        if (key == null) {
            return Duration.ZERO;
        }
        final Failures failures = counts.get(key);
        if (failures == null || failures.forgotten(now) || failures.count < free) {
            return Duration.ZERO;
        }
        final int doublings = Math.min(failures.count - free, 30);
        final Duration wait = Duration.ofSeconds(1L << doublings);
        final Duration capped = wait.compareTo(longest) > 0 ? longest : wait;
        final Duration left = Duration.between(now, failures.last.plus(capped));
        return left.isNegative() ? Duration.ZERO : left;
    }

    /**
     * Counts one failure of a key, dropping counts beyond {@link #MAX_ENTRIES} as {@link #evict} does.
     *
     * @param counts the counts
     * @param key    the key, or {@code null} to count nothing
     * @param free   the failures of this kind that are free; a count that reached them is kept
     * @param now    the time
     */
    private static void count(@NotNull final Map<String, Failures> counts,
                              @Nullable final String key,
                              final int free,
                              @NotNull final Instant now) {
        if (key == null) {
            return;
        }
        final Failures known = counts.get(key);
        final Failures failures = known == null || known.forgotten(now) ? new Failures() : known;
        failures.count++;
        failures.last = now;
        counts.put(key, failures);
        if (counts.size() > MAX_ENTRIES) {
            evict(counts, key, entry -> !entry.forgotten(now) && entry.count >= free);
        }
    }

    /**
     * Drops one entry of a map above {@link #MAX_ENTRIES}: the least recently touched among the oldest
     * {@value #EVICTION_SCAN} that is not kept, never the key just touched; above {@link #MAX_KEPT_ENTRIES} the least
     * recently touched other than that key, whatever it holds.
     *
     * @param <V>     the kind of entry
     * @param entries the entries, least recently touched first
     * @param touched the key just counted, which stays
     * @param kept    tells whether an entry must be kept while the map is below {@link #MAX_KEPT_ENTRIES}
     */
    private static <V> void evict(@NotNull final Map<String, V> entries,
                                  @NotNull final String touched,
                                  @NotNull final Predicate<V> kept) {
        final Iterator<Map.Entry<String, V>> oldest = entries.entrySet().iterator();
        final boolean full = entries.size() > MAX_KEPT_ENTRIES;
        for (int looked = 0; oldest.hasNext() && (full || looked < EVICTION_SCAN); looked++) {
            final Map.Entry<String, V> entry = oldest.next();
            if (!entry.getKey().equals(touched) && (full || !kept.test(entry.getValue()))) {
                oldest.remove();
                return;
            }
        }
    }

    /**
     * A budget of failures that refills at a steady rate: each failure moves {@link #next} one refill further into
     * the future, and an attempt waits while the debt exceeds the budget.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Budget {

        /**
         * When the budget is full again, or {@code null} if it never was spent.
         */
        @Nullable
        private Instant next;

        /**
         * Creates a full budget.
         */
        private Budget() {
            // Spent by the throttle.
        }

        /**
         * Spends one failure.
         *
         * @param refill how long one failure takes to come back
         * @param now    the time
         */
        private void spend(@NotNull final Duration refill, @NotNull final Instant now) {
            final Instant from = this.next == null || this.next.isBefore(now) ? now : this.next;
            this.next = from.plus(refill);
        }

        /**
         * Returns how long an attempt has to wait.
         *
         * @param budget the failures let through at speed
         * @param refill how long one failure takes to come back
         * @param now    the time
         * @return the wait; zero if one more failure fits
         */
        @NotNull
        private Duration wait(final int budget, @NotNull final Duration refill, @NotNull final Instant now) {
            if (this.next == null) {
                return Duration.ZERO;
            }
            final Duration left = Duration.between(now, this.next).minus(refill.multipliedBy(budget - 1L));
            return left.isNegative() ? Duration.ZERO : left;
        }

        /**
         * Tells whether an attempt has to wait now.
         *
         * @param budget the failures let through at speed
         * @param refill how long one failure takes to come back
         * @param now    the time
         * @return {@code true} if it has
         */
        private boolean waiting(final int budget, @NotNull final Duration refill, @NotNull final Instant now) {
            return !this.wait(budget, refill, now).isZero();
        }
    }

    /**
     * The failures of one key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Failures {

        /**
         * The number of failures since the count started.
         */
        private int count;

        /**
         * When the last failure was counted.
         */
        @NotNull
        private Instant last = Instant.EPOCH;

        /**
         * Creates an empty count.
         */
        private Failures() {
            // Counted by the throttle.
        }

        /**
         * Tells whether the count is forgotten.
         *
         * @param now the time
         * @return {@code true} if the last failure is longer ago than {@link #FORGET_AFTER}
         */
        private boolean forgotten(@NotNull final Instant now) {
            return this.last.plus(FORGET_AFTER).isBefore(now);
        }
    }
}
