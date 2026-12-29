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

package de.splatgames.aether.proposals.server.platform.database;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The time of the database, for whatever several servers on one database must agree on, such as leases and due
 * times: two servers whose own clocks differ still see the same {@code now()}.
 *
 * <p>{@link #clock()} is the server's own clock moved by the offset to the database's {@code clock_timestamp()}. The
 * offset is measured at the first use and again whenever it is older than {@link #REFRESH}, half the round trip of the
 * query taken off; while the database is away the last offset stays in use.
 *
 * <h2>Thread safety</h2>
 * Safe from any thread; the offset is replaced as a whole.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class DatabaseTime {

    /**
     * How long a measured offset is used before it is measured again.
     */
    @NotNull
    public static final Duration REFRESH = Duration.ofMinutes(1);

    /**
     * Notes a failed measurement.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(DatabaseTime.class);

    /**
     * Asks the database for its time.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The server's own clock.
     */
    @NotNull
    private final Clock local;

    /**
     * The clock that tells the database's time.
     */
    @NotNull
    private final Clock clock = new Shifted();

    /**
     * The last measurement, {@code null} before the first.
     */
    @Nullable
    private volatile Offset offset;

    /**
     * Creates the time source on the server's own clock in UTC; Spring instantiates it while scanning components.
     *
     * @param jdbc asks the database for its time
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    @Autowired
    public DatabaseTime(@NotNull final JdbcClient jdbc) {
        this(jdbc, Clock.systemUTC());
    }

    /**
     * Creates the time source on a given local clock.
     *
     * @param jdbc  asks the database for its time
     * @param local the local clock the offset is added to
     * @throws NullPointerException if an argument is {@code null}
     */
    public DatabaseTime(@NotNull final JdbcClient jdbc, @NotNull final Clock local) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.local = Objects.requireNonNull(local, "local");
    }

    /**
     * Returns the clock that tells the database's time.
     *
     * @return the clock, in UTC
     */
    @NotNull
    public Clock clock() {
        return this.clock;
    }

    /**
     * Returns the current offset, measuring it when it is missing or old.
     *
     * @return the database's time minus the local time
     */
    @NotNull
    private Duration offset() {
        final Offset last = this.offset;
        final Instant now = this.local.instant();
        if (last != null && now.isBefore(last.measuredAt().plus(REFRESH))) {
            return last.value();
        }
        try {
            final Instant before = this.local.instant();
            final Instant database = this.jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single()
                    .toInstant();
            final Instant after = this.local.instant();
            final Instant middle = before.plus(Duration.between(before, after).dividedBy(2));
            final Offset measured = new Offset(Duration.between(middle, database), after);
            this.offset = measured;
            return measured.value();
        } catch (final DataAccessException exception) {
            if (last == null) {
                throw exception;
            }
            LOGGER.debug("The database's time could not be read; the last offset stays in use: {}.",
                    exception.toString());
            return last.value();
        }
    }

    /**
     * A measured offset.
     *
     * @param value      the database's time minus the local time
     * @param measuredAt the local time of the measurement
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Offset(@NotNull Duration value, @NotNull Instant measuredAt) {
    }

    /**
     * The local clock moved by the offset.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Shifted extends Clock {

        /**
         * Creates the clock; it reads the offset of its outer instance.
         */
        Shifted() {
        }

        /**
         * Tells the zone.
         *
         * @return UTC
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        /**
         * Refuses other zones; the time of the database has none.
         *
         * @param zone the zone
         * @return this clock for UTC
         * @throws UnsupportedOperationException for any other zone
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId zone) {
            if (ZoneOffset.UTC.equals(zone)) {
                return this;
            }
            throw new UnsupportedOperationException("the time of the database is told in UTC");
        }

        /**
         * Tells the database's time.
         *
         * @return the local time plus the offset
         */
        @NotNull
        @Override
        public Instant instant() {
            return DatabaseTime.this.local.instant().plus(DatabaseTime.this.offset());
        }
    }
}
