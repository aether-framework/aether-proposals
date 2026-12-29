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

package de.splatgames.aether.proposals.server.identity.account.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Checks the administrators' account list and changes: roles, disabling, versions and the last administrator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AccountAdminApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("disabling an account ends its sessions at once and refuses its sign-in; enabling lets it back in")
    void disable() {
        final ApiClient admin = ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port).signIn(member);
        final long version = admin.get("/api/v1/accounts/" + member).tree().get("version").longValue();

        final Answer disabled = admin.patch("/api/v1/accounts/" + member, Map.of("state", "DISABLED", "version",
                version));
        assertThat(disabled.status()).as(disabled.body()).isEqualTo(200);
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(401);
        assertThat(new ApiClient(this.port).signIn(member, ApiClient.PASSWORD).status()).isEqualTo(401);

        assertThat(admin.patch("/api/v1/accounts/" + member, Map.of("state", "ACTIVE", "version",
                disabled.tree().get("version").longValue())).status()).isEqualTo(200);
        assertThat(new ApiClient(this.port).signIn(member, ApiClient.PASSWORD).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a change based on an old version is refused and changes nothing")
    void staleVersion() {
        final ApiClient admin = ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final long version = admin.get("/api/v1/accounts/" + member).tree().get("version").longValue();
        assertThat(admin.patch("/api/v1/accounts/" + member, Map.of("role", "ADMINISTRATOR", "version", version))
                .status()).isEqualTo(200);

        final Answer stale = admin.patch("/api/v1/accounts/" + member, Map.of("state", "DISABLED", "version",
                version));

        assertThat(stale.status()).isEqualTo(409);
        final JsonNode stored = admin.get("/api/v1/accounts/" + member).tree();
        assertThat(stored.get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(stored.get("role").stringValue()).isEqualTo("ADMINISTRATOR");
        this.demote(admin, member);
    }

    @Test
    @DisplayName("a member made administrator may use the administration at once, without signing in again")
    void roleActsAtOnce() {
        final ApiClient admin = ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port).signIn(member);
        assertThat(browser.get("/api/v1/accounts").status()).isEqualTo(403);

        final long version = admin.get("/api/v1/accounts/" + member).tree().get("version").longValue();
        assertThat(admin.patch("/api/v1/accounts/" + member, Map.of("role", "ADMINISTRATOR", "version", version))
                .status()).isEqualTo(200);
        assertThat(browser.get("/api/v1/accounts").status()).isEqualTo(200);

        this.demote(admin, member);
        assertThat(browser.get("/api/v1/accounts").status()).isEqualTo(403);
    }

    @Test
    @DisplayName("two administrators demoting each other at the same time leave one administrator, never none")
    void lastAdministratorStays() throws Exception {
        ApiClient.administrator(this.port);
        final String first = TestAccounts.make(this.accounts, InstanceRole.ADMINISTRATOR);
        final String second = TestAccounts.make(this.accounts, InstanceRole.ADMINISTRATOR);
        // Only the two may be active administrators for this test: the others step back for its duration.
        final List<String> others = this.jdbc.sql("SELECT username FROM account WHERE instance_role = "
                + "'ADMINISTRATOR' AND state = 'ACTIVE' AND username NOT IN (?, ?)").param(first).param(second)
                .query(String.class).list();
        this.jdbc.sql("UPDATE account SET instance_role = 'MEMBER' WHERE username IN (:names)")
                .param("names", others).update();
        try {
            final ApiClient one = new ApiClient(this.port).signIn(first);
            final ApiClient two = new ApiClient(this.port).signIn(second);
            final long firstVersion = one.get("/api/v1/accounts/" + first).tree().get("version").longValue();
            final long secondVersion = one.get("/api/v1/accounts/" + second).tree().get("version").longValue();
            final List<Callable<Integer>> demotions = List.of(
                    () -> one.patch("/api/v1/accounts/" + second, Map.of("role", "MEMBER", "version",
                            secondVersion)).status(),
                    () -> two.patch("/api/v1/accounts/" + first, Map.of("role", "MEMBER", "version",
                            firstVersion)).status());
            final List<Integer> statuses = new ArrayList<>();
            try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
                for (final Future<Integer> status : pool.invokeAll(demotions)) {
                    statuses.add(status.get());
                }
            }

            // The loser is refused under the lock: as no administrator any more (403), or as the last one (409).
            assertThat(statuses).hasSize(2).containsOnlyOnce(200);
            assertThat(statuses).filteredOn(status -> status != 200).allMatch(status -> status == 403
                    || status == 409);
            assertThat(this.activeAdministrators()).isEqualTo(1);

            final String left = this.jdbc.sql("SELECT username FROM account WHERE instance_role = 'ADMINISTRATOR' "
                    + "AND state = 'ACTIVE'").query(String.class).single();
            final ApiClient last = left.equals(first) ? one : two;
            final long version = last.get("/api/v1/accounts/" + left).tree().get("version").longValue();
            final Answer self = last.patch("/api/v1/accounts/" + left, Map.of("state", "DISABLED", "version",
                    version));
            assertThat(self.status()).isEqualTo(409);
            assertThat(self.problem()).isEqualTo("last-administrator");
            assertThat(this.activeAdministrators()).isEqualTo(1);
        } finally {
            this.jdbc.sql("UPDATE account SET instance_role = 'ADMINISTRATOR' WHERE username IN (:names)")
                    .param("names", others).update();
        }
    }

    @Test
    @DisplayName("the account list pages through every account in username order")
    void pages() {
        final ApiClient admin = ApiClient.administrator(this.port);
        for (int index = 0; index < 3; index++) {
            TestAccounts.member(this.accounts);
        }
        final List<String> seen = new ArrayList<>();
        String next = "/api/v1/accounts?limit=2";
        for (int page = 0; page < 1_000; page++) {
            final JsonNode answer = admin.get(next).tree();
            answer.get("items").forEach(account -> seen.add(account.get("username").stringValue()));
            if (answer.get("nextCursor").isNull()) {
                assertThat(answer.get("next").isNull()).isTrue();
                break;
            }
            next = answer.get("next").stringValue();
            assertThat(next).isEqualTo("/api/v1/accounts?limit=2&cursor="
                    + URLEncoder.encode(answer.get("nextCursor").stringValue(), StandardCharsets.UTF_8));
        }

        assertThat(seen).isSorted().doesNotHaveDuplicates();
        assertThat(seen).hasSize(this.jdbc.sql("SELECT count(*) FROM account").query(Integer.class).single());
        assertThat(admin.get("/api/v1/accounts?limit=0").status()).isEqualTo(422);
    }

    @Test
    @DisplayName("the account search finds a part of the name or address without regard to case, wildcards literal")
    void search() {
        final ApiClient admin = ApiClient.administrator(this.port);
        final String name = TestAccounts.member(this.accounts);
        TestAccounts.member(this.accounts);
        final String part = name.substring(3, 11).toUpperCase(Locale.ROOT);

        final JsonNode found = admin.get("/api/v1/accounts?q=" + part).tree();

        assertThat(found.get("items")).hasSize(1);
        assertThat(found.get("items").get(0).get("username").stringValue()).isEqualTo(name);
        assertThat(admin.get("/api/v1/accounts?q=%25").tree().get("items")).as("a literal percent sign").isEmpty();
        final JsonNode paged = admin.get("/api/v1/accounts?limit=1&q=example.org").tree();
        assertThat(paged.get("items")).hasSize(1);
        assertThat(paged.get("nextCursor").isNull()).as("more than one address matches").isFalse();
        assertThat(admin.get("/api/v1/accounts?q=+").tree().get("items").size()).as("a blank search lists all")
                .isEqualTo(Math.min(50, this.jdbc.sql("SELECT count(*) FROM account").query(Integer.class).single()));
    }

    @Test
    @DisplayName("an administrator without any way to sign in does not count as the one left")
    void administratorWithoutSignInDoesNotCount() {
        ApiClient.administrator(this.port);
        final String first = TestAccounts.make(this.accounts, InstanceRole.ADMINISTRATOR);
        final String locked = TestAccounts.make(this.accounts, InstanceRole.ADMINISTRATOR);
        this.jdbc.sql("UPDATE account SET password_hash = NULL WHERE username = ?").param(locked).update();
        final List<String> others = this.jdbc.sql("SELECT username FROM account WHERE instance_role = "
                + "'ADMINISTRATOR' AND state = 'ACTIVE' AND username NOT IN (?, ?)").param(first).param(locked)
                .query(String.class).list();
        this.jdbc.sql("UPDATE account SET instance_role = 'MEMBER' WHERE username IN (:names)")
                .param("names", others).update();
        try {
            final ApiClient one = new ApiClient(this.port).signIn(first);
            final long version = one.get("/api/v1/accounts/" + first).tree().get("version").longValue();

            final Answer refused = one.patch("/api/v1/accounts/" + first, Map.of("role", "MEMBER", "version",
                    version));

            assertThat(refused.status()).isEqualTo(409);
            assertThat(refused.problem()).isEqualTo("last-administrator");
        } finally {
            this.jdbc.sql("UPDATE account SET instance_role = 'ADMINISTRATOR' WHERE username IN (:names)")
                    .param("names", others).update();
            this.jdbc.sql("UPDATE account SET instance_role = 'MEMBER' WHERE username IN (?, ?)").param(first)
                    .param(locked).update();
        }
    }

    /**
     * Makes an administrator a member again.
     *
     * @param admin    a signed-in administrator
     * @param username the account
     */
    private void demote(@NotNull final ApiClient admin,
                        @NotNull final String username) {
        final long version = admin.get("/api/v1/accounts/" + username).tree().get("version").longValue();
        assertThat(admin.patch("/api/v1/accounts/" + username, Map.of("role", "MEMBER", "version", version))
                .status()).isEqualTo(200);
    }

    /**
     * Counts the active administrators.
     *
     * @return the number
     */
    private int activeAdministrators() {
        return this.jdbc.sql("SELECT count(*) FROM account WHERE instance_role = 'ADMINISTRATOR' AND state = "
                + "'ACTIVE'").query(Integer.class).single();
    }
}
