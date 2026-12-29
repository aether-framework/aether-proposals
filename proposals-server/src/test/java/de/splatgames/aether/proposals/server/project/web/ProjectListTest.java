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

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Checks the list of projects: everybody sees the public ones, members see their private ones too, every project
 * appears exactly once across the pages, and each carries its description and proposal counts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProjectListTest {

    /**
     * The owner of the test's projects.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * The client.
     */
    private ApiClient api;

    /**
     * The public project's key.
     */
    private String open;

    /**
     * The private project's key.
     */
    private String closed;

    /**
     * Creates a public project with a draft, a proposal in review and an accepted one, and a private project.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void projects() throws IOException {
        this.api = new ApiClient(this.port);
        this.open = ProposalRig.uniqueKey("lst");
        this.closed = ProposalRig.uniqueKey("lst");
        final Map<String, Object> project = new HashMap<>(Map.of("key", this.open, "name", "Listed",
                "description", "A project to list.", "visibility", "public", "numberPrefix", "L", "numberWidth", 2,
                "preset", "simple"));
        this.expect(201, "POST", "/api/v1/projects", project);
        project.put("key", this.closed);
        project.put("visibility", "private");
        project.remove("description");
        this.expect(201, "POST", "/api/v1/projects", project);
        final String proposals = "/api/v1/projects/" + this.open + "/proposals";
        this.expect(201, "POST", proposals, Map.of("title", "One"));
        this.expect(201, "POST", proposals, Map.of("title", "Two"));
        this.expect(200, "PUT", proposals + "/2/draft", Map.of("draftVersion", 1, "templateVersion", 1, "title",
                "Two", "fields", Map.of(), "sections", Map.of("summary", "S", "motivation", "M", "design", "D")));
        this.expect(201, "POST", proposals + "/2/revisions", Map.of("draftVersion", 2, "message", ""));
        this.expect(200, "POST", proposals + "/2/state", Map.of("from", "draft", "to", "review"));
        this.expect(201, "POST", proposals, Map.of("title", "Three"));
        this.expect(200, "PUT", proposals + "/3/draft", Map.of("draftVersion", 1, "templateVersion", 1, "title",
                "Three", "fields", Map.of(), "sections", Map.of("summary", "S", "motivation", "M", "design", "D")));
        this.expect(201, "POST", proposals + "/3/revisions", Map.of("draftVersion", 2, "message", ""));
        this.expect(200, "POST", proposals + "/3/state", Map.of("from", "draft", "to", "review"));
        this.expect(201, "POST", proposals + "/3/decisions", Map.of("from", "review", "to", "accepted",
                "revision", 1, "reason", "Agreed."));
    }

    @Test
    @DisplayName("a signed-out reader sees public projects with their description and the undecided counts of what is "
            + "published, never private ones")
    void signedOut() throws IOException {
        final Map<String, JsonNode> projects = this.all(null, 50);
        assertThat(projects).containsKey(this.open).doesNotContainKey(this.closed);
        final JsonNode listed = projects.get(this.open);
        assertThat(listed.path("name").asString()).isEqualTo("Listed");
        assertThat(listed.path("description").asString()).isEqualTo("A project to list.");
        assertThat(listed.path("visibility").asString()).isEqualTo("public");
        assertThat(listed.path("openProposals").asInt()).as("the never published draft is not counted")
                .isEqualTo(1);
        assertThat(listed.path("inReview").asInt()).isEqualTo(1);
        assertThat(this.all(OWNER, 50).get(this.open).path("openProposals").asInt()).as("a member counts the draft")
                .isEqualTo(2);
        assertThat(this.all(UUID.randomUUID(), 50)).as("another member").doesNotContainKey(this.closed);
    }

    @Test
    @DisplayName("the owner sees the private project too, and small pages give every project exactly once")
    void member() throws IOException {
        final Map<String, JsonNode> projects = this.all(OWNER, 7);
        assertThat(projects).containsKeys(this.open, this.closed);
        assertThat(projects.get(this.closed).path("description").isNull()).isTrue();
        assertThat(projects.get(this.closed).path("openProposals").asInt()).isZero();
    }

    @Test
    @DisplayName("a signed-in newcomer to a public project is offered a new proposal exactly when it would be saved")
    void newcomerMayCreateProposal() throws IOException {
        final UUID newcomer = UUID.randomUUID();
        final String project = "/api/v1/projects/" + this.open;
        final Reply read = this.api.send("GET", project, newcomer, null);
        assertThat(read.status()).isEqualTo(200);
        final boolean offered = read.body().path("mayCreateProposal").asBoolean();
        final int status = this.api.send("POST", project + "/proposals", newcomer, Map.of("title", "Mine")).status();
        assertThat(offered).as("offered, while creating answered " + status).isEqualTo(status == 201);
        final boolean anonymous = this.api.send("GET", project, null, null).body().path("mayCreateProposal")
                .asBoolean();
        assertThat(anonymous).isFalse();
        assertThat(this.api.send("POST", project + "/proposals", null, Map.of("title", "Nobody's")).status())
                .isNotEqualTo(201);
    }

    @Test
    @DisplayName("the list tells whether the asker may start a project, and the answer is what creating does")
    void mayCreateProject() throws IOException {
        final Reply anonymous = this.api.send("GET", "/api/v1/projects?limit=1", null, null);
        assertThat(anonymous.body().path("mayCreateProject").isBoolean()).as(anonymous.body().toString()).isTrue();
        final Reply refused = this.api.send("POST", "/api/v1/projects", null, Map.of("key",
                ProposalRig.uniqueKey("lst"), "name", "No", "visibility", "public", "numberPrefix", "N",
                "numberWidth", 2, "preset", "simple"));
        assertThat(anonymous.body().path("mayCreateProject").asBoolean())
                .isEqualTo(refused.status() == 201).isFalse();
        final Reply member = this.api.send("GET", "/api/v1/projects?limit=1", OWNER, null);
        final Reply created = this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key",
                ProposalRig.uniqueKey("lst"), "name", "Yes", "visibility", "public", "numberPrefix", "Y",
                "numberWidth", 2, "preset", "simple"));
        assertThat(member.body().path("mayCreateProject").asBoolean())
                .isEqualTo(created.status() == 201).isTrue();
    }

    @Test
    @DisplayName("a page size outside 1 to 100 is refused, and a cursor past the end gives an empty last page")
    void limits() throws IOException {
        assertThat(this.api.send("GET", "/api/v1/projects?limit=0", null, null).status()).isEqualTo(422);
        assertThat(this.api.send("GET", "/api/v1/projects?limit=101", null, null).status()).isEqualTo(422);
        final Reply end = this.api.send("GET", "/api/v1/projects?cursor=zzzzzzzzzz", null, null);
        assertThat(end.status()).as(end.body().toString()).isEqualTo(200);
        assertThat(end.body().path("items").isEmpty()).isTrue();
        assertThat(end.body().path("next").isNull()).isTrue();
    }

    /**
     * Reads every page of the list and checks that keys come in order and never twice.
     *
     * @param asker who asks, or {@code null} for nobody signed in
     * @param limit the page size
     * @return the projects by key
     * @throws IOException if a request fails
     */
    @NotNull
    private Map<String, JsonNode> all(@Nullable final UUID asker, final int limit) throws IOException {
        final Map<String, JsonNode> projects = new HashMap<>();
        final List<String> order = new ArrayList<>();
        String cursor = null;
        do {
            final Reply page = this.api.send("GET", "/api/v1/projects?limit=" + limit + (cursor == null ? ""
                    : "&cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8)), asker, null);
            assertThat(page.status()).as(page.body().toString()).isEqualTo(200);
            assertThat(page.body().path("items").size()).isLessThanOrEqualTo(limit);
            page.body().path("items").forEach(project -> {
                final String key = project.path("key").asString();
                assertThat(projects.put(key, project)).as("listed twice: " + key).isNull();
                order.add(key);
            });
            cursor = page.body().path("nextCursor").isNull() ? null : page.body().path("nextCursor").asString();
        } while (cursor != null);
        assertThat(order).isSorted();
        return projects;
    }

    /**
     * Sends a request as the owner and expects a status.
     *
     * @param status the expected status
     * @param method the method
     * @param path   the path
     * @param body   the body
     * @throws IOException if the request fails
     */
    private void expect(final int status, @NotNull final String method, @NotNull final String path,
                        @NotNull final Object body) throws IOException {
        final Reply reply = this.api.send(method, path, OWNER, body);
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(status);
    }
}
