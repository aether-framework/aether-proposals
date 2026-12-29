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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 * Tests that a position reaches the proposal's authors as news of its own, which names the stance, the version and
 * the reason: with or without a reason, and never twice as a plain post besides. One person's position never hides
 * another's: random sequences of positions by several people check that every person who holds one has an entry of
 * their own that tells their newest stance.
 *
 * <p>The number of seeds of the random sequences comes from {@code proposals.seeds}: a number, or {@code all} for
 * {@value #ALL_SEEDS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PositionNewsTest {

    /**
     * How many seeds run by default.
     */
    private static final int DEFAULT_SEEDS = 2;

    /**
     * How many seeds run with {@code all}.
     */
    private static final int ALL_SEEDS = 20;

    /**
     * The stances a position may take.
     */
    @NotNull
    private static final List<String> STANCES = List.of("support", "concern", "objection");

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
     * The owner of the project.
     */
    private UUID owner;

    /**
     * The author of the proposal.
     */
    private UUID writer;

    /**
     * A reviewer who takes positions.
     */
    private UUID reviewer;

    /**
     * A reader who follows everything on the proposal.
     */
    private UUID follower;

    /**
     * A reader who follows only what is important on the proposal.
     */
    private UUID quiet;

    /**
     * The project.
     */
    private String project;

    /**
     * The proposal's number.
     */
    private int number;

    /**
     * Creates the people and a proposal of the writer in review.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void staged() throws IOException {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
        this.owner = this.rig.person();
        this.writer = this.rig.person();
        this.reviewer = this.rig.person();
        this.follower = this.rig.person();
        this.quiet = this.rig.person();
        this.project = this.rig.project(this.owner, "public");
        this.number = this.rig.review(this.project, this.writer, "Smooth pans");
        this.rig.watch(this.follower, this.project, "proposal", this.number, "all");
        this.rig.watch(this.quiet, this.project, "proposal", this.number, "important");
    }

    @Test
    @DisplayName("an objection with a reason tells the author who objects, to which version and why, once")
    void objectionWithReason() throws IOException {
        this.position(200, this.reviewer, "objection", "Too broad for one release.");

        for (final UUID person : List.of(this.writer, this.follower)) {
            final List<JsonNode> told = this.entries(person, "position");
            assertThat(told).as("one entry for the position").hasSize(1);
            final JsonNode entry = told.getFirst();
            assertThat(entry.path("to").asString()).isEqualTo("objection");
            assertThat(entry.path("version").asInt()).isEqualTo(1);
            assertThat(entry.path("excerpt").asString()).isEqualTo("Too broad for one release.");
            assertThat(entry.path("lastActor").asString()).isEqualTo(this.reviewer.toString());
            assertThat(entry.path("unread").asBoolean()).isTrue();
            assertThat(entry.path("posts").asInt()).as("a position is told, not counted as a post").isZero();
            assertThat(this.entries(person, "activity")).as("the reason is not told again as a plain post")
                    .isEmpty();
        }
        assertThat(this.rig.mails(this.rig.email(this.writer), "notification.position.objection")).isEqualTo(1);
        assertThat(this.entries(this.quiet, "position")).as("a position is not important to a quiet follower")
                .isEmpty();
        assertThat(this.entries(this.reviewer, "position")).as("the reviewer is not told").isEmpty();
        assertThat(this.bodies(this.reviewer)).as("the reason stays in the discussion")
                .containsExactly("Too broad for one release.");
    }

    @Test
    @DisplayName("support without a reason still tells the author, without words to quote")
    void supportWithoutReason() throws IOException {
        this.position(200, this.reviewer, "support", null);

        final List<JsonNode> told = this.entries(this.writer, "position");
        assertThat(told).hasSize(1);
        assertThat(told.getFirst().path("to").asString()).isEqualTo("support");
        assertThat(told.getFirst().path("version").asInt()).isEqualTo(1);
        assertThat(told.getFirst().path("excerpt").isNull()).as("nothing to quote").isTrue();
        assertThat(told.getFirst().path("link").asString()).isEqualTo("/p/" + this.project + "/" + this.number);
        assertThat(this.bodies(this.reviewer)).as("no empty post is written").isEmpty();
    }

    @Test
    @DisplayName("a changed position replaces what the entry says and makes it unread again")
    void changedPositionReplaces() throws IOException {
        this.position(200, this.reviewer, "support", null);
        final JsonNode first = this.entries(this.writer, "position").getFirst();
        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + first.path("id").asString() + "/read",
                this.writer, null);

        this.position(200, this.reviewer, "concern", "The pan speed needs a cap.");
        final List<JsonNode> told = this.entries(this.writer, "position");
        assertThat(told).hasSize(1);
        assertThat(told.getFirst().path("to").asString()).isEqualTo("concern");
        assertThat(told.getFirst().path("excerpt").asString()).isEqualTo("The pan speed needs a cap.");
        assertThat(told.getFirst().path("unread").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("two people's positions are two entries for the author; neither hides the other")
    void twoPeopleTwoEntries() throws IOException {
        this.position(200, this.reviewer, "concern", "Show a slow pan, rounding may stutter.");
        this.position(200, this.owner, "objection", "Rounding makes slow pans jitter.");

        final Map<String, String> told = new HashMap<>();
        for (final JsonNode entry : this.entries(this.writer, "position")) {
            told.put(entry.path("lastActor").asString(), entry.path("to").asString() + ": "
                    + entry.path("excerpt").asString());
        }
        assertThat(told).containsOnly(
                Map.entry(this.reviewer.toString(), "concern: Show a slow pan, rounding may stutter."),
                Map.entry(this.owner.toString(), "objection: Rounding makes slow pans jitter."));
    }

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

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("n people holding positions are n entries for the author, each with that person's newest stance")
    void everyPositionIsTold(final long seed) throws IOException {
        final Random random = new Random(seed);
        final List<UUID> people = new ArrayList<>(List.of(this.reviewer, this.owner, this.quiet));
        for (int extra = random.nextInt(3); extra > 0; extra--) {
            people.add(this.rig.person());
        }
        final Map<UUID, String> held = new LinkedHashMap<>();
        final Set<UUID> changedSinceRead = new HashSet<>();
        for (int step = 0; step < 8; step++) {
            final String context = "seed " + seed + " step " + step;
            if (!held.isEmpty() && random.nextInt(4) == 0) {
                // The author reads one entry; only a later position of that person makes it unread again.
                final JsonNode entry = this.entries(this.writer, "position").get(random.nextInt(held.size()));
                this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + entry.path("id").asString() + "/read",
                        this.writer, null);
                changedSinceRead.remove(UUID.fromString(entry.path("lastActor").asString()));
            } else {
                final UUID person = people.get(random.nextInt(people.size()));
                // A changed stance is news; the same stance again would be none.
                final List<String> choices = STANCES.stream().filter(next -> !next.equals(held.get(person))).toList();
                final String stance = choices.get(random.nextInt(choices.size()));
                this.position(200, person, stance, random.nextBoolean() ? null : context);
                held.put(person, stance);
                changedSinceRead.add(person);
            }

            final Map<String, String> told = new HashMap<>();
            final Set<String> unread = new HashSet<>();
            for (final JsonNode entry : this.entries(this.writer, "position")) {
                final String actor = entry.path("lastActor").asString();
                assertThat(told.put(actor, entry.path("to").asString())).as(context + ": one entry per person")
                        .isNull();
                assertThat(entry.path("lastActorName").asString()).as(context + ": named")
                        .isEqualTo(this.rig.username(UUID.fromString(actor)));
                if (entry.path("unread").asBoolean()) {
                    unread.add(actor);
                }
            }
            final Map<String, String> expected = new HashMap<>();
            held.forEach((person, stance) -> expected.put(person.toString(), stance));
            assertThat(told).as(context + ": every position, by its newest stance").isEqualTo(expected);
            assertThat(unread).as(context + ": unread exactly where a position changed since reading")
                    .containsExactlyInAnyOrderElementsOf(changedSinceRead.stream().map(UUID::toString).toList());
        }
    }

    @Test
    @DisplayName("a refused position or reason writes neither the position nor its post, and tells nobody")
    void refusedPositionLeavesNoTrace() throws IOException {
        this.position(403, this.writer, "support", "My own proposal is great.");
        this.position(404, this.reviewer, "objection", "A version nobody wrote.", 2);
        this.position(422, this.reviewer, "objection", "Broken \0 words.");

        assertThat(this.database.sql("SELECT count(*) FROM proposal_position WHERE person_id IN (?, ?)")
                .params(this.writer, this.reviewer).query(Integer.class).single())
                .as("no position is kept when its reason is refused").isZero();

        assertThat(this.bodies(this.writer)).as("only the proposal's own posts").noneMatch(body -> body
                .contains("great"));
        assertThat(this.bodies(this.reviewer)).isEmpty();
        for (final UUID person : List.of(this.writer, this.follower, this.owner)) {
            assertThat(this.entries(person, "position")).isEmpty();
        }
    }

    /**
     * Sets a position on the first version and drains the worker.
     *
     * @param status the expected status
     * @param person who takes it
     * @param stance the stance
     * @param reason the reason, or {@code null} for none
     * @throws IOException if the request fails
     */
    private void position(final int status, @NotNull final UUID person, @NotNull final String stance,
                          @Nullable final String reason) throws IOException {
        this.position(status, person, stance, reason, 1);
    }

    /**
     * Sets a position on a version and drains the worker.
     *
     * @param status   the expected status
     * @param person   who takes it
     * @param stance   the stance
     * @param reason   the reason, or {@code null} for none
     * @param revision the version
     * @throws IOException if the request fails
     */
    private void position(final int status, @NotNull final UUID person, @NotNull final String stance,
                          @Nullable final String reason, final int revision) throws IOException {
        final Map<String, Object> body = reason == null ? Map.of("stance", stance)
                : Map.of("stance", stance, "reason", reason);
        this.rig.expect(status, "PUT", "/api/v1/projects/" + this.project + "/proposals/" + this.number
                + "/revisions/" + revision + "/positions/mine", person, body);
        this.rig.drain();
    }

    /**
     * Returns the words of a person's posts in the proposal's discussion, oldest first.
     *
     * @param person the author
     * @return the words
     */
    @NotNull
    private List<String> bodies(@NotNull final UUID person) {
        return this.database.sql("SELECT po.body FROM post po JOIN discussion d ON d.id = po.discussion_id "
                        + "JOIN proposal pr ON pr.id = d.proposal_id JOIN project p ON p.id = pr.project_id "
                        + "WHERE p.key = ? AND pr.number = ? AND po.author_id = ? ORDER BY po.seq")
                .params(this.project, this.number, person).query(String.class).list();
    }

    /**
     * Returns a person's entries of one reason for the proposal, newest first.
     *
     * @param person the person
     * @param reason the reason
     * @return the entries
     * @throws IOException if the request fails
     */
    @NotNull
    private List<JsonNode> entries(@NotNull final UUID person, @NotNull final String reason) throws IOException {
        final List<JsonNode> found = new ArrayList<>();
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("reason").asString().equals(reason) && entry.path("project").asString()
                    .equals(this.project) && entry.path("proposal").asInt() == this.number) {
                found.add(entry);
            }
        }
        return found;
    }
}
