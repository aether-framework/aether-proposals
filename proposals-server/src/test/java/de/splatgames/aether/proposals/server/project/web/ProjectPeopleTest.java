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

package de.splatgames.aether.proposals.server.project.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
 * Checks the people lookup of a project: readers learn the names of the people who acted in a project they may
 * read, and nothing about anybody else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProjectPeopleTest {

    /**
     * The port of the running server.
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
     * The database, to give an account a display name or disable it.
     */
    @Autowired
    private JdbcClient database;

    /**
     * The client.
     */
    private ApiClient api;

    /**
     * The owner of both projects.
     */
    private UUID owner;

    /**
     * A member who opened a topic in the public project.
     */
    private UUID commenter;

    /**
     * A member who is the private project's decider and acted nowhere else.
     */
    private UUID decider;

    /**
     * A member who never acted in either project.
     */
    private UUID stranger;

    /**
     * The public project's key.
     */
    private String open;

    /**
     * The private project's key.
     */
    private String closed;

    /**
     * Runs the setup if no test ran it yet, so that the accounts made here do not take the administrator's place,
     * then creates the accounts, a public project with a proposal and a topic, and a private project with a decider.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void projects() throws IOException {
        ApiClient.administrator(this.port);
        this.api = new ApiClient(this.port);
        this.owner = this.account();
        this.commenter = this.account();
        this.decider = this.account();
        this.stranger = this.account();
        this.open = ProposalRig.uniqueKey("ppl");
        this.closed = ProposalRig.uniqueKey("ppl");
        this.expect(201, "POST", "/api/v1/projects", this.owner, project(this.open, "public"));
        this.expect(201, "POST", "/api/v1/projects/" + this.open + "/proposals", this.owner, Map.of("title", "One"));
        this.expect(201, "POST", "/api/v1/projects/" + this.open + "/discussions", this.commenter, Map.of("title",
                "A question", "body", "Why?"));
        this.expect(201, "POST", "/api/v1/projects", this.owner, project(this.closed, "private"));
        this.expect(200, "PUT", "/api/v1/projects/" + this.closed + "/deciders", this.owner, Map.of("deciders",
                List.of(this.decider)));
        this.expect(201, "POST", "/api/v1/projects", this.stranger, project(ProposalRig.uniqueKey("ppl"), "public"));
    }

    @Test
    @DisplayName("a signed-out reader of a public project learns the names of the people who acted in it")
    void publicNames() throws IOException {
        final Reply reply = this.lookup(this.open, null, this.owner, this.commenter, this.stranger, this.decider,
                UUID.randomUUID());
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
        final Map<String, JsonNode> people = people(reply);
        assertThat(people).containsOnlyKeys(this.owner.toString(), this.commenter.toString());
        final String username = this.rows.findById(this.commenter).orElseThrow().username();
        assertThat(people.get(this.commenter.toString()).path("username").asString()).isEqualTo(username);
        assertThat(people.get(this.commenter.toString()).path("displayName").asString()).isEqualTo(username);
        assertThat(reply.body().toString()).as("never an e-mail address").doesNotContain("@example.org")
                .doesNotContain("email");
    }

    @Test
    @DisplayName("a private project's people are named to its members only, and its deciders count as acted")
    void privateNames() throws IOException {
        assertThat(this.lookup(this.closed, null, this.owner).status()).isEqualTo(404);
        assertThat(this.lookup(this.closed, this.stranger, this.owner).status()).isEqualTo(404);
        final Reply member = this.lookup(this.closed, this.decider, this.owner, this.decider, this.commenter);
        assertThat(member.status()).as(member.body().toString()).isEqualTo(200);
        assertThat(people(member)).containsOnlyKeys(this.owner.toString(), this.decider.toString());
    }

    @Test
    @DisplayName("a private project names and suggests its members before they act; a public one keeps them unnamed")
    void memberNames() throws IOException {
        final String login = this.rows.findById(this.stranger).orElseThrow().username();
        this.expect(201, "POST", "/api/v1/projects/" + this.closed + "/members", this.owner, Map.of("login", login,
                "role", "reader"));
        final Reply named = this.lookup(this.closed, this.decider, this.stranger);
        assertThat(named.status()).as(named.body().toString()).isEqualTo(200);
        assertThat(people(named).get(this.stranger.toString()).path("username").asString()).isEqualTo(login);
        assertThat(ids(this.suggest(this.closed, this.decider, "", null))).contains(this.stranger.toString());

        this.expect(201, "POST", "/api/v1/projects/" + this.open + "/members", this.owner, Map.of("login", login,
                "role", "member"));
        assertThat(people(this.lookup(this.open, null, this.stranger))).as("a public member list stays private")
                .isEmpty();
    }

    @Test
    @DisplayName("a public project names and suggests a newcomer to its own people at once, never to outsiders")
    void publicNewcomer() throws IOException {
        final UUID newcomer = this.account();
        final String login = this.rows.findById(newcomer).orElseThrow().username();
        this.database.sql("UPDATE account SET display_name = 'Rita Roth' WHERE id = :id").param("id", newcomer)
                .update();
        final UUID member = this.account();
        final String memberLogin = this.rows.findById(member).orElseThrow().username();
        this.expect(201, "POST", "/api/v1/projects/" + this.open + "/members", this.owner, Map.of("login", memberLogin,
                "role", "member"));
        this.expect(201, "POST", "/api/v1/projects/" + this.open + "/members", this.owner, Map.of("login", login,
                "role", "reader"));

        for (final UUID insider : List.of(this.owner, member)) {
            final Reply named = this.lookup(this.open, insider, newcomer);
            assertThat(named.status()).as(named.body().toString()).isEqualTo(200);
            assertThat(people(named).get(newcomer.toString()).path("displayName").asString())
                    .as("the inviter's news names the newcomer").isEqualTo("Rita Roth");
            assertThat(ids(this.suggest(this.open, insider, "ri", null))).as("a mention finds the newcomer")
                    .containsExactly(newcomer.toString());
        }
        final List<String> anybody = ids(this.suggest(this.open, member, "", null));
        assertThat(anybody).as("people who took part come before people who did not")
                .containsSubsequence(this.commenter.toString(), newcomer.toString())
                .containsSubsequence(this.owner.toString(), member.toString());

        assertThat(people(this.lookup(this.open, this.stranger, newcomer))).as("an outsider learns no member")
                .isEmpty();
        assertThat(ids(this.suggest(this.open, this.stranger, "ri", null))).isEmpty();
        assertThat(ids(this.suggest(this.open, null, "ri", null))).isEmpty();
    }

    @Test
    @DisplayName("a lookup names at most 100 people, and a malformed one is refused")
    void limits() throws IOException {
        final List<UUID> many = IntStream.range(0, 101).mapToObj(index -> UUID.randomUUID()).toList();
        assertThat(this.lookup(this.open, null, many.toArray(UUID[]::new)).status()).isEqualTo(422);
        assertThat(this.api.send("GET", "/api/v1/projects/" + this.open + "/people?id=nope", null, null).status())
                .isEqualTo(400);
        final Reply none = this.api.send("GET", "/api/v1/projects/" + this.open + "/people", null, null);
        assertThat(none.status()).isEqualTo(200);
        assertThat(none.body().path("people").isEmpty()).isTrue();
    }

    @Test
    @DisplayName("suggestions for a mention find people who acted, by username or by a word of the display name")
    void suggestions() throws IOException {
        final String username = this.rows.findById(this.commenter).orElseThrow().username();
        this.database.sql("UPDATE account SET display_name = 'Ada Lovelace' WHERE id = :id")
                .param("id", this.commenter).update();
        final Reply byName = this.suggest(this.open, this.owner, username.substring(0, 3), null);
        assertThat(byName.status()).as(byName.body().toString()).isEqualTo(200);
        assertThat(ids(byName)).contains(this.commenter.toString()).doesNotContain(this.stranger.toString());
        assertThat(ids(this.suggest(this.open, this.owner, "LOVE", null))).containsExactly(this.commenter.toString());
        assertThat(ids(this.suggest(this.open, this.owner, "ada", null))).containsExactly(this.commenter.toString());
        assertThat(ids(this.suggest(this.open, this.owner, "", null)))
                .containsExactlyInAnyOrder(this.owner.toString(), this.commenter.toString());
        assertThat(byName.body().toString()).as("never an e-mail address").doesNotContain("email");
    }

    @Test
    @DisplayName("suggestions leave out disabled accounts, take wildcards literally and follow the read rule")
    void suggestionRules() throws IOException {
        assertThat(ids(this.suggest(this.open, this.owner, "%", null))).isEmpty();
        assertThat(ids(this.suggest(this.open, this.owner, "_", null))).isEmpty();
        this.database.sql("UPDATE account SET state = 'DISABLED' WHERE id = :id").param("id", this.commenter)
                .update();
        assertThat(ids(this.suggest(this.open, this.owner, "", null))).containsExactly(this.owner.toString());
        assertThat(this.suggest(this.closed, this.stranger, "", null).status()).isEqualTo(404);
        assertThat(this.suggest(this.closed, null, "", null).status()).isEqualTo(404);
        assertThat(ids(this.suggest(this.closed, this.decider, "", null)))
                .containsExactlyInAnyOrder(this.owner.toString(), this.decider.toString());
    }

    @Test
    @DisplayName("suggestions are bounded: 1 to 20 people and words of at most 32 characters")
    void suggestionLimits() throws IOException {
        assertThat(this.suggest(this.open, this.owner, "", 0).status()).isEqualTo(422);
        assertThat(this.suggest(this.open, this.owner, "", 21).status()).isEqualTo(422);
        assertThat(this.suggest(this.open, this.owner, "a".repeat(33), null).status()).isEqualTo(422);
        assertThat(ids(this.suggest(this.open, this.owner, "", 1))).hasSize(1);
    }

    /**
     * Asks for mention suggestions.
     *
     * @param project the project key
     * @param asker   who asks, or {@code null} for nobody signed in
     * @param words   what was typed after the at sign
     * @param limit   the most people, or {@code null} for the default
     * @return the reply
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply suggest(@NotNull final String project, @Nullable final UUID asker, @NotNull final String words,
                          @Nullable final Integer limit) throws IOException {
        final String query = "q=" + URLEncoder.encode(words, StandardCharsets.UTF_8)
                + (limit == null ? "" : "&limit=" + limit);
        return this.api.send("GET", "/api/v1/projects/" + project + "/people/suggestions?" + query, asker, null);
    }

    /**
     * Returns the identifiers in a reply, in its order.
     *
     * @param reply the reply
     * @return the identifiers
     */
    @NotNull
    private static List<String> ids(@NotNull final Reply reply) {
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
        final List<String> ids = new ArrayList<>();
        reply.body().path("people").forEach(person -> ids.add(person.path("id").asString()));
        return ids;
    }

    /**
     * Looks people up.
     *
     * @param project the project key
     * @param asker   who asks, or {@code null} for nobody signed in
     * @param ids     the people
     * @return the reply
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply lookup(@NotNull final String project, @Nullable final UUID asker, @NotNull final UUID... ids)
            throws IOException {
        final String query = Arrays.stream(ids).map(id -> "id=" + id).collect(Collectors.joining("&"));
        return this.api.send("GET", "/api/v1/projects/" + project + "/people?" + query, asker, null);
    }

    /**
     * Returns the people of a reply by identifier.
     *
     * @param reply the reply
     * @return the people
     */
    @NotNull
    private static Map<String, JsonNode> people(@NotNull final Reply reply) {
        final Map<String, JsonNode> people = new HashMap<>();
        reply.body().path("people").forEach(person -> people.put(person.path("id").asString(), person));
        return people;
    }

    /**
     * Creates an account and returns its identifier.
     *
     * @return the identifier
     */
    @NotNull
    private UUID account() {
        return this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow().id();
    }

    /**
     * Returns the body that creates a project.
     *
     * @param key        the key
     * @param visibility the visibility
     * @return the body
     */
    @NotNull
    private static Map<String, Object> project(@NotNull final String key, @NotNull final String visibility) {
        return Map.of("key", key, "name", "People " + key, "visibility", visibility, "numberPrefix", "P",
                "numberWidth", 2, "preset", "simple");
    }

    /**
     * Sends a request and expects a status.
     *
     * @param status the expected status
     * @param method the method
     * @param path   the path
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
