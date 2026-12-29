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

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * How often anybody may ask for one kind of work that costs the server something whether it is used or not, such as
 * an export built in memory or a session row written for a sign-in that may never finish.
 *
 * <p>Each address has a budget of {@code perAddress} requests at speed, then one per {@code addressRefill}; all
 * addresses together have {@code overall} at speed, then one per {@code overallRefill}. The overall budget bounds the
 * work also when the requests come from many addresses. An honest person rarely spends either: the budgets are sized
 * for floods, not for use.
 *
 * <p>Spent with {@link SignInThrottle#spend(Rate, String)}.
 *
 * @param kind          the name of the work, which keeps its budgets apart from every other kind's
 * @param perAddress    the requests one address may make at speed; at least 1
 * @param addressRefill how long one request of an address takes to come back; positive
 * @param overall       the requests all addresses together may make at speed; at least {@code perAddress}
 * @param overallRefill how long one request of all addresses takes to come back; positive
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Rate(@NotNull String kind,
                   int perAddress,
                   @NotNull Duration addressRefill,
                   int overall,
                   @NotNull Duration overallRefill) {

    /**
     * Checks the values.
     *
     * @param kind          the name of the work, which keeps its budgets apart from every other kind's
     * @param perAddress    the requests one address may make at speed; at least 1
     * @param addressRefill how long one request of an address takes to come back; positive
     * @param overall       the requests all addresses together may make at speed; at least {@code perAddress}
     * @param overallRefill how long one request of all addresses takes to come back; positive
     * @throws NullPointerException     if {@code kind}, {@code addressRefill} or {@code overallRefill} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is blank, a budget is below 1, {@code overall} is below
     *                                  {@code perAddress}, or a refill is not positive
     */
    public Rate {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(addressRefill, "addressRefill");
        Objects.requireNonNull(overallRefill, "overallRefill");
        if (kind.isBlank()) {
            throw new IllegalArgumentException("A rate needs a kind");
        }
        if (perAddress < 1 || overall < perAddress) {
            throw new IllegalArgumentException("A rate needs 1 <= perAddress <= overall, not " + perAddress + " and "
                    + overall);
        }
        if (addressRefill.isNegative() || addressRefill.isZero() || overallRefill.isNegative()
                || overallRefill.isZero()) {
            throw new IllegalArgumentException("A rate refills after a positive time");
        }
    }
}
