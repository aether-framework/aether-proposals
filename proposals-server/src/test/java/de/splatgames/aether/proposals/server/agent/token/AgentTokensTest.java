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

package de.splatgames.aether.proposals.server.agent.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.setup.AgentTokenLifetime;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Tests the agent tokens: what is stored, how names and expiry are checked, and what the security log records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AgentTokensTest {

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates the accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * Reads the accounts back.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The service under test.
     */
    @Autowired
    private AgentTokens tokens;

    /**
     * The clock the server reads.
     */
    @Autowired
    private MutableClock clock;

    /**
     * Reads the database directly.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Runs the instance setup first, as it is refused once any account exists.
     */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
    }

    /**
     * Puts the clock back.
     */
    @AfterEach
    void tearDown() {
        this.clock.reset();
        this.database.sql("DELETE FROM instance_setting WHERE name = ?").param(AgentTokenLifetime.SETTING).update();
    }

    /**
     * Creates a fresh member.
     *
     * @return the account
     */
    @NotNull
    private Account member() {
        return this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow();
    }

    /**
     * Counts the security log entries of a kind about a token.
     *
     * @param kind  the kind
     * @param token the token
     * @return the number of entries
     */
    private long events(@NotNull final String kind, @NotNull final CreatedAgentToken token) {
        return this.database.sql("SELECT count(*) FROM security_event WHERE kind = ? AND details LIKE ?").param(kind)
                .param("%" + token.token().id() + "%").query(Long.class).single();
    }

    @Test
    @DisplayName("a token is shown once with its prefix, stored only as a hash, and found again by its secret")
    void storesOnlyTheHash() {
        final Account owner = this.member();
        final CreatedAgentToken created = this.tokens.create(owner, "  Claude Desktop  ", AgentTokenScope.WRITE,
                null);
        assertThat(created.secret()).startsWith(AgentTokens.PREFIX).hasSizeGreaterThan(30);
        assertThat(created.token().name()).isEqualTo("Claude Desktop");
        assertThat(created.token().hint()).isEqualTo(created.secret().substring(created.secret().length() - 4));
        assertThat(created.toString()).doesNotContain(created.secret());
        final String row = this.database.sql("SELECT concat_ws('|', name, scope, token_hash, hint) FROM agent_token "
                + "WHERE id = ?").param(created.token().id()).query(String.class).single();
        assertThat(row).doesNotContain(created.secret()).doesNotContain(created.secret().substring(4))
                .matches("Claude Desktop\\|WRITE\\|[0-9a-f]{64}\\|.{4}");
        final AgentCredential found = this.tokens.authenticate(created.secret()).orElseThrow();
        assertThat(found.account().id()).isEqualTo(owner.id());
        assertThat(found.token().id()).isEqualTo(created.token().id());
        assertThat(this.tokens.list(owner).getFirst().lastUsedAt()).isNotNull();
        assertThat(this.tokens.authenticate(created.secret().substring(4))).isEmpty();
        assertThat(this.tokens.authenticate(null)).isEmpty();
    }

    @Test
    @DisplayName("names must be present, short, free of invisible characters and unique among a person's unrevoked "
            + "tokens; expiry must lie ahead")
    void checksNamesAndExpiry() {
        final Account owner = this.member();
        assertThatThrownBy(() -> this.tokens.create(owner, " ", AgentTokenScope.READ, null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(
                        HttpStatus.UNPROCESSABLE_CONTENT));
        assertThatThrownBy(() -> this.tokens.create(owner, "x".repeat(AgentTokens.MAX_NAME + 1),
                AgentTokenScope.READ, null)).isInstanceOf(ApiException.class);
        for (final String hidden : new String[] {"Bot\u202Eevil", "Bo\u200Bt", "\u2066Bot", "Bot\uFEFF1"}) {
            assertThatThrownBy(() -> this.tokens.create(owner, hidden, AgentTokenScope.READ, null))
                    .as(hidden).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status())
                            .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        }
        assertThatThrownBy(() -> this.tokens.create(owner, "Soon", AgentTokenScope.READ, this.clock.instant()))
                .isInstanceOf(ApiException.class);
        final CreatedAgentToken first = this.tokens.create(owner, "Bot", AgentTokenScope.READ, null);
        assertThatThrownBy(() -> this.tokens.create(owner, "bot", AgentTokenScope.WRITE, null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.type())
                        .isEqualTo(ProblemType.AGENT_TOKEN_NAME_TAKEN));
        assertThat(this.tokens.create(this.member(), "Bot", AgentTokenScope.READ, null)).isNotNull();
        this.tokens.revoke(owner, first.token().id());
        assertThat(this.tokens.create(owner, "Bot", AgentTokenScope.READ, null).token().name()).isEqualTo("Bot");
    }

    @Test
    @DisplayName("two creations of the same name at once leave exactly one token")
    void concurrentCreationsKeepNamesUnique() throws Exception {
        final Account owner = this.member();
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            final List<Future<Boolean>> results = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                final Callable<Boolean> create = () -> {
                    start.await();
                    try {
                        this.tokens.create(owner, "Racer", AgentTokenScope.READ, null);
                        return true;
                    } catch (final ApiException refused) {
                        return false;
                    }
                };
                results.add(pool.submit(create));
            }
            start.countDown();
            int created = 0;
            for (final Future<Boolean> result : results) {
                created += result.get() ? 1 : 0;
            }
            assertThat(created).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(this.tokens.list(owner)).hasSize(1);
    }

    @Test
    @DisplayName("revoking ends a token at once, twice is harmless, and creation and revocation are logged once")
    void revokesAndLogs() {
        final Account owner = this.member();
        final CreatedAgentToken created = this.tokens.create(owner, "Logged", AgentTokenScope.READ,
                this.clock.instant().plus(Duration.ofDays(1)));
        assertThat(this.events("AGENT_TOKEN_CREATED", created)).isEqualTo(1);
        assertThatThrownBy(() -> this.tokens.revoke(this.member(), created.token().id()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status())
                        .isEqualTo(HttpStatus.NOT_FOUND));
        final AgentToken revoked = this.tokens.revoke(owner, created.token().id());
        assertThat(revoked.revokedAt()).isNotNull();
        assertThat(this.tokens.authenticate(created.secret())).isEmpty();
        assertThat(this.tokens.revoke(owner, created.token().id()).revokedAt()).isEqualTo(revoked.revokedAt());
        assertThat(this.events("AGENT_TOKEN_REVOKED", created)).isEqualTo(1);
        final String logged = this.database.sql("SELECT string_agg(details, ' ') FROM security_event WHERE details "
                + "LIKE ?").param("%" + created.token().id() + "%").query(String.class).single();
        assertThat(logged).doesNotContain(created.secret());
    }

    @Test
    @DisplayName("an expired token is refused from the moment it expires and still listed as not live")
    void expires() {
        final Account owner = this.member();
        final CreatedAgentToken created = this.tokens.create(owner, "Short", AgentTokenScope.READ,
                this.clock.instant().plus(Duration.ofMinutes(5)));
        assertThat(this.tokens.authenticate(created.secret())).isPresent();
        this.clock.advance(Duration.ofMinutes(5));
        assertThat(this.tokens.authenticate(created.secret())).isEmpty();
        assertThat(this.tokens.list(owner).getFirst().live(this.clock.instant())).isFalse();
    }

    @Test
    @DisplayName("a token without an expiry ends after 90 days, the instance caps every lifetime, and a token that "
            + "never ends exists only once an administrator allows it")
    void boundsLifetime() {
        final Account owner = this.member();
        final Instant now = this.clock.instant();
        assertThat(this.tokens.create(owner, "Default", AgentTokenScope.READ, null).token().expiresAt())
                .isBetween(now.plus(Duration.ofDays(AgentTokenLifetime.DEFAULT_DAYS)).truncatedTo(ChronoUnit.MICROS),
                        this.clock.instant().plus(Duration.ofDays(AgentTokenLifetime.DEFAULT_DAYS)));
        assertThatThrownBy(() -> this.tokens.create(owner, "Forever", AgentTokenScope.READ, null, true))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status())
                        .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        assertThatThrownBy(() -> this.tokens.create(owner, "Long", AgentTokenScope.READ,
                now.plus(Duration.ofDays(AgentTokenLifetime.DEFAULT_MAX_DAYS + 1)))).isInstanceOf(ApiException.class);
        assertThat(this.tokens.create(owner, "Year", AgentTokenScope.READ,
                now.plus(Duration.ofDays(AgentTokenLifetime.DEFAULT_MAX_DAYS))).token().expiresAt()).isNotNull();
        assertThatThrownBy(() -> this.tokens.create(owner, "Both", AgentTokenScope.READ,
                now.plus(Duration.ofDays(1)), true)).isInstanceOf(ApiException.class);

        final ApiClient admin = ApiClient.administrator(this.port);
        final ApiClient.Answer shorter = admin.patch("/api/v1/instance-settings",
                Map.of("agentTokenMaxLifetimeDays", 30));
        assertThat(shorter.status()).as(shorter.body()).isEqualTo(200);
        assertThat(shorter.tree().path("agentTokenMaxLifetimeDays").asInt()).isEqualTo(30);
        assertThat(this.tokens.create(owner, "Capped", AgentTokenScope.READ, null).token().expiresAt())
                .isBetween(now.plus(Duration.ofDays(30)).truncatedTo(ChronoUnit.MICROS),
                        this.clock.instant().plus(Duration.ofDays(30)));
        assertThat(admin.patch("/api/v1/instance-settings", Map.of("agentTokenMaxLifetimeDays", 0)).status())
                .isEqualTo(422);
        assertThat(admin.patch("/api/v1/instance-settings", Map.of("agentTokenMaxLifetimeDays", 30,
                "agentTokenLifetimeUnbounded", true)).status()).isEqualTo(422);

        final ApiClient.Answer unbounded = admin.patch("/api/v1/instance-settings",
                Map.of("agentTokenLifetimeUnbounded", true));
        assertThat(unbounded.status()).as(unbounded.body()).isEqualTo(200);
        assertThat(unbounded.tree().path("agentTokenMaxLifetimeDays").isNull()).isTrue();
        assertThat(this.tokens.create(owner, "Forever", AgentTokenScope.READ, null, true).token().expiresAt())
                .isNull();
        assertThat(this.tokens.create(owner, "Still default", AgentTokenScope.READ, null).token().expiresAt())
                .isBetween(now.plus(Duration.ofDays(AgentTokenLifetime.DEFAULT_DAYS)).truncatedTo(ChronoUnit.MICROS),
                        this.clock.instant().plus(Duration.ofDays(AgentTokenLifetime.DEFAULT_DAYS)));

        final ApiClient member = new ApiClient(this.port).signIn(owner.username());
        assertThat(member.patch("/api/v1/instance-settings", Map.of("agentTokenMaxLifetimeDays", 30)).status())
                .isEqualTo(403);
    }
}
