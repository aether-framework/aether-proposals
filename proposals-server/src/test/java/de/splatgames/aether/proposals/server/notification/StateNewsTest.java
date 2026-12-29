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

package de.splatgames.aether.proposals.server.notification;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.notification.delivery.NotificationWorker;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * News without a post reaches the people it concerns: a move tells the authors who made it and why, and the people
 * who act in the new state that it waits for them; a granted ask tells the asker; an answered concern tells the
 * person who raised it; a new member hears who added them. Every kind keeps an inbox entry of its own, so a later
 * event never takes the wording or the actor of another, and a request entry settles once its ask is closed.
 *
 * <p>The number of seeds of the random sequences comes from {@code proposals.seeds}: a number, or {@code all} for
 * {@value #ALL_SEEDS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class StateNewsTest {

    /**
     * How many seeds run by default.
     */
    private static final int DEFAULT_SEEDS = 2;

    /**
     * How many seeds run with {@code all}.
     */
    private static final int ALL_SEEDS = 20;

    /**
     * The steps of one random sequence.
     */
    private static final int STEPS = 14;

    /**
     * The name of the first stage of the staged preset.
     */
    private static final String IDEA = "Stage 0: Idea";

    /**
     * The name of the second stage of the staged preset.
     */
    private static final String PROPOSAL = "Stage 1: Proposal";

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * The account rows.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * The notification worker, drained after every change.
     */
    @Autowired
    private NotificationWorker worker;

    /**
     * The rig.
     */
    private NotificationRig rig;

    /**
     * The owner of the staged project.
     */
    private UUID owner;

    /**
     * The decider of the staged project.
     */
    private UUID decider;

    /**
     * The author of the proposal.
     */
    private UUID author;

    /**
     * A reader who holds no role and raises concerns.
     */
    private UUID reader;

    /**
     * The staged project: deciders advance a proposal, its authors ask them to.
     */
    private String project;

    /**
     * The discussion number of the proposal.
     */
    private int discussion;

    /**
     * Returns the seeds to run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    /**
     * Creates the people, the staged project and a published proposal of the author in its first stage.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void staged() throws IOException {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
        this.owner = this.rig.person();
        this.decider = this.rig.person();
        this.author = this.rig.person();
        this.reader = this.rig.person();
        this.project = ProposalRig.uniqueKey("news");
        this.rig.expect(201, "POST", "/api/v1/projects", this.owner, Map.of("key", this.project, "name", "News",
                "visibility", "public", "numberPrefix", "S", "numberWidth", 3, "preset", "staged"));
        this.rig.expect(200, "PUT", "/api/v1/projects/" + this.project + "/deciders", this.owner,
                Map.of("deciders", List.of(this.decider)));
        final String base = "/api/v1/projects/" + this.project + "/proposals";
        this.rig.expect(201, "POST", base, this.author, Map.of("title", "Pattern matching"));
        this.rig.expect(200, "PUT", base + "/1/draft", this.author, Map.of("draftVersion", 1, "templateVersion", 1,
                "title", "Pattern matching", "fields", Map.of("champion", this.author.toString()), "sections",
                Map.of("problem", "Casts everywhere.", "sketch", "A match expression.")));
        this.rig.expect(201, "POST", base + "/1/revisions", this.author, Map.of("draftVersion", 2, "message", ""));
        this.discussion = this.database.sql("SELECT d.number FROM discussion d JOIN proposal p ON p.id = "
                        + "d.proposal_id JOIN project j ON j.id = p.project_id WHERE j.key = ? AND p.number = 1")
                .param(this.project).query(Integer.class).single();
    }

    /**
     * Returns a person's entry of one reason for the proposal, if there is one.
     *
     * @param person the person
     * @param reason the reason
     * @return the entry, or {@code null}
     * @throws IOException if the request fails
     */
    @Nullable
    private JsonNode entry(@NotNull final UUID person, @NotNull final String reason) throws IOException {
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("project").asString().equals(this.project)
                    && entry.path("reason").asString().equals(reason)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Returns a person's entries for the proposal, by the slot they fill: posts, request, declined, moved or
     * answered.
     *
     * @param person the person
     * @return the entries by slot
     * @throws IOException if the request fails
     */
    @NotNull
    private Map<String, JsonNode> slots(@NotNull final UUID person) throws IOException {
        final Map<String, JsonNode> slots = new HashMap<>();
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (!entry.path("project").asString().equals(this.project)) {
                continue;
            }
            final String slot = switch (entry.path("reason").asString()) {
                case "request", "declined", "answered" -> entry.path("reason").asString();
                case "moved", "granted" -> "moved";
                case "member" -> "member";
                default -> "posts";
            };
            assertThat(slots.put(slot, entry)).as("one entry per slot, %s", slot).isNull();
        }
        return slots;
    }

    /**
     * Moves the proposal as the decider.
     *
     * @param from   the state seen
     * @param to     the target
     * @param reason why, empty for none
     * @throws IOException if the request fails
     */
    private void move(@NotNull final String from, @NotNull final String to, @NotNull final String reason)
            throws IOException {
        this.rig.expect(200, "POST", "/api/v1/projects/" + this.project + "/proposals/1/state", this.decider,
                Map.of("from", from, "to", to, "reason", reason));
    }

    /**
     * Writes a post in the proposal's discussion.
     *
     * @param person  the writer
     * @param body    the text
     * @param concern whether it raises a concern
     * @return the post's sequence number
     * @throws IOException if the request fails
     */
    private int post(@NotNull final UUID person, @NotNull final String body, final boolean concern)
            throws IOException {
        return this.rig.expect(201, "POST", "/api/v1/projects/" + this.project + "/discussions/" + this.discussion
                + "/posts", person, Map.of("body", body, "concern", concern)).path("seq").asInt();
    }

    @Test
    @DisplayName("a concern after an unread decline keeps its own entry, actor and words; the request settles "
            + "when the ask is granted")
    void concernNeverTakesTheDeclinesWording() throws IOException {
        final String asks = "/api/v1/projects/" + this.project + "/proposals/1/asks";
        this.rig.expect(201, "POST", asks, this.author, Map.of("from", "stage-0", "to", "stage-1", "reason",
                "Ready for a first look."));
        this.rig.expect(201, "POST", asks + "/declines", this.decider, Map.of("to", "stage-1", "reason",
                "The sketch needs an example."));
        this.rig.expect(201, "POST", asks, this.author, Map.of("from", "stage-0", "to", "stage-1", "reason",
                "Example added."));
        final JsonNode asked = this.entry(this.decider, "request");
        assertThat(asked).isNotNull();
        assertThat(asked.path("unread").asBoolean()).isTrue();
        assertThat(asked.path("to").asString()).isEqualTo(PROPOSAL);
        assertThat(asked.path("excerpt").asString()).isEqualTo("Example added.");

        this.move("stage-0", "stage-1", "The example settles it.");
        this.post(this.reader, "What happens to **flipped** tiles?", true);

        final Map<String, JsonNode> lea = this.slots(this.author);
        assertThat(lea.get("posts").path("reason").asString()).isEqualTo("concern");
        assertThat(lea.get("posts").path("lastActor").asString()).isEqualTo(this.reader.toString());
        assertThat(lea.get("posts").path("excerpt").asString()).startsWith("What happens to");
        assertThat(lea.get("declined").path("lastActor").asString()).isEqualTo(this.decider.toString());
        assertThat(lea.get("declined").path("excerpt").asString()).isEqualTo("The sketch needs an example.");
        assertThat(lea.get("declined").path("to").asString()).isEqualTo(PROPOSAL);
        assertThat(lea.get("moved").path("reason").asString()).isEqualTo("granted");
        assertThat(lea.get("moved").path("excerpt").asString()).isEqualTo("The example settles it.");
        assertThat(lea.get("moved").path("lastActor").asString()).isEqualTo(this.decider.toString());
        assertThat(lea).doesNotContainKey("request");
        for (final UUID asker : List.of(this.decider, this.owner)) {
            final JsonNode request = this.entry(asker, "request");
            assertThat(request).as("request of %s", asker).isNotNull();
            assertThat(request.path("unread").asBoolean()).as("the closed ask is settled").isFalse();
            assertThat(request.path("lastActor").asString()).isEqualTo(this.author.toString());
        }
    }

    @Test
    @DisplayName("a move tells the authors who made it, to which state and why, in the inbox and by mail")
    void moveTellsTheAuthorWhoAndWhy() throws IOException {
        this.move("stage-0", "stage-1", "A first look.");
        this.move("stage-1", "stage-0", "Say what happens to flipped tiles.");

        final JsonNode moved = this.entry(this.author, "moved");
        assertThat(moved).isNotNull();
        assertThat(moved.path("unread").asBoolean()).isTrue();
        assertThat(moved.path("lastActor").asString()).isEqualTo(this.decider.toString());
        assertThat(moved.path("from").asString()).isEqualTo(PROPOSAL);
        assertThat(moved.path("to").asString()).isEqualTo(IDEA);
        assertThat(moved.path("excerpt").asString()).isEqualTo("Say what happens to flipped tiles.");
        assertThat(moved.path("posts").asInt()).as("a move is no post").isZero();
        assertThat(moved.path("link").asString()).isEqualTo("/p/" + this.project + "/1");
        assertThat(this.rig.mails(this.rig.email(this.author), "notification.moved")).isEqualTo(2);
        assertThat(this.entry(this.decider, "moved")).as("the mover is not told").isNull();
        assertThat(this.entry(this.reader, "moved")).as("a bystander is not told").isNull();
    }

    @Test
    @DisplayName("a move into review tells the deciders that it waits for them; the author who moved is not told")
    void moveIntoReviewTellsTheDeciders() throws IOException {
        final UUID owner = this.rig.person();
        final UUID writer = this.rig.person();
        final String simple = this.rig.project(owner, "public");
        this.rig.review(simple, writer, "Sprite batching");

        JsonNode waiting = null;
        final List<String> reasons = new ArrayList<>();
        for (final JsonNode entry : this.rig.inbox(owner)) {
            if (entry.path("project").asString().equals(simple)) {
                reasons.add(entry.path("reason").asString());
                if ("moved".equals(entry.path("reason").asString())) {
                    waiting = entry;
                }
            }
        }
        assertThat(reasons).as("the owner watches the project: the first version, then the move")
                .containsExactlyInAnyOrder("version", "moved");
        assertThat(waiting).as("the owner decides and is told").isNotNull();
        assertThat(waiting.path("lastActor").asString()).isEqualTo(writer.toString());
        assertThat(waiting.path("from").asString()).isEqualTo("Draft");
        assertThat(waiting.path("to").asString()).isEqualTo("Review");
        assertThat(this.rig.mails(this.rig.email(owner), "notification.moved")).isEqualTo(1);
        for (final JsonNode entry : this.rig.inbox(writer)) {
            assertThat(entry.path("project").asString()).isNotEqualTo(simple);
        }
    }

    @Test
    @DisplayName("an answered concern tells the person who raised it, with the note, the version and the post")
    void answerTellsTheRaiser() throws IOException {
        final int concern = this.post(this.reader, "Casts are fine.", true);
        this.rig.expect(200, "POST", "/api/v1/projects/" + this.project + "/discussions/" + this.discussion
                + "/posts/" + concern + "/addressed", this.author, Map.of("revision", 1, "note",
                "The sketch shows why."));

        final JsonNode answered = this.entry(this.reader, "answered");
        assertThat(answered).isNotNull();
        assertThat(answered.path("lastActor").asString()).isEqualTo(this.author.toString());
        assertThat(answered.path("version").asInt()).isEqualTo(1);
        assertThat(answered.path("concern").asBoolean()).isTrue();
        assertThat(answered.path("excerpt").asString()).isEqualTo("The sketch shows why.");
        assertThat(answered.path("link").asString()).isEqualTo("/p/" + this.project + "/1#post-" + concern);
        assertThat(this.rig.mails(this.rig.email(this.reader), "notification.answered")).isEqualTo(1);
        assertThat(this.entry(this.author, "answered")).as("the answerer is not told").isNull();
    }

    @Test
    @DisplayName("a new member hears who added them and as what; a change of role rewrites that line, unread again, "
            + "with the old and the new role")
    void memberHearsWhoAddedThem() throws IOException {
        final String members = "/api/v1/projects/" + this.project + "/members";
        this.rig.expect(201, "POST", members, this.owner, Map.of("login", this.rig.username(this.reader), "role",
                "member"));
        assertThat(this.memberLines(this.reader)).singleElement().satisfies(line -> {
            assertThat(line.path("reason").asString()).isEqualTo("member");
            assertThat(line.path("to").asString()).isEqualTo("member");
            assertThat(line.path("from").isNull()).as("a new membership names no earlier role").isTrue();
        });
        final UUID id = UUID.fromString(this.memberLines(this.reader).getFirst().path("id").asString());
        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + id + "/read", this.reader, null);

        this.rig.expect(200, "PUT", members + "/" + this.reader, this.owner, Map.of("role", "reader"));

        assertThat(this.memberLines(this.reader)).singleElement().satisfies(line -> {
            assertThat(line.path("reason").asString()).isEqualTo("member");
            assertThat(line.path("lastActor").asString()).isEqualTo(this.owner.toString());
            assertThat(line.path("from").asString()).isEqualTo("member");
            assertThat(line.path("to").asString()).isEqualTo("reader");
            assertThat(line.path("unread").asBoolean()).as("the change is news").isTrue();
            assertThat(line.path("link").asString()).isEqualTo("/p/" + this.project);
        });
        assertThat(this.rig.mails(this.rig.email(this.reader), "notification.member")).isZero();
    }

    @Test
    @DisplayName("opening the project settles the line that says one was added to it, and nothing else")
    void openingTheProjectSettlesTheMembership() throws IOException {
        this.rig.expect(201, "POST", "/api/v1/projects/" + this.project + "/members", this.owner,
                Map.of("login", this.rig.username(this.reader), "role", "member"));
        final int unreadBefore = this.rig.unread(this.reader);
        assertThat(this.memberLines(this.reader)).singleElement()
                .satisfies(line -> assertThat(line.path("unread").asBoolean()).isTrue());

        this.rig.expect(200, "GET", "/api/v1/projects/" + this.project, this.reader, null);

        assertThat(this.memberLines(this.reader)).singleElement()
                .satisfies(line -> assertThat(line.path("unread").asBoolean()).isFalse());
        assertThat(this.rig.unread(this.reader)).isEqualTo(unreadBefore - 1);
        this.rig.expect(200, "GET", "/api/v1/projects/" + this.project, this.owner, null);
        assertThat(this.rig.unread(this.reader)).as("only the person's own opening counts")
                .isEqualTo(unreadBefore - 1);
    }

    /**
     * Returns the person's membership lines for the project.
     *
     * @param person the person
     * @return the lines
     * @throws IOException if the request fails
     */
    @NotNull
    private List<JsonNode> memberLines(@NotNull final UUID person) throws IOException {
        final List<JsonNode> lines = new ArrayList<>();
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("project").asString().equals(this.project)
                    && entry.path("reason").asString().equals("member")) {
                lines.add(entry);
            }
        }
        return lines;
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random asks, declines, moves and posts: every entry names the last actor of its own kind, and a "
            + "request is unread exactly while its ask is open")
    void randomSequences(final long seed) throws IOException {
        final Random random = new Random(seed);
        final String asks = "/api/v1/projects/" + this.project + "/proposals/1/asks";
        final Map<String, UUID> actors = new HashMap<>();
        final Map<String, String> targets = new HashMap<>();
        String state = "stage-0";
        boolean open = false;
        String postsReason = null;
        for (int step = 0; step < STEPS; step++) {
            final String context = "seed " + seed + " step " + step;
            final int pick = random.nextInt(5);
            if (pick == 0 && state.equals("stage-0") && !open) {
                this.rig.expect(201, "POST", asks, this.author, Map.of("from", "stage-0", "to", "stage-1",
                        "reason", "Ask " + step));
                open = true;
            } else if (pick == 1 && open) {
                this.rig.expect(201, "POST", asks + "/declines", this.decider, Map.of("to", "stage-1", "reason",
                        "No " + step));
                open = false;
                actors.put("declined", this.decider);
                targets.put("declined", PROPOSAL);
            } else if (pick == 2) {
                if (state.equals("stage-0")) {
                    this.move("stage-0", "stage-1", "Up " + step);
                    state = "stage-1";
                    targets.put("moved", PROPOSAL);
                    open = false;
                } else {
                    this.move("stage-1", "stage-0", "Back " + step);
                    state = "stage-0";
                    targets.put("moved", IDEA);
                }
                actors.put("moved", this.decider);
            } else {
                final UUID writer = random.nextBoolean() ? this.reader : this.owner;
                final boolean concern = random.nextInt(3) == 0;
                this.post(writer, "Post " + step, concern);
                // The posts entry speaks for its strongest reason: a plain post never takes over a concern.
                if (concern || !"concern".equals(postsReason)) {
                    postsReason = concern ? "concern" : "activity";
                    actors.put("posts", writer);
                }
            }

            final Map<String, JsonNode> lea = this.slots(this.author);
            assertThat(lea).as(context).doesNotContainKey("request");
            for (final Map.Entry<String, JsonNode> slot : lea.entrySet()) {
                assertThat(slot.getValue().path("lastActor").asString()).as("%s, %s", context, slot.getKey())
                        .isEqualTo(String.valueOf(actors.get(slot.getKey())));
                if (targets.containsKey(slot.getKey())) {
                    assertThat(slot.getValue().path("to").asString()).as("%s, %s", context, slot.getKey())
                            .isEqualTo(targets.get(slot.getKey()));
                }
            }
            assertThat(lea.keySet()).as(context).containsExactlyInAnyOrderElementsOf(actors.keySet());
            if (postsReason != null) {
                assertThat(lea.get("posts").path("reason").asString()).as(context).isEqualTo(postsReason);
            }
            final JsonNode request = this.slots(this.decider).get("request");
            assertThat(request != null && request.path("unread").asBoolean()).as("%s, open request", context)
                    .isEqualTo(open);
        }
    }
}
