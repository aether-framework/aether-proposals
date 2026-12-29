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
package de.splatgames.aether.proposals.server.project.settings;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Tests a project's settings, archive, deletion and members through the API: what the owner changes, what others are
 * refused, and that nothing written in the project is lost by any of it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProjectSettingsTest {

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * Reads accounts.
     */
    @Autowired
    private AccountRows rows;

    /**
     * Reads the database directly.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Talks to the server.
     */
    private ApiClient api;

    /**
     * The owner of the project.
     */
    private UUID owner;

    /**
     * Someone the project does not name at first.
     */
    private String strangerName;

    /**
     * The identifier of {@link #strangerName}.
     */
    private UUID stranger;

    /**
     * The project key.
     */
    private String key;

    /**
     * Creates a private project with one proposal.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void project() throws IOException {
        ApiClient.administrator(this.port);
        this.api = new ApiClient(this.port);
        this.owner = this.account(TestAccounts.member(this.accounts));
        this.strangerName = TestAccounts.member(this.accounts);
        this.stranger = this.account(this.strangerName);
        this.key = ProposalRig.uniqueKey("set");
        this.expect(201, "POST", "/api/v1/projects", this.owner, Map.of("key", this.key, "name", "Settings",
                "visibility", "private", "numberPrefix", "SP", "numberWidth", 3, "preset", "simple"));
        this.expect(201, "POST", path("/proposals"), this.owner, Map.of("title", "First"));
    }

    @Test
    @DisplayName("a project created without deciders makes its creator the first decider; named deciders stay as given")
    void creatorDecides() throws IOException {
        final Reply created = this.send("GET", path(""), this.owner, null);
        assertThat(created.status()).as(created.body().toString()).isEqualTo(200);
        assertThat(created.body().path("deciders").toString()).isEqualTo("[\"" + this.owner + "\"]");
        final String other = ProposalRig.uniqueKey("set");
        this.expect(201, "POST", "/api/v1/projects", this.owner, Map.of("key", other, "name", "Other",
                "visibility", "private", "numberPrefix", "OP", "numberWidth", 3, "preset", "simple",
                "deciders", List.of(this.stranger)));
        final Reply named = this.send("GET", "/api/v1/projects/" + other, this.owner, null);
        assertThat(named.body().path("deciders").toString()).isEqualTo("[\"" + this.stranger + "\"]");
        final String empty = ProposalRig.uniqueKey("set");
        this.expect(201, "POST", "/api/v1/projects", this.owner, Map.of("key", empty, "name", "Empty",
                "visibility", "public", "numberPrefix", "EP", "numberWidth", 3, "preset", "simple",
                "deciders", List.of()));
        final Reply none = this.send("GET", "/api/v1/projects/" + empty, this.owner, null);
        assertThat(none.body().path("deciders").toString()).isEqualTo("[\"" + this.owner + "\"]");
    }

    @Test
    @DisplayName("the owner changes name, description, visibility and numbering; values left out stay")
    void changeSettings() throws IOException {
        final Reply changed = this.send("PATCH", path("/settings"), this.owner, Map.of("name", "Renamed",
                "description", "What it is about", "numberPrefix", "NEW", "numberWidth", 5));
        assertThat(changed.status()).as(changed.body().toString()).isEqualTo(200);
        assertThat(changed.body().path("name").asString()).isEqualTo("Renamed");
        assertThat(changed.body().path("description").asString()).isEqualTo("What it is about");
        assertThat(changed.body().path("visibility").asString()).isEqualTo("private");
        assertThat(changed.body().path("numberPrefix").asString()).isEqualTo("NEW");
        final Reply cleared = this.send("PATCH", path("/settings"), this.owner, Map.of("description", "",
                "visibility", "public"));
        assertThat(cleared.body().path("description").isNull()).isTrue();
        assertThat(cleared.body().path("name").asString()).isEqualTo("Renamed");
        assertThat(this.send("GET", path(""), null, null).status()).isEqualTo(200);
        final Reply proposal = this.send("GET", path("/proposals/1"), this.owner, null);
        assertThat(proposal.status()).as(proposal.body().toString()).isEqualTo(200);
        assertThat(proposal.body().toString()).contains("NEW-00001").contains("First");
    }

    @Test
    @DisplayName("the settings name the number the next proposal gets, and it moves on with every new proposal")
    void nextNumber() throws IOException {
        assertThat(this.send("GET", path("/settings"), this.owner, null).body().path("nextNumber").asInt())
                .isEqualTo(2);
        this.expect(201, "POST", path("/proposals"), this.owner, Map.of("title", "Second"));
        final Reply settings = this.send("GET", path("/settings"), this.owner, null);
        assertThat(settings.body().path("nextNumber").asInt()).as(settings.body().toString()).isEqualTo(3);
        final Reply changed = this.send("PATCH", path("/settings"), this.owner, Map.of("numberWidth", 4));
        assertThat(changed.body().path("nextNumber").asInt()).isEqualTo(3);
    }

    @Test
    @DisplayName("invalid settings are refused with every problem, and nothing changes")
    void invalidSettings() throws IOException {
        final Reply refused = this.send("PATCH", path("/settings"), this.owner, Map.of("name", " ",
                "numberPrefix", "lower", "numberWidth", 9));
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.body().path("problems").size()).isEqualTo(3);
        assertThat(refused.body().path("rules").valueStream().map(rule -> rule.path("rule").asString()).toList())
                .as("every problem carries its rule, in the same order").containsExactly("project-name-length",
                        "number-prefix-invalid", "number-width-invalid");
        assertThat(refused.body().path("rules").get(0).path("max").asInt()).isEqualTo(120);
        final Reply settings = this.send("GET", path("/settings"), this.owner, null);
        assertThat(settings.body().path("name").asString()).isEqualTo("Settings");
        assertThat(settings.body().path("numberPrefix").asString()).isEqualTo("SP");
    }

    @Test
    @DisplayName("only the owner reads or changes the settings, members, archive and deletion")
    void ownerOnly() throws IOException {
        this.expect(200, "PUT", path("/deciders"), this.owner, Map.of("deciders", List.of(this.stranger)));
        assertThat(this.send("GET", path("/settings"), this.stranger, null).status()).isEqualTo(403);
        assertThat(this.send("PATCH", path("/settings"), this.stranger, Map.of("name", "Mine")).status())
                .isEqualTo(403);
        assertThat(this.send("PUT", path("/archive"), this.stranger, Map.of("archived", true)).status())
                .isEqualTo(403);
        assertThat(this.send("DELETE", path("?confirm=" + this.key), this.stranger, null).status())
                .isEqualTo(403);
        assertThat(this.send("POST", path("/members"), this.stranger, Map.of("login", "x", "role", "member"))
                .status()).isEqualTo(403);
        assertThat(this.send("GET", path("/settings"), null, null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("an archived project is read only, keeps everything, and takes writes again once taken out")
    void archive() throws IOException {
        final int topic = this.send("POST", path("/discussions"), this.owner, Map.of("title", "Topic",
                "body", "Before the archive.")).body().path("number").asInt();
        final Reply archived = this.send("PUT", path("/archive"), this.owner, Map.of("archived", true));
        assertThat(archived.body().path("archived").asBoolean()).isTrue();
        final Reply refused = this.send("POST", path("/proposals"), this.owner, Map.of("title", "Second"));
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.problem()).isEqualTo("project-archived");
        final Reply post = this.send("POST", path("/discussions/" + topic + "/posts"), this.owner,
                Map.of("body", "Still here?"));
        assertThat(post.status()).as(post.body().toString()).isEqualTo(409);
        assertThat(post.problem()).isEqualTo("project-archived");
        assertThat(post.body().path("detail").asString()).contains("archived").contains("read");
        final Reply opened = this.send("POST", path("/discussions"), this.owner, Map.of("title", "New",
                "body", "A topic."));
        assertThat(opened.status()).isEqualTo(409);
        assertThat(opened.problem()).isEqualTo("project-archived");
        assertThat(this.send("GET", path("/discussions/" + topic), this.owner, null).status()).isEqualTo(200);
        assertThat(this.send("GET", path("/proposals/1"), this.owner, null).status()).isEqualTo(200);
        assertThat(this.send("PATCH", path("/settings"), this.owner, Map.of("name", "Still mine")).status())
                .isEqualTo(200);
        this.expect(200, "PUT", path("/archive"), this.owner, Map.of("archived", false));
        this.expect(201, "POST", path("/proposals"), this.owner, Map.of("title", "Second"));
    }

    @Test
    @DisplayName("deleting needs the key typed again; a deleted project is gone for everyone, its rows stay")
    void delete() throws IOException {
        final Reply wrong = this.send("DELETE", path("?confirm=other"), this.owner, null);
        assertThat(wrong.status()).isEqualTo(422);
        assertThat(wrong.problem()).isEqualTo("confirmation-mismatch");
        assertThat(this.send("DELETE", path(""), this.owner, null).status()).isEqualTo(422);
        assertThat(this.send("GET", path(""), this.owner, null).status()).isEqualTo(200);
        assertThat(this.send("DELETE", path("?confirm=" + this.key), this.owner, null).status()).isEqualTo(204);
        assertThat(this.send("GET", path(""), this.owner, null).status()).isEqualTo(404);
        assertThat(this.send("GET", path("/proposals/1"), this.owner, null).status()).isEqualTo(404);
        assertThat(this.send("GET", "/api/v1/projects?limit=100", this.owner, null).body().toString())
                .doesNotContain("\"" + this.key + "\"");
        final Reply again = this.send("POST", "/api/v1/projects", this.owner, Map.of("key", this.key, "name", "Again",
                "visibility", "public", "numberPrefix", "SP", "numberWidth", 3, "preset", "simple"));
        assertThat(again.problem()).isEqualTo("project-key-taken");
        assertThat(this.database.sql("SELECT count(*) FROM proposal p JOIN project pr ON pr.id = p.project_id "
                + "WHERE pr.key = ?").param(this.key).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("a reader reads a private project, a member also writes, and a removed member reads nothing")
    void members() throws IOException {
        assertThat(this.send("GET", path(""), this.stranger, null).status()).isEqualTo(404);
        final Reply added = this.send("POST", path("/members"), this.owner, Map.of("login", this.strangerName,
                "role", "reader"));
        assertThat(added.status()).as(added.body().toString()).isEqualTo(201);
        assertThat(added.body().path("person").asString()).isEqualTo(this.stranger.toString());
        assertThat(this.send("GET", path("/proposals/1"), this.stranger, null).status()).isEqualTo(200);
        assertThat(this.send("POST", path("/proposals"), this.stranger, Map.of("title", "Mine")).status())
                .isEqualTo(403);
        this.expect(200, "PUT", path("/members/" + this.stranger), this.owner, Map.of("role", "member"));
        this.expect(201, "POST", path("/proposals"), this.stranger, Map.of("title", "Mine"));
        final JsonNode members = this.send("GET", path("/members"), this.owner, null).body().path("members");
        assertThat(members.size()).isEqualTo(1);
        assertThat(members.get(0).path("role").asString()).isEqualTo("member");
        assertThat(members.get(0).path("username").asString()).isEqualTo(this.strangerName);
        assertThat(this.send("DELETE", path("/members/" + this.stranger), this.owner, null).status())
                .isEqualTo(204);
        assertThat(this.send("GET", path(""), this.stranger, null).status()).isEqualTo(404);
        assertThat(this.send("GET", path("/proposals/2"), this.owner, null).body().toString()).contains("Mine");
        assertThat(this.send("DELETE", path("/members/" + this.stranger), this.owner, null).status())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("the project's may-start-a-proposal answer is exactly what starting one does, for every role")
    void mayCreateProposal() throws IOException {
        this.expect(201, "POST", path("/members"), this.owner, Map.of("login", this.strangerName, "role", "reader"));
        for (final String role : List.of("reader", "member")) {
            this.expect(200, "PUT", path("/members/" + this.stranger), this.owner, Map.of("role", role));
            final boolean offered = this.send("GET", path(""), this.stranger, null).body()
                    .path("mayCreateProposal").asBoolean();
            final int status = this.send("POST", path("/proposals"), this.stranger, Map.of("title", role)).status();
            assertThat(offered).as(role).isEqualTo(status == 201);
            assertThat(status).as(role).isEqualTo("member".equals(role) ? 201 : 403);
        }
        final boolean owner = this.send("GET", path(""), this.owner, null).body().path("mayCreateProposal")
                .asBoolean();
        assertThat(owner).isTrue();
        assertThat(this.send("GET", path(""), null, null).status()).as("signed out, private").isEqualTo(404);
    }

    @Test
    @DisplayName("members are found by e-mail address; unknown names, the owner and a non-member are refused")
    void memberRefusals() throws IOException {
        this.expect(201, "POST", path("/members"), this.owner, Map.of("login", " " + this.strangerName.toUpperCase(
                java.util.Locale.ROOT) + "@example.org ", "role", "member"));
        final Reply unknown = this.send("POST", path("/members"), this.owner, Map.of("login", "nobody-here",
                "role", "member"));
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.problem()).isEqualTo("account-unknown");
        final String ownerName = this.rows.findById(this.owner).orElseThrow().username();
        assertThat(this.send("POST", path("/members"), this.owner, Map.of("login", ownerName, "role", "member"))
                .status()).isEqualTo(422);
        assertThat(this.send("PUT", path("/members/" + UUID.randomUUID()), this.owner, Map.of("role", "member"))
                .status()).isEqualTo(404);
        assertThat(this.send("POST", path("/members"), this.owner, Map.of("login", this.strangerName)).status())
                .isEqualTo(400);
        assertThat(this.send("GET", path("/members"), this.owner, null).body().path("members").size())
                .isEqualTo(1);
        final Reply found = this.send("GET", path("/people/lookup?login=" + this.strangerName), this.owner, null);
        assertThat(found.body().path("person").asString()).isEqualTo(this.stranger.toString());
        assertThat(found.body().toString()).doesNotContain("@example.org");
        final String other = TestAccounts.member(this.accounts);
        final Reply probe = this.send("GET", path("/people/lookup?login=" + this.strangerName), this.account(other),
                null);
        assertThat(probe.status()).isEqualTo(404);
        assertThat(probe.problem()).isNotEqualTo("account-unknown");
    }

    @Test
    @DisplayName("the template impact runs for the owner only and tells the proposals the project holds")
    void templateImpact() throws IOException {
        final JsonNode template = this.send("GET", path("/template"), this.owner, null).body();
        final Map<String, Object> body = Map.of("baseVersion", template.path("version").asInt(), "definition",
                template.path("definition"), "changes", List.of());
        final Reply impact = this.send("POST", path("/template/impact"), this.owner, body);
        assertThat(impact.status()).as(impact.body().toString()).isEqualTo(200);
        assertThat(impact.body().path("publishable").asBoolean()).isTrue();
        assertThat(impact.body().path("proposals").asInt()).isEqualTo(1);
        assertThat(this.send("POST", path("/template/impact"), this.stranger, body).status()).isEqualTo(404);
        assertThat(this.send("POST", path("/template/impact"), this.owner, Map.of("definition",
                template.path("definition"))).status()).isEqualTo(428);
    }

    /**
     * Returns an address below the project.
     *
     * @param rest what follows the project's address
     * @return the address
     */
    @NotNull
    private String path(@NotNull final String rest) {
        return "/api/v1/projects/" + this.key + rest;
    }

    /**
     * Returns the identifier of an account.
     *
     * @param username the username
     * @return the identifier
     */
    @NotNull
    private UUID account(@NotNull final String username) {
        return this.rows.findByUsername(username).orElseThrow().id();
    }

    /**
     * Sends a request.
     *
     * @param method the method
     * @param path   the address
     * @param person who sends it, or {@code null} for nobody
     * @param body   the body, or {@code null}
     * @return the reply
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply send(@NotNull final String method, @NotNull final String path, @Nullable final UUID person,
                       @Nullable final Object body) throws IOException {
        return this.api.send(method, path, person, body);
    }

    /**
     * Sends a request and checks its status.
     *
     * @param status the status expected
     * @param method the method
     * @param path   the address
     * @param person who sends it
     * @param body   the body
     * @throws IOException if the request fails
     */
    private void expect(final int status, @NotNull final String method, @NotNull final String path,
                        @NotNull final UUID person, @NotNull final Object body) throws IOException {
        final Reply reply = this.api.send(method, path, person, body);
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(status);
    }
}
