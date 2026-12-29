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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Checks that the time of the database is told whatever the server's own clock says.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DatabaseTimeTest {

    /**
     * The database of the shared server.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The time source of the shared server.
     */
    @Autowired
    private DatabaseTime serverTime;

    @Test
    @DisplayName("a server whose own clock is an hour off still tells the database's time")
    void skewedServerClock() {
        final Clock skewed = Clock.offset(Clock.systemUTC(), Duration.ofHours(-1));
        final Clock time = new DatabaseTime(this.jdbc, skewed).clock();

        final Instant told = time.instant();
        final Instant database = this.jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single()
                .toInstant();

        assertThat(Duration.between(told, database).abs()).isLessThan(Duration.ofSeconds(2));
        assertThat(time.getZone()).isEqualTo(ZoneOffset.UTC);
        assertThat(time.withZone(ZoneOffset.UTC)).isSameAs(time);
        assertThat(Duration.between(this.serverTime.clock().instant(), database).abs())
                .isLessThan(Duration.ofSeconds(2));
    }

    @Test
    @DisplayName("without a database to ask at the first use there is no time to tell")
    void noDatabase() {
        final Clock time = new DatabaseTime(JdbcClient.create(new DriverManagerDataSource("jdbc:none:"))).clock();

        assertThatThrownBy(time::instant).isInstanceOf(DataAccessException.class);
    }
}
