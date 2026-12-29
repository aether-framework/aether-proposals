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

package de.splatgames.aether.proposals.server.discussion.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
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
 * Finding topics by their words and telling a reader what they may do with one: the search of the topic list, which
 * never reveals the words of a hidden post, and the resolve, promote and moderate flags of a discussion, which agree
 * with what the server then accepts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class TopicFindingTest {

    /**
     * The project owner, its moderator.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The person who opens the topics.
     */
    private static final UUID STARTER = UUID.randomUUID();

    /**
     * Another signed-in person, neither starter nor moderator.
     */
    private static final UUID OTHER = UUID.randomUUID();

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * Talks to the server.
     */
    private ApiClient api;

    /**
     * The project key.
     */
    private String key;

    /**
     * Creates a public project.
     *
     * @throws IOException if the server cannot be reached
     */
    @BeforeEach
    void project() throws IOException {
        this.api = new ApiClient(this.port);
        this.key = ProposalRig.uniqueKey("find");
        this.expect(201, "POST", "/api/v1/projects", OWNER, Map.of("key", this.key, "name", "Find", "visibility",
                "public", "numberPrefix", "F", "numberWidth", 3, "preset", "simple"));
    }

    /**
     * Checks the search over titles and posts, with the resolved filter and the next link.
     *
     * @throws IOException if the server cannot be reached
     */
    @Test
    @DisplayName("the topic search matches titles and visible posts, any case, literally, with the filter and pages")
    void search() throws IOException {
        final int shake = this.open("Should camera SHAKE be part of the engine?", "Asking before a proposal.");
        final int tiles = this.open("Tile sizes", "Is 16 px enough? Screen shake would hide seams.");
        final int other = this.open("Release dates", "When do we ship 1.0?");
        final int percent = this.open("100% coverage", "A goal or a trap?");

        assertThat(this.numbers("q=shake")).containsExactly(tiles, shake);
        assertThat(this.numbers("q=%20Shake%20")).containsExactly(tiles, shake);
        assertThat(this.numbers("q=release")).containsExactly(other);
        assertThat(this.numbers("q=100%25")).containsExactly(percent);
        assertThat(this.numbers("q=0_")).isEmpty();
        assertThat(this.numbers("q=")).containsExactly(percent, other, tiles, shake);

        this.expect(200, "PUT", this.discussions("/" + shake + "/resolution"), STARTER, Map.of("resolved", true,
                "note", "Not now."));
        assertThat(this.numbers("q=shake&resolved=true")).containsExactly(shake);
        assertThat(this.numbers("q=shake&resolved=false")).containsExactly(tiles);

        final JsonNode first = this.expect(200, "GET", this.discussions("?limit=1&q=shake"), null, null);
        assertThat(first.path("next").asString()).contains("q=shake").contains("cursor=");
        final JsonNode second = this.expect(200, "GET", first.path("next").asString(), null, null);
        assertThat(second.path("items").get(0).path("number").asInt()).isEqualTo(shake);
        assertThat(second.path("nextCursor").isNull()).isTrue();

        assertThat(this.expect(200, "GET", this.discussions(""), null, null).path("mayOpen").asBoolean()).isFalse();
        assertThat(this.expect(200, "GET", this.discussions(""), OTHER, null).path("mayOpen").asBoolean()).isTrue();

        final Reply tooLong = this.api.send("GET", this.discussions("?q=" + "x".repeat(201)), null, null);
        assertThat(tooLong.status()).isEqualTo(422);
    }

    /**
     * Checks that the words of a hidden post are not found, for no one, and are found again once it is shown.
     *
     * @throws IOException if the server cannot be reached
     */
    @Test
    @DisplayName("words only in a hidden post find nothing, also for the moderator, until the post is shown again")
    void hiddenWordsStayHidden() throws IOException {
        final int topic = this.open("Build times", "They are slow.");
        this.expect(201, "POST", this.discussions("/" + topic + "/posts"), OTHER, Map.of("body",
                "my password is hunter2"));
        assertThat(this.numbers("q=hunter2")).containsExactly(topic);
        this.expect(200, "POST", this.discussions("/" + topic + "/posts/2/hide"), OWNER, Map.of("reason",
                "A secret."));
        assertThat(this.numbers("q=hunter2")).isEmpty();
        assertThat(this.numbersAs(OWNER, "q=hunter2")).isEmpty();
        this.expect(200, "POST", this.discussions("/" + topic + "/posts/2/restore"), OWNER, Map.of());
        assertThat(this.numbers("q=hunter2")).containsExactly(topic);
    }

    /**
     * Checks the flags against what the server accepts, for each person, before and after the promotion.
     *
     * @throws IOException if the server cannot be reached
     */
    @Test
    @DisplayName("mayResolve, mayPromote and mayModerate say exactly who the server lets resolve, promote and hide")
    void flagsMatchTheServer() throws IOException {
        final int topic = this.open("Camera shake", "Engine or game?");
        final String path = this.discussions("/" + topic);

        this.flags(path, null, false, false, false);
        this.flags(path, OTHER, false, false, false);
        this.flags(path, STARTER, true, true, false);
        this.flags(path, OWNER, true, true, true);

        assertThat(this.api.send("PUT", path + "/resolution", OTHER, Map.of("resolved", true)).status())
                .isEqualTo(403);
        assertThat(this.api.send("POST", path + "/promotion", OTHER, Map.of()).status()).isEqualTo(403);
        assertThat(this.api.send("POST", path + "/posts/1/hide", STARTER, Map.of("reason", "x")).status())
                .isEqualTo(403);
        this.expect(200, "PUT", path + "/resolution", OWNER, Map.of("resolved", true, "note", "Done."));
        this.expect(200, "PUT", path + "/resolution", STARTER, Map.of("resolved", false, "note", "Not yet."));

        final JsonNode promoted = this.expect(201, "POST", path + "/promotion", STARTER, Map.of());
        final int proposal = promoted.path("proposal").asInt();
        assertThat(promoted.path("topic").path("mayPromote").asBoolean()).isFalse();
        this.flags(path, OWNER, true, false, true);
        // A promoted topic takes no new posts, so no one is offered the composer there.
        assertThat(this.expect(200, "GET", path, STARTER, null).path("mayPost").asBoolean()).isFalse();
        assertThat(this.api.send("POST", path + "/posts", STARTER, Map.of("body", "More?")).status())
                .isEqualTo(409);
        assertThat(this.api.send("POST", path + "/promotion", OWNER, Map.of()).problem())
                .isEqualTo("already-promoted");

        assertThat(this.api.send("GET", "/api/v1/projects/" + this.key + "/proposals/" + proposal, null, null)
                .status()).as("nothing is published yet, so only members and its author see it").isEqualTo(404);
        final JsonNode created = this.expect(200, "GET", "/api/v1/projects/" + this.key + "/proposals/" + proposal,
                STARTER, null);
        assertThat(created.toString()).contains("Camera shake");
        final JsonNode discussion = this.expect(200, "GET", "/api/v1/projects/" + this.key + "/proposals/" + proposal
                + "/discussion", OWNER, null);
        assertThat(discussion.path("origin").asInt()).isEqualTo(topic);
        assertThat(discussion.path("mayResolve").asBoolean()).isFalse();
        assertThat(discussion.path("mayPromote").asBoolean()).isFalse();
        assertThat(discussion.path("mayModerate").asBoolean()).isTrue();
    }

    /**
     * Opens a topic as the starter.
     *
     * @param title the title
     * @param body  the first post
     * @return its number
     * @throws IOException if the server cannot be reached
     */
    private int open(@NotNull final String title, @NotNull final String body) throws IOException {
        return this.expect(201, "POST", this.discussions(""), STARTER, Map.of("title", title, "body", body))
                .path("number").asInt();
    }

    /**
     * Checks the flags a person reads on a discussion.
     *
     * @param path     the discussion's path
     * @param person   who reads, or {@code null}
     * @param resolve  the expected {@code mayResolve}
     * @param promote  the expected {@code mayPromote}
     * @param moderate the expected {@code mayModerate}
     * @throws IOException if the server cannot be reached
     */
    private void flags(@NotNull final String path, @Nullable final UUID person, final boolean resolve,
                       final boolean promote, final boolean moderate) throws IOException {
        final JsonNode view = this.expect(200, "GET", path, person, null);
        assertThat(view.path("mayResolve").asBoolean()).as("mayResolve for " + person).isEqualTo(resolve);
        assertThat(view.path("mayPromote").asBoolean()).as("mayPromote for " + person).isEqualTo(promote);
        assertThat(view.path("mayModerate").asBoolean()).as("mayModerate for " + person).isEqualTo(moderate);
    }

    /**
     * Lists the numbers of the topics a query finds, read by nobody signed in.
     *
     * @param query the query string
     * @return the numbers, highest first
     * @throws IOException if the server cannot be reached
     */
    @NotNull
    private List<Integer> numbers(@NotNull final String query) throws IOException {
        return this.numbersAs(null, query);
    }

    /**
     * Lists the numbers of the topics a query finds.
     *
     * @param person who reads, or {@code null}
     * @param query  the query string
     * @return the numbers, highest first
     * @throws IOException if the server cannot be reached
     */
    @NotNull
    private List<Integer> numbersAs(@Nullable final UUID person, @NotNull final String query) throws IOException {
        final List<Integer> numbers = new ArrayList<>();
        for (final JsonNode item : this.expect(200, "GET", this.discussions("?" + query), person, null)
                .path("items")) {
            numbers.add(item.path("number").asInt());
        }
        return numbers;
    }

    /**
     * Sends a request and checks its status.
     *
     * @param status the expected status
     * @param method the method
     * @param path   the path
     * @param person who sends it, or {@code null}
     * @param body   the body, or {@code null}
     * @return the response body
     * @throws IOException if the server cannot be reached
     */
    @NotNull
    private JsonNode expect(final int status, @NotNull final String method, @NotNull final String path,
                            @Nullable final UUID person, @Nullable final Object body) throws IOException {
        final Reply reply = this.api.send(method, path, person, body);
        assertThat(reply.status()).as(method + " " + path + ": " + reply.body()).isEqualTo(status);
        return reply.body();
    }

    /**
     * Returns a path under the project's discussions.
     *
     * @param rest the rest of the path
     * @return the path
     */
    @NotNull
    private String discussions(@NotNull final String rest) {
        return "/api/v1/projects/" + this.key + "/discussions" + rest;
    }
}
