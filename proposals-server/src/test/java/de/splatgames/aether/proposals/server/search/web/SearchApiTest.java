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


package de.splatgames.aether.proposals.server.search.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.search.index.SearchIndex;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
 * Checks the search over a project's proposals through the API: numbers first, words with snippets, filters, who may
 * search what, and that every write the search depends on is found by the next search.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SearchApiTest {

    /**
     * The owner of the projects, who writes the proposals.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * Someone who reads public projects only.
     */
    private static final UUID STRANGER = UUID.randomUUID();

    /**
     * The port of the test server.
     */
    @LocalServerPort
    private int port;

    /**
     * Keeps the search rows.
     */
    @Autowired
    private SearchIndex index;

    /**
     * Reaches the database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Talks to the server.
     */
    private ApiClient api;

    /**
     * The public project's key.
     */
    private String key;

    /**
     * Creates a public project for the test.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void project() throws IOException {
        this.api = new ApiClient(this.port);
        this.key = this.createProject("public");
    }

    @Test
    @DisplayName("a number lists that proposal first and then the numbers starting with it, in any spelling")
    void numberFirst() throws IOException {
        for (int index = 1; index <= 12; index++) {
            this.create("Proposal " + index);
        }
        final JsonNode bare = this.search(OWNER, "1");
        assertThat(numbers(bare)).containsExactly(1, 10, 11, 12);
        assertThat(bare.path("items").get(0).path("match").asString()).isEqualTo("number");
        assertThat(bare.path("items").get(1).path("match").asString()).isEqualTo("number-prefix");
        assertThat(bare.path("items").get(0).path("displayNumber").asString()).isEqualTo("FND-001");
        assertThat(numbers(this.search(OWNER, "FND-0012")).getFirst()).isEqualTo(12);
        assertThat(numbers(this.search(OWNER, "#11")).getFirst()).isEqualTo(11);
        assertThat(numbers(this.search(OWNER, "13"))).isEmpty();
    }

    @Test
    @DisplayName("words match word starts in title and text, phrases need their order, a minus leaves out")
    void words() throws IOException {
        this.write(this.create("Pattern matching"), "Matches <b>tags</b> with the pattern engine.", "1.0");
        this.write(this.create("Section names"), "Relative section names inside the engine.", "2.0");
        this.create("Unrelated");

        final JsonNode prefix = this.search(OWNER, "patt");
        assertThat(numbers(prefix)).containsExactly(1);
        final JsonNode hit = prefix.path("items").get(0);
        assertThat(hit.path("titleMarks").size()).isEqualTo(1);
        final JsonNode text = this.search(OWNER, "tags");
        final JsonNode snippet = text.path("items").get(0).path("snippet");
        assertThat(snippet.path("html").asString()).contains("&lt;b&gt;<mark>tags</mark>&lt;/b&gt;")
                .doesNotContain("<b>");
        final JsonNode mark = snippet.path("marks").get(0);
        assertThat(snippet.path("text").asString().substring(mark.path("start").asInt(), mark.path("end").asInt()))
                .isEqualTo("tags");

        assertThat(numbers(this.search(OWNER, "engine"))).containsExactlyInAnyOrder(1, 2);
        assertThat(numbers(this.search(OWNER, "engine -pattern"))).containsExactly(2);
        assertThat(numbers(this.search(OWNER, "\"section names\""))).containsExactly(2);
        assertThat(numbers(this.search(OWNER, "\"names section\""))).isEmpty();
        assertThat(numbers(this.search(OWNER, "target:2.0"))).containsExactly(2);
        assertThat(numbers(this.search(OWNER, "secton"))).as("a typo in a title word still finds it")
                .containsExactly(2);
    }

    @Test
    @DisplayName("filters of one key match any value, of different keys all, and the search tells how it understood")
    void filters() throws IOException {
        final int draft = this.create("Still a draft");
        final int review = this.create("In review");
        this.write(review, "Ready.", "1.0");
        this.publish(review, 2);
        this.state(review, "draft", "review", null);
        final int gone = this.create("Dropped");
        this.withdraw(gone);

        assertThat(numbers(this.search(OWNER, "is:review"))).containsExactly(review);
        assertThat(numbers(this.search(OWNER, "is:Review"))).containsExactly(review);
        assertThat(numbers(this.search(OWNER, "is:decided"))).containsExactly(gone);
        assertThat(numbers(this.search(OWNER, "is:open sort:number"))).containsExactly(draft, review);
        assertThat(numbers(this.search(OWNER, "is:draft is:review sort:number"))).containsExactly(draft, review);
        assertThat(numbers(this.search(OWNER, "-is:draft sort:number"))).containsExactly(review, gone);
        assertThat(numbers(this.search(OWNER, "by:me sort:number"))).containsExactly(draft, review, gone);
        assertThat(numbers(this.search(STRANGER, "by:me"))).isEmpty();
        assertThat(numbers(this.search(OWNER, "number:2..3 sort:number"))).containsExactly(review, gone);
        assertThat(numbers(this.search(OWNER, "decided:2020..2999"))).containsExactly(gone);

        final JsonNode understood = this.search(OWNER, "is:review -draft").path("understood");
        assertThat(understood.get(0).path("kind").asString()).isEqualTo("filter");
        assertThat(understood.get(0).path("key").asString()).isEqualTo("is");
        assertThat(understood.get(1).path("negated").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("an unknown key, an unknown state and a bad range are refused with the key and where it stands")
    void refused() throws IOException {
        final Reply unknown = this.raw(OWNER, "status:open");
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(unknown.problem()).isEqualTo("query-invalid");
        assertThat(unknown.body().path("key").asString()).isEqualTo("status");
        assertThat(unknown.body().path("reason").asString()).isEqualTo("unknown-key");
        assertThat(unknown.body().path("start").asInt()).isZero();
        final Reply state = this.raw(OWNER, "pattern is:bogus");
        assertThat(state.status()).isEqualTo(400);
        assertThat(state.body().path("start").asInt()).isEqualTo(8);
        assertThat(this.raw(OWNER, "number:9..2").status()).isEqualTo(400);
        assertThat(this.raw(null, "by:me").status()).as("a signed-out reader has no me").isEqualTo(400);
        assertThat(this.api.send("GET", this.base() + "?q=&limit=0", OWNER, null).status()).isEqualTo(422);
        assertThat(this.api.send("GET", this.base() + "?q=&cursor=x", OWNER, null).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("a private project's proposals are found by its members only; others get the same 404 as for none")
    void privateProject() throws IOException {
        final String hidden = this.createProject("private");
        assertThat(this.api.send("POST", "/api/v1/projects/" + hidden + "/proposals", OWNER,
                Map.of("title", "Secret plan")).status()).isEqualTo(201);
        assertThat(numbers(this.api.send("GET", "/api/v1/projects/" + hidden + "/proposals/search?q=secret", OWNER,
                null).body())).containsExactly(1);
        final Reply stranger = this.api.send("GET", "/api/v1/projects/" + hidden + "/proposals/search?q=secret",
                STRANGER, null);
        final Reply missing = this.api.send("GET", "/api/v1/projects/nothing-here/proposals/search?q=secret",
                STRANGER, null);
        assertThat(stranger.status()).isEqualTo(404);
        assertThat(missing.status()).isEqualTo(404);
        assertThat(stranger.body().path("type")).isEqualTo(missing.body().path("type"));
        assertThat(stranger.body().path("detail").asString()).doesNotContain("private").doesNotContain("member");
        assertThat(this.api.send("GET", "/api/v1/projects/" + hidden + "/proposals/search/counts?q=", null, null)
                .status()).isEqualTo(404);
    }

    @Test
    @DisplayName("every write is found by the next search: draft, version, rename, state and a very long text")
    void indexFollowsWrites() throws IOException {
        final int number = this.create("Original title");
        assertThat(numbers(this.search(OWNER, "original"))).containsExactly(number);
        this.write(number, "Mentions zeppelins.", null);
        assertThat(numbers(this.search(OWNER, "zeppelins"))).as("a draft is searchable before its first version")
                .containsExactly(number);
        this.publish(number, 2);
        assertThat(numbers(this.search(OWNER, "zeppelins"))).containsExactly(number);
        final Reply renamed = this.api.send("PUT", this.proposals() + "/" + number + "/draft", OWNER, Map.of(
                "draftVersion", 2, "templateVersion", 1, "title", "Renamed title", "fields", Map.of(),
                "sections", Map.of("summary", "Mentions balloons.", "motivation", "Needed.", "design", "As written.")));
        assertThat(renamed.status()).as(renamed.body().toString()).isEqualTo(200);
        assertThat(numbers(this.search(OWNER, "zeppelins"))).as("the published version stays what is searched")
                .containsExactly(number);
        assertThat(numbers(this.search(OWNER, "renamed"))).as("the shown title is the published one").isEmpty();
        this.publish(number, 3);
        assertThat(numbers(this.search(OWNER, "renamed"))).containsExactly(number);
        assertThat(numbers(this.search(OWNER, "balloons"))).containsExactly(number);
        assertThat(numbers(this.search(OWNER, "zeppelins"))).isEmpty();
        this.state(number, "draft", "review", null);
        assertThat(numbers(this.search(OWNER, "is:review"))).containsExactly(number);

        final int big = this.create("Huge");
        final String filler = "filler words again and again. ".repeat(6_000);
        final String text = "Starts with quokkas. " + filler;
        final Reply saved = this.api.send("PUT", this.proposals() + "/" + big + "/draft", OWNER, Map.of(
                "draftVersion", 1, "templateVersion", 1, "title", "Huge", "fields", Map.of(),
                "sections", Map.of("summary", text, "motivation", filler, "design", filler)));
        assertThat(saved.status()).as(saved.body().toString()).isEqualTo(200);
        assertThat(numbers(this.search(OWNER, "quokkas"))).as("a text over the index cap is still saved and found")
                .containsExactly(big);
        final Reply draft = this.api.send("GET", this.proposals() + "/" + big + "/draft", OWNER, null);
        assertThat(draft.body().path("sections").path("summary").asString()).isEqualTo(text);
    }

    @Test
    @DisplayName("a search by decision year lists the latest decision first unless it asks for another order")
    void decidedNewestFirst() throws IOException {
        final int first = this.create("Dropped first");
        this.withdraw(first);
        final int second = this.create("Dropped second");
        this.withdraw(second);
        assertThat(numbers(this.search(OWNER, "decided:2020..2999"))).containsExactly(second, first);
        assertThat(numbers(this.search(OWNER, "decided:2020..2999 sort:number"))).containsExactly(first, second);
    }

    @Test
    @DisplayName("proposals stored before the search existed are found after the next start writes their rows")
    void backfill() throws IOException {
        final int number = this.create("Stored before");
        this.database.sql("DELETE FROM proposal_search WHERE project_id = (SELECT id FROM project WHERE key = ?)")
                .param(this.key).update();
        assertThat(numbers(this.search(OWNER, "stored"))).isEmpty();
        assertThat(this.index.backfill()).isGreaterThanOrEqualTo(1);
        assertThat(numbers(this.search(OWNER, "stored"))).containsExactly(number);
    }

    @Test
    @DisplayName("counts answer each search, and a refused one says why without failing the others")
    void counts() throws IOException {
        this.create("One");
        final int two = this.create("Two");
        this.withdraw(two);
        final Reply counts = this.api.send("GET", this.base() + "/counts?q=&q=is:decided&q=foo:bar", OWNER, null);
        assertThat(counts.status()).isEqualTo(200);
        assertThat(counts.body().get(0).path("count").asInt()).isEqualTo(2);
        assertThat(counts.body().get(1).path("count").asInt()).isEqualTo(1);
        assertThat(counts.body().get(2).path("count").isNull()).isTrue();
        assertThat(counts.body().get(2).path("error").asString()).contains("foo");
    }

    @Test
    @DisplayName("each result tells how its discussion stands, without hidden posts and with what is new for the "
            + "reader")
    void talk() throws IOException {
        final int quiet = this.create("Quiet");
        this.publish(quiet, 1);
        final int busy = this.create("Busy");
        this.write(busy, "Talked about.", null);
        this.publish(busy, 2);
        this.state(busy, "draft", "review", null);
        final int discussion = this.api.send("GET", this.proposals() + "/" + busy + "/discussion", STRANGER, null)
                .body().path("number").asInt();
        final String posts = "/api/v1/projects/" + this.key + "/discussions/" + discussion + "/posts";
        assertThat(this.api.send("POST", posts, STRANGER, Map.of("body", "Why?", "concern", true)).status())
                .isEqualTo(201);
        assertThat(this.api.send("POST", posts, OWNER, Map.of("body", "Because.")).status()).isEqualTo(201);
        assertThat(this.api.send("POST", posts, OWNER, Map.of("body", "Spam.")).status()).isEqualTo(201);
        assertThat(this.api.send("POST", posts + "/3/hide", OWNER, Map.of("reason", "Off topic.")).status())
                .isEqualTo(200);

        final JsonNode stranger = talkOf(this.search(STRANGER, "sort:number"), busy);
        assertThat(stranger.path("posts").asInt()).isEqualTo(2);
        assertThat(stranger.path("openConcerns").asInt()).isEqualTo(1);
        assertThat(stranger.path("unread").asInt()).as("the owner's visible answer is new").isEqualTo(1);
        assertThat(talkOf(this.search(OWNER, "sort:number"), busy).path("unread").asInt())
                .as("the stranger's question is new for the owner").isEqualTo(1);
        assertThat(talkOf(this.search(null, "sort:number"), busy).path("unread").isNull()).isTrue();

        assertThat(this.api.send("PUT", "/api/v1/projects/" + this.key + "/discussions/" + discussion + "/read",
                STRANGER, Map.of("upTo", 2)).status()).isEqualTo(200);
        assertThat(talkOf(this.search(STRANGER, "sort:number"), busy).path("unread").asInt()).isZero();

        final JsonNode none = talkOf(this.search(STRANGER, "sort:number"), quiet);
        assertThat(none.path("posts").asInt()).isZero();
        assertThat(none.path("openConcerns").asInt()).isZero();
        assertThat(none.path("unread").asInt()).isZero();
    }

    @Test
    @DisplayName("pages follow each other without gaps or repeats")
    void paging() throws IOException {
        for (int index = 1; index <= 7; index++) {
            this.create("Page " + index);
        }
        final List<Integer> seen = new ArrayList<>();
        String cursor = null;
        do {
            final JsonNode page = this.api.send("GET", this.base() + "?q=sort:number&limit=3"
                    + (cursor == null ? "" : "&cursor=" + cursor), OWNER, null).body();
            assertThat(page.path("total").asInt()).isEqualTo(7);
            seen.addAll(numbers(page));
            cursor = page.path("nextCursor").isNull() || page.path("nextCursor").isMissingNode() ? null
                    : page.path("nextCursor").asString();
        } while (cursor != null);
        assertThat(seen).containsExactly(1, 2, 3, 4, 5, 6, 7);
    }

    /**
     * Creates a project.
     *
     * @param visibility public or private
     * @return the key
     * @throws IOException if the request fails
     */
    @NotNull
    private String createProject(@NotNull final String visibility) throws IOException {
        final String created = ProposalRig.uniqueKey("find");
        final Reply reply = this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key", created, "name", "Find",
                "visibility", visibility, "numberPrefix", "FND", "numberWidth", 3, "preset", "simple"));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(201);
        return created;
    }

    /**
     * Creates a proposal.
     *
     * @param title the title
     * @return its number
     * @throws IOException if the request fails
     */
    private int create(@NotNull final String title) throws IOException {
        final Reply reply = this.api.send("POST", this.proposals(), OWNER, Map.of("title", title));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(201);
        return reply.body().path("proposal").path("number").asInt();
    }

    /**
     * Saves the first draft after creation.
     *
     * @param number  the proposal
     * @param summary the summary
     * @param target  the target field, or {@code null}
     * @throws IOException if the request fails
     */
    private void write(final int number, @NotNull final String summary, @Nullable final String target)
            throws IOException {
        final JsonNode current = this.api.send("GET", this.proposals() + "/" + number + "/draft", OWNER, null)
                .body();
        final Reply reply = this.api.send("PUT", this.proposals() + "/" + number + "/draft", OWNER, Map.of(
                "draftVersion", 1, "templateVersion", 1, "title", current.path("title").asString(),
                "fields", target == null ? Map.of() : Map.of("target", target),
                "sections", Map.of("summary", summary, "motivation", "Needed.", "design", "As written.")));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
    }

    /**
     * Publishes the draft.
     *
     * @param number       the proposal
     * @param draftVersion the draft version seen
     * @throws IOException if the request fails
     */
    private void publish(final int number, final int draftVersion) throws IOException {
        final Reply reply = this.api.send("POST", this.proposals() + "/" + number + "/revisions", OWNER,
                Map.of("draftVersion", draftVersion, "message", "Version"));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(201);
    }

    /**
     * Publishes a first version and withdraws the proposal by a decision.
     *
     * @param number the proposal, with its draft never saved
     * @throws IOException if a request fails
     */
    private void withdraw(final int number) throws IOException {
        this.write(number, "Short-lived.", null);
        this.publish(number, 2);
        final Reply reply = this.api.send("POST", this.proposals() + "/" + number + "/decisions", OWNER,
                Map.of("from", "draft", "to", "withdrawn", "revision", 1, "reason", "Not needed."));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(201);
    }

    /**
     * Moves a proposal.
     *
     * @param number the proposal
     * @param from   the state it is in
     * @param to     the state it moves to
     * @param reason the reason, or {@code null}
     * @throws IOException if the request fails
     */
    private void state(final int number, @NotNull final String from, @NotNull final String to,
                       @Nullable final String reason) throws IOException {
        final Reply reply = this.api.send("POST", this.proposals() + "/" + number + "/state", OWNER,
                reason == null ? Map.of("from", from, "to", to) : Map.of("from", from, "to", to, "reason", reason));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(200);
    }

    /**
     * Searches and expects success.
     *
     * @param person who searches, or {@code null} for nobody
     * @param query  the search
     * @return the page
     * @throws IOException if the request fails
     */
    @NotNull
    private JsonNode search(@Nullable final UUID person, @NotNull final String query) throws IOException {
        final Reply reply = this.raw(person, query);
        assertThat(reply.status()).as(query + ": " + reply.body()).isEqualTo(200);
        return reply.body();
    }

    /**
     * Searches.
     *
     * @param person who searches, or {@code null} for nobody
     * @param query  the search
     * @return the response
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply raw(@Nullable final UUID person, @NotNull final String query) throws IOException {
        return this.api.send("GET", this.base() + "?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8), person,
                null);
    }

    /**
     * Returns how the discussion of one result on a page stands.
     *
     * @param page   the page
     * @param number the proposal
     * @return its discussion state
     * @throws AssertionError if the page does not hold it
     */
    @NotNull
    private static JsonNode talkOf(@NotNull final JsonNode page, final int number) {
        for (final JsonNode item : page.path("items")) {
            if (item.path("number").asInt() == number) {
                return item.path("talk");
            }
        }
        throw new AssertionError("No result " + number + " in " + page);
    }

    /**
     * Returns the numbers on a page, in order.
     *
     * @param page the page
     * @return the numbers
     */
    @NotNull
    private static List<Integer> numbers(@NotNull final JsonNode page) {
        final List<Integer> numbers = new ArrayList<>();
        page.path("items").forEach(item -> numbers.add(item.path("number").asInt()));
        return numbers;
    }

    /**
     * Returns the proposals path.
     *
     * @return the path
     */
    @NotNull
    private String proposals() {
        return "/api/v1/projects/" + this.key + "/proposals";
    }

    /**
     * Returns the search path.
     *
     * @return the path
     */
    @NotNull
    private String base() {
        return this.proposals() + "/search";
    }
}
