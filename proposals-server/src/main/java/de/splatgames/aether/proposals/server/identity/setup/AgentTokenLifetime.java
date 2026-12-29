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

package de.splatgames.aether.proposals.server.identity.setup;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The instance setting that bounds how long an agent token may live.
 *
 * <p>The setting {@value #SETTING} holds a number of days between {@value #MIN_DAYS} and {@value #MAX_DAYS}, or
 * {@value #UNBOUNDED}; {@value #DEFAULT_MAX_DAYS} days when none is stored. Only an administrator changes it, through
 * the instance settings, and only {@value #UNBOUNDED} lets anybody create a token that never expires. A token created
 * without an expiry ends after {@value #DEFAULT_DAYS} days, or sooner if the maximum is shorter.
 *
 * <p>Thread safety: stateless; the value is read from the database on every call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AgentTokenLifetime {

    /**
     * The name of the setting.
     */
    @NotNull
    public static final String SETTING = "agent-token.max-lifetime-days";

    /**
     * The stored value that lifts the bound, so tokens may also never expire.
     */
    @NotNull
    public static final String UNBOUNDED = "never";

    /**
     * How many days a token created without an expiry lives, at most.
     */
    public static final int DEFAULT_DAYS = 90;

    /**
     * The longest lifetime, in days, while no administrator set another.
     */
    public static final int DEFAULT_MAX_DAYS = 365;

    /**
     * The shortest maximum an administrator may set, in days.
     */
    public static final int MIN_DAYS = 1;

    /**
     * The longest maximum an administrator may set, in days.
     */
    public static final int MAX_DAYS = 3650;

    /**
     * The instance settings.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Creates the component.
     *
     * @param settings the instance settings
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public AgentTokenLifetime(@NotNull final InstanceSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns the longest lifetime a token may have.
     *
     * @return the maximum in days, or empty if tokens may also never expire; {@value #DEFAULT_MAX_DAYS} if none or an
     *     unusable value is stored
     */
    @NotNull
    public Optional<Integer> maxDays() {
        final String stored = this.settings.get(SETTING).orElse("");
        if (UNBOUNDED.equals(stored)) {
            return Optional.empty();
        }
        try {
            final int days = Integer.parseInt(stored);
            return Optional.of(days >= MIN_DAYS && days <= MAX_DAYS ? days : DEFAULT_MAX_DAYS);
        } catch (final NumberFormatException unset) {
            return Optional.of(DEFAULT_MAX_DAYS);
        }
    }

    /**
     * Returns the longest lifetime a token may have, as a duration.
     *
     * @return the maximum, or empty if tokens may also never expire
     */
    @NotNull
    public Optional<Duration> max() {
        return this.maxDays().map(Duration::ofDays);
    }

    /**
     * Returns how long a token created without an expiry lives.
     *
     * @return {@value #DEFAULT_DAYS} days, or the maximum if it is shorter
     */
    @NotNull
    public Duration defaultLifetime() {
        final Duration standard = Duration.ofDays(DEFAULT_DAYS);
        return this.max().filter(max -> max.compareTo(standard) < 0).orElse(standard);
    }

    /**
     * Stores a new maximum. The caller checks that an administrator asks and writes the security log.
     *
     * @param days the maximum in days, or {@code null} to let tokens also never expire
     * @param by   the administrator
     * @return the value as stored
     * @throws IllegalArgumentException if {@code days} lies outside {@value #MIN_DAYS} to {@value #MAX_DAYS}
     * @throws NullPointerException if {@code by} is {@code null}
     */
    @NotNull
    public String set(@Nullable final Integer days, @NotNull final UUID by) {
        Objects.requireNonNull(by, "by");
        if (days != null && (days < MIN_DAYS || days > MAX_DAYS)) {
            throw new IllegalArgumentException("The longest token lifetime must lie between " + MIN_DAYS + " and "
                    + MAX_DAYS + " days");
        }
        final String value = days == null ? UNBOUNDED : Integer.toString(days);
        this.settings.set(SETTING, value, by);
        return value;
    }
}
