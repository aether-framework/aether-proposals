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
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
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
 * Tests that a newly published version reaches everyone who holds a position on the proposal and its followers,
 * once each, with its number and note; that taking a position follows the proposal without ever lifting a mute; and
 * that the version a person has seen only moves forward.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class VersionNewsTest {

    /**
     * The seeds of a normal run.
     */
    private static final int DEFAULT_SEEDS = 2;

    /**
     * The seeds of the long run.
     */
    private static final int ALL_SEEDS = 20;

    /**
     * The stances a person may take.
     */
    @NotNull
    private static final List<String> STANCES = List.of("support", "concern", "objection");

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
     * Reads the database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Delivers the notifications.
     */
    @Autowired
    private NotificationWorker worker;

    /**
     * Drives the server.
     */
    private NotificationRig rig;

    /**
     * The project's owner.
     */
    private UUID owner;

    /**
     * The proposal's author, who publishes the versions.
     */
    private UUID writer;

    /**
     * The project key.
     */
    private String project;

    /**
     * The proposal's number.
     */
    private int number;

    /**
     * The draft save count the next save expects.
     */
    private int draft;

    /**
     * Creates a project with a proposal in review at version 1.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void staged() throws IOException {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
        this.owner = this.rig.person();
        this.writer = this.rig.person();
        this.project = this.rig.project(this.owner, "public");
        this.number = this.rig.review(this.project, this.writer, "Smooth pans");
        this.draft = 2;
    }

    /**
     * Returns the seeds of the run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    /**
     * Checks that n people holding positions plus the followers, minus the ones who muted the proposal, get exactly
     * one entry for a new version, and nobody else of them does.
     *
     * @param seed the seed
     * @throws IOException if a request fails
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("holders plus followers minus the muted get exactly one entry for a new version")
    void everyHolderAndFollowerIsToldOnce(final long seed) throws IOException {
        final Random random = new Random(seed);
        final List<UUID> people = new ArrayList<>();
        final Set<UUID> expected = new HashSet<>();
        final List<String> steps = new ArrayList<>();
        for (int index = 3 + random.nextInt(6); index > 0; index--) {
            final UUID person = this.rig.person();
            people.add(person);
            final boolean holds = random.nextBoolean();
            // A follow level chosen after the position wins over the watch the position added.
            final String level = switch (random.nextInt(4)) {
                case 0 -> "all";
                case 1 -> "important";
                case 2 -> "none";
                default -> null;
            };
            if (holds) {
                this.position(person, STANCES.get(random.nextInt(STANCES.size())), random.nextBoolean() ? null
                        : "Seed " + seed + " says why.");
            }
            if (level != null) {
                this.rig.watch(person, this.project, "proposal", this.number, level);
            }
            steps.add(person + " holds=" + holds + " level=" + level);
            if ((holds || level != null) && !"none".equals(level)) {
                expected.add(person);
            }
        }

        this.publish("Smoothing for slow pans, from the objection.");

        final String context = "seed " + seed + ": " + steps;
        for (final UUID person : people) {
            final List<JsonNode> told = this.entries(person);
            if (expected.contains(person)) {
                assertThat(told).as(context + ": one entry for " + person).hasSize(1);
                final JsonNode entry = told.getFirst();
                assertThat(entry.path("version").asInt()).as(context).isEqualTo(2);
                assertThat(entry.path("excerpt").asString()).as(context)
                        .isEqualTo("Smoothing for slow pans, from the objection.");
                assertThat(entry.path("lastActor").asString()).as(context).isEqualTo(this.writer.toString());
                assertThat(entry.path("link").asString()).as(context)
                        .isEqualTo("/p/" + this.project + "/" + this.number);
                assertThat(entry.path("unread").asBoolean()).as(context).isTrue();
                assertThat(entry.path("posts").asInt()).as(context + ": a version is no post").isZero();
            } else {
                assertThat(told).as(context + ": nothing for " + person).isEmpty();
            }
        }
        assertThat(this.entries(this.writer)).as("the author who published is not told").isEmpty();
    }

    /**
     * Checks the watch a position adds, and that it never lifts a mute or lowers a closer watch.
     *
     * @throws IOException if a request fails
     */
    @Test
    @DisplayName("taking a position follows at the important level; a mute stays and a closer watch is not lowered")
    void positionFollowsUnlessMuted() throws IOException {
        final UUID fresh = this.rig.person();
        final UUID muted = this.rig.person();
        final UUID close = this.rig.person();
        this.rig.watch(muted, this.project, "proposal", this.number, "none");
        this.rig.watch(close, this.project, "proposal", this.number, "all");

        // A reason is a post, and writing a post follows at every post; a bare position follows at the important level.
        this.position(fresh, "support", null);
        this.position(muted, "support", null);
        this.position(close, "concern", null);

        assertThat(this.watch(fresh)).isEqualTo(Map.of("level", "important", "origin", "positioned"));
        assertThat(this.watch(muted)).isEqualTo(Map.of("level", "none", "origin", "chosen"));
        assertThat(this.watch(close)).isEqualTo(Map.of("level", "all", "origin", "chosen"));

        this.publish("");
        assertThat(this.entries(fresh)).hasSize(1);
        assertThat(this.entries(fresh).getFirst().path("excerpt").isNull()).as("no note, nothing to quote").isTrue();
        assertThat(this.entries(muted)).as("a muted proposal tells nothing").isEmpty();
        assertThat(this.entries(close)).hasSize(1);
    }

    /**
     * Checks that a later version replaces what the entry says and makes it unread again.
     *
     * @throws IOException if a request fails
     */
    @Test
    @DisplayName("a later version replaces the entry and makes it unread again")
    void laterVersionReplaces() throws IOException {
        final UUID holder = this.rig.person();
        this.position(holder, "objection", null);
        this.publish("First answer.");
        final JsonNode first = this.entries(holder).getFirst();
        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + first.path("id").asString() + "/read", holder,
                null);

        this.publish("Second answer.");

        final List<JsonNode> told = this.entries(holder);
        assertThat(told).hasSize(1);
        assertThat(told.getFirst().path("version").asInt()).isEqualTo(3);
        assertThat(told.getFirst().path("excerpt").asString()).isEqualTo("Second answer.");
        assertThat(told.getFirst().path("unread").asBoolean()).isTrue();
    }

    /**
     * Checks that telling of a version changes no position: which positions carry over is not decided here.
     *
     * @throws IOException if a request fails
     */
    @Test
    @DisplayName("a new version is only told: the positions stay as they were")
    void positionsStay() throws IOException {
        final UUID holder = this.rig.person();
        this.position(holder, "objection", "Too broad.");
        final List<Map<String, Object>> before = this.positions();

        this.publish("Narrower.");

        assertThat(this.positions()).isEqualTo(before);
    }

    /**
     * Checks the seen marker: it starts at 0, only moves forward and refuses a version that does not exist.
     *
     * @throws IOException if a request fails
     */
    @Test
    @DisplayName("the version seen starts at 0, only moves forward and refuses a missing version")
    void seenOnlyMovesForward() throws IOException {
        final UUID reader = this.rig.person();
        final String path = "/api/v1/projects/" + this.project + "/proposals/" + this.number + "/seen";
        assertThat(this.rig.expect(200, "GET", path, reader, null).path("version").asInt()).isZero();
        assertThat(this.rig.expect(200, "PUT", path, reader, Map.of("version", 1)).path("version").asInt())
                .isEqualTo(1);
        this.publish("Two.");
        assertThat(this.rig.expect(200, "PUT", path, reader, Map.of("version", 2)).path("version").asInt())
                .isEqualTo(2);
        assertThat(this.rig.expect(200, "PUT", path, reader, Map.of("version", 1)).path("version").asInt())
                .as("a late report of an older version takes nothing back").isEqualTo(2);
        this.rig.expect(422, "PUT", path, reader, Map.of("version", 3));
        this.rig.expect(422, "PUT", path, reader, Map.of("version", 0));
        this.rig.expect(400, "PUT", path, reader, Map.of());
        this.rig.expect(401, "PUT", path, null, Map.of("version", 1));
        this.rig.expect(401, "GET", path, null, null);
        this.rig.expect(404, "GET", "/api/v1/projects/" + this.project + "/proposals/999/seen", reader, null);
        assertThat(this.rig.expect(200, "GET", path, reader, null).path("version").asInt()).isEqualTo(2);
        assertThat(this.rig.expect(200, "GET", path, this.owner, null).path("version").asInt())
                .as("each person has a marker of their own").isZero();
    }

    /**
     * Checks that publishing a version counts as having seen it: the author is never told that their own version is
     * new, while a reader who saw the older one still is.
     *
     * @throws IOException if a request fails
     */
    @Test
    @DisplayName("publishing counts as seeing: the author's own version is never news to them")
    void publishingCountsAsSeen() throws IOException {
        final UUID reader = this.rig.person();
        final String path = "/api/v1/projects/" + this.project + "/proposals/" + this.number + "/seen";
        this.rig.expect(200, "PUT", path, reader, Map.of("version", 1));
        this.publish("Two.");
        assertThat(this.rig.expect(200, "GET", path, this.writer, null).path("version").asInt())
                .as("the author saw the version they published").isEqualTo(2);
        assertThat(this.rig.expect(200, "GET", path, reader, null).path("version").asInt())
                .as("a reader has not seen it yet").isEqualTo(1);
        assertThat(this.rig.expect(200, "PUT", path, this.writer, Map.of("version", 1)).path("version").asInt())
                .as("a page still open on version 1 takes nothing back").isEqualTo(2);
    }

    /**
     * Takes a position on version 1 and delivers the news.
     *
     * @param person who takes it
     * @param stance the stance
     * @param reason the reason, or {@code null}
     * @throws IOException if the request fails
     */
    private void position(@NotNull final UUID person, @NotNull final String stance, @Nullable final String reason)
            throws IOException {
        final Map<String, Object> body = reason == null ? Map.of("stance", stance)
                : Map.of("stance", stance, "reason", reason);
        this.rig.expect(200, "PUT", "/api/v1/projects/" + this.project + "/proposals/" + this.number
                + "/revisions/1/positions/mine", person, body);
        this.rig.drain();
    }

    /**
     * Saves a changed draft and publishes it as the next version, then delivers the news.
     *
     * @param note the note of the version
     * @throws IOException if a request fails
     */
    private void publish(@NotNull final String note) throws IOException {
        final String base = "/api/v1/projects/" + this.project + "/proposals/" + this.number;
        this.rig.expect(200, "PUT", base + "/draft", this.writer, Map.of("draftVersion", this.draft,
                "templateVersion", 1, "title", "Smooth pans", "fields", Map.of(), "sections", Map.of("summary",
                        "About smooth pans, save " + this.draft + ".", "motivation", "Because.", "design",
                        "Like this.")));
        this.draft++;
        this.rig.expect(201, "POST", base + "/revisions", this.writer, Map.of("draftVersion", this.draft,
                "message", note));
        this.rig.drain();
    }

    /**
     * Returns the person's watch of the proposal.
     *
     * @param person the person
     * @return the level and the origin
     */
    @NotNull
    private Map<String, Object> watch(@NotNull final UUID person) {
        return this.database.sql("SELECT s.level, s.origin FROM notification_subscription s "
                        + "JOIN project p ON p.id = s.project_id WHERE p.key = ? AND s.person_id = ? "
                        + "AND s.target = 'proposal' AND s.number = ?")
                .params(this.project, person, this.number).query().singleRow();
    }

    /**
     * Returns every position row of the proposal.
     *
     * @return the rows, in a fixed order
     */
    @NotNull
    private List<Map<String, Object>> positions() {
        return this.database.sql("SELECT pp.revision, pp.person_id, pp.stance FROM proposal_position pp "
                        + "JOIN proposal pr ON pr.id = pp.proposal_id JOIN project p ON p.id = pr.project_id "
                        + "WHERE p.key = ? AND pr.number = ? ORDER BY pp.revision, pp.person_id")
                .params(this.project, this.number).query().listOfRows();
    }

    /**
     * Returns the person's version entries of the proposal.
     *
     * @param person the person
     * @return the entries
     * @throws IOException if the request fails
     */
    @NotNull
    private List<JsonNode> entries(@NotNull final UUID person) throws IOException {
        final List<JsonNode> found = new ArrayList<>();
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("reason").asString().equals("version") && entry.path("project").asString()
                    .equals(this.project) && entry.path("proposal").asInt() == this.number) {
                found.add(entry);
            }
        }
        return found;
    }
}
