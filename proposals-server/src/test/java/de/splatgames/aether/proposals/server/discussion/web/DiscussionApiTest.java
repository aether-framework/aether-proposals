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
 * The discussion API over HTTP: topics, posts with quotes and concerns, paging, read markers, moderation, review
 * rounds and the decision, with their problem documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DiscussionApiTest {

    /**
     * The project owner, also its decider and moderator.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * Another signed-in person.
     */
    private static final UUID GUEST = UUID.randomUUID();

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
     * Creates a project with one proposal in review.
     *
     * @throws IOException if the server cannot be reached
     */
    @BeforeEach
    void project() throws IOException {
        this.api = new ApiClient(this.port);
        this.key = ProposalRig.uniqueKey("talk");
        this.expect(201, "POST", "/api/v1/projects", OWNER, Map.of("key", this.key, "name", "Talk", "visibility",
                "public", "numberPrefix", "T", "numberWidth", 3, "preset", "simple"));
        this.expect(201, "POST", this.proposal(""), OWNER, Map.of("title", "Attributes"));
        this.expect(200, "PUT", this.proposal("/1/draft"), OWNER, Map.of("draftVersion", 1, "templateVersion", 1,
                "title", "Attributes", "fields", Map.of(), "sections", Map.of("summary", "Attributes are data.",
                        "motivation", "A library cannot retire a type.", "design", "Written before it.")));
        this.expect(201, "POST", this.proposal("/1/revisions"), OWNER, Map.of("draftVersion", 2, "message", ""));
        this.expect(200, "POST", this.proposal("/1/state"), OWNER, Map.of("from", "draft", "to", "review"));
    }

    @Test
    @DisplayName("a proposal's discussion takes posts, quotes and concerns, and the decision closes the round")
    void proposalWalk() throws IOException {
        final JsonNode discussion = this.expect(200, "GET", this.proposal("/1/discussion"), GUEST, null);
        assertThat(discussion.path("kind").asString()).isEqualTo("proposal");
        final String posts = this.discussions("/" + discussion.path("number").asInt() + "/posts");

        final JsonNode round = this.expect(200, "GET", this.proposal("/1/reviews"), GUEST, null).get(0);
        assertThat(round.path("round").asInt()).isEqualTo(1);
        assertThat(round.path("closed").asBoolean()).isFalse();
        assertThat(round.path("post").isNull()).isTrue();
        assertThat(round.path("revision").asInt()).isEqualTo(1);
        assertThat(round.path("openedBy").path("kind").asString()).isEqualTo("person");
        assertThat(round.path("endsAt").isNull()).as("the simple workflow has no minimum review time").isTrue();
        final JsonNode quoted = this.expect(201, "POST", posts, GUEST, Map.of("body", "Which **library**?",
                "quote", Map.of("section", "motivation", "revision", 1, "text", "retire a type"), "concern", true));
        assertThat(quoted.path("html").asString()).contains("<strong>library</strong>");
        assertThat(quoted.path("quote").path("position").path("status").asString()).isEqualTo("unchanged");
        final Reply notThere = this.api.send("POST", posts, GUEST, Map.of("body", "x", "quote", Map.of("section",
                "motivation", "revision", 1, "text", "not in the text")));
        assertThat(notThere.problem()).isEqualTo("quote-not-found");

        final Reply unanswered = this.api.send("POST", this.proposal("/1/decisions"), OWNER, Map.of("from", "review",
                "to", "accepted", "revision", 1, "reason", "Agreed."));
        assertThat(unanswered.status()).isEqualTo(422);
        assertThat(unanswered.problem()).isEqualTo("concerns-unanswered");
        final JsonNode decision = this.expect(201, "POST", this.proposal("/1/decisions"), OWNER, Map.of("from",
                "review", "to", "accepted", "revision", 1, "reason", "Agreed.", "answers", List.of(Map.of("post",
                        quoted.path("seq").asInt(), "answer", "Any library."))));
        assertThat(decision.path("outcome").asString()).isEqualTo("Accepted");

        final JsonNode after = this.expect(200, "GET", this.proposal("/1/discussion"), GUEST, null);
        assertThat(after.path("phase").asString()).isEqualTo("decided");
        assertThat(after.path("pinned").size()).isPositive();
        assertThat(this.expect(200, "GET", this.proposal("/1/reviews"), null, null).get(0).path("closed")
                .asBoolean()).isTrue();
        assertThat(this.expect(200, "GET", this.proposal("/1/decisions"), null, null).size()).isEqualTo(1);
        final JsonNode concern = this.expect(200, "GET", posts + "/" + quoted.path("seq").asInt(), null, null);
        assertThat(concern.path("concern").path("state").asString()).isEqualTo("overruled");
    }

    @Test
    @DisplayName("a topic pages its posts, keeps read markers and edit history, hides with a trace and is promoted")
    void topicWalk() throws IOException {
        final JsonNode topic = this.expect(201, "POST", this.discussions(""), GUEST, Map.of("title", "Macros?",
                "body", "Should we have macros?"));
        final int number = topic.path("number").asInt();
        final String posts = this.discussions("/" + number + "/posts");
        for (int index = 0; index < 3; index++) {
            this.expect(201, "POST", posts, OWNER, Map.of("body", "answer " + index));
        }
        final JsonNode first = this.expect(200, "GET", posts + "?limit=2", null, null);
        assertThat(first.path("items").size()).isEqualTo(2);
        final JsonNode second = this.expect(200, "GET", posts + "?limit=2&cursor=" + first.path("nextCursor")
                .asString(), null, null);
        assertThat(second.path("items").get(0).path("seq").asInt()).isEqualTo(3);
        assertThat(this.api.send("GET", posts + "?cursor=x", null, null).status()).isEqualTo(422);

        final JsonNode unread = this.expect(200, "GET", this.discussions("/" + number + "/read"), GUEST, null);
        assertThat(unread.path("unreadCount").asInt()).isEqualTo(3);
        this.expect(200, "PUT", this.discussions("/" + number + "/read"), GUEST, Map.of("upTo", 4));
        assertThat(this.api.send("GET", this.discussions("/" + number + "/read"), null, null).status())
                .isEqualTo(401);

        this.expect(200, "PUT", posts + "/1", GUEST, Map.of("body", "Should we have hygienic macros?", "version", 1));
        final Reply stale = this.api.send("PUT", posts + "/1", GUEST, Map.of("body", "lost?", "version", 1));
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.problem()).isEqualTo("version-conflict");
        assertThat(this.expect(200, "GET", posts + "/1/history", null, null).path("versions").size()).isEqualTo(2);

        assertThat(this.api.send("POST", posts + "/2/hide", GUEST, Map.of("reason", "x")).status()).isEqualTo(403);
        this.expect(200, "POST", posts + "/2/hide", OWNER, Map.of("reason", "Off topic."));
        final JsonNode hidden = this.expect(200, "GET", posts + "/2", GUEST, null);
        assertThat(hidden.path("hidden").path("reason").asString()).isEqualTo("Off topic.");
        assertThat(hidden.path("body").isNull()).isTrue();
        assertThat(this.expect(200, "GET", posts + "/2", OWNER, null).path("body").asString()).isEqualTo("answer 0");

        final JsonNode promoted = this.expect(201, "POST", this.discussions("/" + number + "/promotion"), GUEST,
                Map.of("title", "Macros"));
        assertThat(promoted.path("topic").path("promotedTo").asInt()).isEqualTo(promoted.path("proposal").asInt());
        final Reply twice = this.api.send("POST", this.discussions("/" + number + "/promotion"), GUEST,
                Map.of("title", "Macros"));
        assertThat(twice.problem()).isEqualTo("already-promoted");
        assertThat(this.api.send("POST", posts, OWNER, Map.of("body", "late")).problem())
                .isEqualTo("discussion-closed");
        assertThat(this.expect(200, "GET", this.discussions("?limit=10"), null, null).path("items").size())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("missing fields, empty posts and unknown discussions answer with problem documents")
    void problems() throws IOException {
        assertThat(this.api.send("POST", this.discussions(""), GUEST, Map.of("body", "no title")).status())
                .isEqualTo(400);
        assertThat(this.api.send("POST", this.discussions(""), null, Map.of("title", "t", "body", "b")).status())
                .isEqualTo(401);
        assertThat(this.api.send("GET", this.discussions("/999"), null, null).status()).isEqualTo(404);
        final int number = this.expect(200, "GET", this.proposal("/1/discussion"), null, null).path("number").asInt();
        assertThat(this.api.send("POST", this.discussions("/" + number + "/posts"), GUEST, Map.of("body", "  "))
                .status()).isEqualTo(422);
        assertThat(this.api.send("POST", this.proposal("/1/reviews"), OWNER, Map.of("revision", 1, "endsOn",
                "2099-01-01")).status()).as("a round opens with the review state, never by hand").isEqualTo(405);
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
     * Returns a path under the project's proposals.
     *
     * @param rest the rest of the path
     * @return the path
     */
    @NotNull
    private String proposal(@NotNull final String rest) {
        return "/api/v1/projects/" + this.key + "/proposals" + rest;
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
