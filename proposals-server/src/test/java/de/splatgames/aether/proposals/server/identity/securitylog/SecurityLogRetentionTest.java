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

package de.splatgames.aether.proposals.server.identity.securitylog;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks the pruning of the security log: what goes, what stays, the bounds of the retention, and that pruning is
 * logged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SecurityLogRetentionTest {

    @LocalServerPort
    private int port;

    @Autowired
    private SecurityLogRetention retention;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void tearDown() {
        this.jdbc.sql("DELETE FROM instance_setting WHERE name = ?").param(SecurityLogRetention.SETTING).update();
        this.clock.reset();
    }

    @Test
    @DisplayName("entries older than the retention are pruned, younger ones stay, and the pruning is logged")
    void prunes() {
        final String old = this.entry(Duration.ofDays(SecurityLogRetention.DEFAULT_DAYS + 1));
        final String young = this.entry(Duration.ofDays(SecurityLogRetention.DEFAULT_DAYS - 1));

        assertThat(this.retention.prune()).isPositive();

        assertThat(this.exists(old)).isFalse();
        assertThat(this.exists(young)).isTrue();
        assertThat(this.jdbc.sql("SELECT kind FROM security_event ORDER BY id DESC LIMIT 1").query(String.class)
                .single()).isEqualTo(SecurityEventKind.SECURITY_LOG_PRUNED.name());
    }

    @Test
    @DisplayName("nothing to prune leaves the log as it is, without an entry about it")
    void nothingToPrune() {
        this.retention.prune();
        final long newest = this.newest();

        assertThat(this.retention.prune()).isZero();

        assertThat(this.newest()).isEqualTo(newest);
    }

    @Test
    @DisplayName("an administrator sets the retention within its bounds, and a shorter one prunes more")
    void bounds() {
        final ApiClient administrator = ApiClient.administrator(this.port);
        for (final int days : new int[] {SecurityLogRetention.MIN_DAYS - 1, SecurityLogRetention.MAX_DAYS + 1}) {
            final Answer refused = administrator.patch("/api/v1/instance-settings",
                    Map.of("securityLogRetentionDays", days));
            assertThat(refused.status()).as("%s days", days).isEqualTo(422);
        }
        assertThat(this.retention.days()).isEqualTo(SecurityLogRetention.DEFAULT_DAYS);
        final String month = this.entry(Duration.ofDays(SecurityLogRetention.MIN_DAYS + 1));

        final Answer changed = administrator.patch("/api/v1/instance-settings",
                Map.of("securityLogRetentionDays", SecurityLogRetention.MIN_DAYS));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.tree().get("securityLogRetentionDays").intValue()).isEqualTo(SecurityLogRetention.MIN_DAYS);
        this.retention.prune();

        assertThat(this.exists(month)).isFalse();
    }

    /**
     * Writes an entry of some age, marked so the test finds it again.
     *
     * @param age how long ago it happened
     * @return the marker in its details
     */
    @NotNull
    private String entry(@NotNull final Duration age) {
        final String marker = TestAccounts.freshName();
        this.jdbc.sql("INSERT INTO security_event (occurred_at, kind, details) VALUES (?, ?, ?)")
                .param(Timestamp.from(this.clock.instant().minus(age)))
                .param(SecurityEventKind.SIGN_IN_SUCCEEDED.name())
                .param("{\"marker\":\"" + marker + "\"}").update();
        return marker;
    }

    /**
     * Checks whether a marked entry is still there.
     *
     * @param marker the marker
     * @return whether it is there
     */
    private boolean exists(@NotNull final String marker) {
        return this.jdbc.sql("SELECT count(*) FROM security_event WHERE details LIKE ?").param("%" + marker + "%")
                .query(Integer.class).single() > 0;
    }

    /**
     * Returns the id of the newest entry.
     *
     * @return the id, or 0 for an empty log
     */
    private long newest() {
        return this.jdbc.sql("SELECT coalesce(max(id), 0) FROM security_event").query(Long.class).single();
    }
}
