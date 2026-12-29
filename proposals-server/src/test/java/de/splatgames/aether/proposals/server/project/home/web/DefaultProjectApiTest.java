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

package de.splatgames.aether.proposals.server.project.home.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.setup.DemoShowcase;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Checks the default project: who sees it, who may choose it, and that a project gone or out of reach leaves the start
 * page with the list instead of an error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DefaultProjectApiTest {

    private static final String CHOICE = "/api/v1/instance-settings/default-project";

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private JdbcClient jdbc;

    private ApiClient admin;

    @BeforeEach
    void signIn() {
        this.admin = ApiClient.administrator(this.port);
        this.jdbc.sql("DELETE FROM default_project").update();
    }

    @AfterEach
    void clear() {
        this.jdbc.sql("DELETE FROM default_project").update();
    }

    @Test
    @DisplayName("without a choice the start page names no project, for visitors and administrators alike")
    void noChoice() {
        assertThat(this.defaultFor(new ApiClient(this.port))).isNull();
        assertThat(this.defaultFor(this.admin)).isNull();
        final JsonNode choice = this.admin.get(CHOICE).tree();
        assertThat(choice.get("project").isNull()).isTrue();
    }

    @Test
    @DisplayName("a public default project opens for everybody, and choosing another replaces it")
    void publicProject() {
        final String first = this.project("public");
        final String second = this.project("public");

        final Answer chosen = this.admin.put(CHOICE, Map.of("project", first));

        assertThat(chosen.status()).as(chosen.body()).isEqualTo(200);
        assertThat(chosen.tree().get("project").get("key").stringValue()).isEqualTo(first);
        assertThat(chosen.tree().get("project").get("name").stringValue()).isEqualTo("Start");
        assertThat(chosen.tree().get("suggestion").isNull()).isTrue();
        assertThat(this.defaultFor(new ApiClient(this.port))).isEqualTo(first);
        assertThat(this.defaultFor(new ApiClient(this.port).signIn(TestAccounts.member(this.accounts))))
                .isEqualTo(first);

        assertThat(this.admin.put(CHOICE, Map.of("project", second)).status()).isEqualTo(200);
        assertThat(this.defaultFor(new ApiClient(this.port))).isEqualTo(second);
        assertThat(this.admin.get(CHOICE).tree().get("project").get("key").stringValue()).isEqualTo(second);
    }

    @Test
    @DisplayName("a private default project opens only for who may read it; everybody else gets the list")
    void privateProject() throws IOException {
        final String key = this.project("private");

        assertThat(this.admin.put(CHOICE, Map.of("project", key)).status()).isEqualTo(200);

        assertThat(this.defaultFor(this.admin)).as("the owner").isEqualTo(key);
        assertThat(this.defaultFor(new ApiClient(this.port))).as("signed out").isNull();
        assertThat(this.defaultFor(new ApiClient(this.port).signIn(TestAccounts.member(this.accounts))))
                .as("another member").isNull();
        final ApiClient.Reply stranger = new ApiClient(this.port).send("GET", "/api/v1/instance", UUID.randomUUID(),
                null);
        assertThat(stranger.status()).isEqualTo(200);
        assertThat(stranger.body().get("defaultProject").isNull()).isTrue();
    }

    @Test
    @DisplayName("only an administrator chooses or clears, and a refused change leaves the choice as it was")
    void onlyAdministrators() {
        final String key = this.project("public");
        assertThat(this.admin.put(CHOICE, Map.of("project", key)).status()).isEqualTo(200);
        final String other = this.project("public");
        final ApiClient member = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));

        assertThat(member.put(CHOICE, Map.of("project", other)).status()).isEqualTo(403);
        assertThat(member.delete(CHOICE).status()).isEqualTo(403);
        assertThat(member.get(CHOICE).status()).isEqualTo(403);
        assertThat(new ApiClient(this.port).put(CHOICE, Map.of("project", other)).status()).isEqualTo(401);
        assertThat(new ApiClient(this.port).delete(CHOICE).status()).isEqualTo(401);

        assertThat(this.defaultFor(new ApiClient(this.port))).isEqualTo(key);
    }

    @Test
    @DisplayName("an unknown project or a missing key is refused and changes nothing")
    void unknownProject() {
        final String key = this.project("public");
        assertThat(this.admin.put(CHOICE, Map.of("project", key)).status()).isEqualTo(200);

        final Answer unknown = this.admin.put(CHOICE, Map.of("project", "no-such-project-here"));
        final Answer missing = this.admin.put(CHOICE, Map.of());

        assertThat(unknown.status()).isEqualTo(404);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(this.defaultFor(new ApiClient(this.port))).isEqualTo(key);
    }

    @Test
    @DisplayName("an administrator who may not read a private project cannot make it the default")
    void unreadableForTheAdministrator() throws IOException {
        final String key = ProposalRig.uniqueKey("dfl");
        final ApiClient.Reply created = new ApiClient(this.port).send("POST", "/api/v1/projects", UUID.randomUUID(),
                this.body(key, "private"));
        assertThat(created.status()).as(created.body().toString()).isEqualTo(201);

        assertThat(this.admin.put(CHOICE, Map.of("project", key)).status()).isEqualTo(404);
        assertThat(this.admin.get(CHOICE).tree().get("project").isNull()).isTrue();
    }

    @Test
    @DisplayName("clearing brings the list back and is harmless when nothing is chosen")
    void clearing() {
        final String key = this.project("public");
        assertThat(this.admin.put(CHOICE, Map.of("project", key)).status()).isEqualTo(200);

        final Answer cleared = this.admin.delete(CHOICE);

        assertThat(cleared.status()).as(cleared.body()).isEqualTo(200);
        assertThat(cleared.tree().get("project").isNull()).isTrue();
        assertThat(this.defaultFor(new ApiClient(this.port))).isNull();
        assertThat(this.admin.delete(CHOICE).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("the choice goes with its project: the database drops it when the project is ever deleted")
    void deletedProject() {
        // Projects are never deleted today (their template history forbids it); the choice must still not outlive
        // one, so the start page can never point at a project that is gone.
        final String rule = this.jdbc.sql("SELECT r.delete_rule FROM information_schema.referential_constraints r "
                        + "JOIN information_schema.table_constraints c ON c.constraint_name = r.constraint_name "
                        + "WHERE c.table_name = 'default_project' AND c.constraint_type = 'FOREIGN KEY' "
                        + "AND r.unique_constraint_name IN (SELECT constraint_name FROM information_schema"
                        + ".table_constraints WHERE table_name = 'project')")
                .query(String.class).single();

        assertThat(rule).isEqualTo("CASCADE");
    }

    @Test
    @DisplayName("the instance's name is set, shown on the start page, cleared, and refused when too long")
    void name() {
        final String path = "/api/v1/instance-settings";
        final String limit = "N".repeat(79) + "\uD83D\uDE00";
        try {
            assertThat(this.admin.patch(path, Map.of("name", "  XINI Proposals  ")).status()).isEqualTo(200);
            assertThat(new ApiClient(this.port).get("/api/v1/instance").tree().get("name").stringValue())
                    .isEqualTo("XINI Proposals");
            assertThat(this.admin.get(path).tree().get("name").stringValue()).isEqualTo("XINI Proposals");

            assertThat(this.admin.patch(path, Map.of("name", limit)).status()).as("at the limit").isEqualTo(200);
            assertThat(this.admin.patch(path, Map.of("name", limit + "x")).status()).as("one over").isEqualTo(422);
            assertThat(this.admin.patch(path, Map.of("name", "two\nlines")).status()).isEqualTo(422);
            assertThat(this.admin.get(path).tree().get("name").stringValue()).isEqualTo(limit);

            assertThat(this.admin.patch(path, Map.of("name", " ")).status()).isEqualTo(200);
            assertThat(new ApiClient(this.port).get("/api/v1/instance").tree().get("name").isNull()).isTrue();
        } finally {
            this.admin.patch(path, Map.of("name", ""));
        }
    }

    @Test
    @DisplayName("the demo is hidden on a fresh instance; only an administrator offers it, and hides it again")
    void demo() {
        final String path = "/api/v1/instance-settings";
        try {
            assertThat(new ApiClient(this.port).get("/api/v1/instance").tree().get("showDemo").booleanValue())
                    .as("fresh instance").isFalse();
            assertThat(this.admin.get(path).tree().get("showDemo").booleanValue()).isFalse();

            final ApiClient member = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
            assertThat(member.patch(path, Map.of("showDemo", true)).status()).isEqualTo(403);
            assertThat(new ApiClient(this.port).get("/api/v1/instance").tree().get("showDemo").booleanValue())
                    .as("a refused change offers nothing").isFalse();

            assertThat(this.admin.patch(path, Map.of("showDemo", true)).status()).isEqualTo(200);
            assertThat(new ApiClient(this.port).get("/api/v1/instance").tree().get("showDemo").booleanValue()).isTrue();
            assertThat(this.admin.patch(path, Map.of("name", "")).status()).as("absent keeps it").isEqualTo(200);
            assertThat(this.admin.get(path).tree().get("showDemo").booleanValue()).isTrue();

            assertThat(this.admin.patch(path, Map.of("showDemo", false)).status()).isEqualTo(200);
            assertThat(new ApiClient(this.port).get("/api/v1/instance").tree().get("showDemo").booleanValue())
                    .isFalse();
        } finally {
            this.jdbc.sql("DELETE FROM instance_setting WHERE name = ?").param(DemoShowcase.SETTING).update();
        }
    }

    /**
     * Creates a project owned by the administrator.
     *
     * @param visibility public or private
     * @return its key
     */
    @NotNull
    private String project(@NotNull final String visibility) {
        final String key = ProposalRig.uniqueKey("dfl");
        final Answer created = this.admin.post("/api/v1/projects", this.body(key, visibility));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return key;
    }

    @NotNull
    private Map<String, Object> body(@NotNull final String key, @NotNull final String visibility) {
        return Map.of("key", key, "name", "Start", "visibility", visibility, "numberPrefix", "S", "numberWidth", 2,
                "preset", "simple");
    }

    @Nullable
    private String defaultFor(@NotNull final ApiClient client) {
        final Answer answer = client.get("/api/v1/instance");
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        final JsonNode project = answer.tree().get("defaultProject");
        return project.isNull() ? null : project.stringValue();
    }
}
