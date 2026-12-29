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

package de.splatgames.aether.proposals.server.discussion;

import static de.splatgames.aether.proposals.server.discussion.DiscussionRig.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.discussion.anchor.AnchorPosition;
import de.splatgames.aether.proposals.server.discussion.anchor.AnchorStatus;
import de.splatgames.aether.proposals.server.discussion.anchor.Quote;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.discussion.decision.Decision;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRequest;
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostKind;
import de.splatgames.aether.proposals.server.discussion.post.PostVersion;
import de.splatgames.aether.proposals.server.discussion.review.ReviewRound;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Random sequences of everything people do in a proposal's discussion, checked against a model after every step:
 * no post, wording or quote is ever lost, refused writes leave nothing behind, and decisions always match the state.
 *
 * <p>The number of seeds comes from {@code proposals.seeds}: a number, or {@code all} for {@value #ALL_SEEDS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DiscussionModelTest {

    /**
     * How many seeds run by default.
     */
    private static final int DEFAULT_SEEDS = 6;

    /**
     * How many seeds run with {@code all}.
     */
    private static final int ALL_SEEDS = 200;

    /**
     * How many steps one sequence takes.
     */
    private static final int STEPS = 40;

    /**
     * The database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Runs transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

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
    @DisplayName("random sequences keep every invariant of a proposal's discussion")
    void randomSequences(final long seed) {
        final Random random = new Random(seed);
        final DiscussionRig rig = new DiscussionRig(this.database, this.transactions, new TestClock(
                DiscussionRig.start()));
        final Project project = rig.project(Preset.SIMPLE.definition());
        final Map<String, String> text = new LinkedHashMap<>(Map.of("summary", "Attributes are inert data.",
                "motivation", "A library cannot retire a type today.", "design", "Written on the line before."));
        final int number = rig.proposalInReview(project, text);
        final Model model = new Model(rig.discussionOf(project, number));
        final List<Actor> people = List.of(OWNER, DiscussionRig.someone(), DiscussionRig.someone());
        final List<String> steps = new ArrayList<>();
        for (int step = 0; step < STEPS; step++) {
            final String what = this.step(rig, project, number, model, people, text, random);
            steps.add(what);
            rig.clock.advance(Duration.ofHours(1));
            this.check(rig, project, number, model, people, "seed " + seed + " after " + steps);
        }
    }

    /**
     * Takes one random step and records its expected effect in the model.
     *
     * @param rig     the services
     * @param project the project
     * @param number  the proposal number
     * @param model   the model
     * @param people  who acts
     * @param text    the newest version's sections
     * @param random  the source of randomness
     * @return what the step did
     */
    @NotNull
    private String step(@NotNull final DiscussionRig rig, @NotNull final Project project, final int number,
                        @NotNull final Model model, @NotNull final List<Actor> people,
                        @NotNull final Map<String, String> text, @NotNull final Random random) {
        final Actor actor = people.get(random.nextInt(people.size()));
        final String key = project.key();
        final int talk = model.talk;
        return switch (random.nextInt(10)) {
            case 0, 1, 2 -> {
                final boolean concern = model.state.equals("review") && random.nextInt(4) == 0;
                final Integer replyTo = model.posts.isEmpty() || random.nextBoolean() ? null
                        : 1 + random.nextInt(model.posts.size());
                final Quote quote = random.nextInt(3) == 0 ? new Quote("motivation", model.head, "retire a type",
                        null) : null;
                final String body = "post " + UUID.randomUUID();
                final Post post = rig.posts.create(actor, key, talk, new NewPost(body, replyTo, quote, concern));
                model.add(post, actor, body, concern);
                yield "post";
            }
            case 3 -> {
                final ModelPost target = model.random(random, PostKind.COMMENT);
                if (target == null) {
                    yield "no edit";
                }
                final boolean stale = random.nextInt(3) == 0;
                final int expected = stale ? target.versions.size() - 1 : target.versions.size();
                final String body = "edit " + UUID.randomUUID();
                final boolean settled = target.concern != null && target.concern != ConcernState.OPEN;
                try {
                    rig.posts.edit(target.author, key, talk, target.seq, body, expected);
                    assertThat(stale || target.hidden || settled).isFalse();
                    target.versions.add(body);
                } catch (final ApiException refusal) {
                    assertThat(stale || target.hidden || settled).isTrue();
                }
                yield stale ? "stale edit" : "edit";
            }
            case 4 -> {
                final ModelPost target = model.random(random, PostKind.COMMENT);
                if (target == null) {
                    yield "no moderation";
                }
                if (target.hidden) {
                    rig.posts.restore(OWNER, key, talk, target.seq, "");
                } else {
                    rig.posts.hide(OWNER, key, talk, target.seq, "Off topic");
                }
                target.hidden = !target.hidden;
                yield target.hidden ? "hide" : "restore";
            }
            case 5 -> {
                final ModelPost target = model.posts.values().stream()
                        .filter(post -> post.concern == ConcernState.OPEN).findFirst().orElse(null);
                if (target == null) {
                    yield this.reopen(rig, key, talk, model, people, random);
                }
                final Actor resolver = random.nextBoolean() ? target.author
                        : people.get(random.nextInt(people.size()));
                try {
                    rig.concerns.resolve(resolver, key, talk, target.seq, null, "ok");
                    assertThat(resolver).isEqualTo(target.author);
                    assertThat(target.hidden).isFalse();
                    target.concern = ConcernState.RESOLVED;
                } catch (final ApiException refusal) {
                    assertThat(!resolver.equals(target.author) || target.hidden).isTrue();
                }
                yield "resolve";
            }
            case 6 -> {
                if (model.lastSeq == 0) {
                    yield "nothing to read";
                }
                final int upTo = 1 + random.nextInt(model.lastSeq);
                rig.reads.markRead(actor, key, talk, upTo);
                model.read.merge(actor, upTo, Math::max);
                yield "read";
            }
            case 7 -> {
                if (model.state.equals("accepted")) {
                    yield "settled";
                }
                if (model.state.equals("draft")) {
                    rig.core.states.change(OWNER, key, number, model.state, "review", "Again.");
                    model.state = "review";
                    model.rounds++;
                    model.decided = false;
                    yield "back to review";
                }
                text.put("motivation", "Version " + (model.head + 1) + ". " + text.get("motivation"));
                model.head = rig.publish(project, number, text);
                yield "publish";
            }
            case 8 -> {
                if (!model.state.equals("review")) {
                    yield "no review";
                }
                final LocalDate today = LocalDate.ofInstant(rig.clock.instant(), ZoneOffset.UTC);
                // The Simple template waits for no minimum review time, so there is nothing to extend.
                assertThatThrownBy(() -> rig.reviews.extend(OWNER, key, number, model.rounds, today.plusDays(7),
                        "More time.")).isInstanceOfSatisfying(ApiException.class, refusal ->
                        assertThat(refusal.status().value()).isEqualTo(409));
                yield "extend refused";
            }
            default -> {
                yield this.decide(rig, key, number, model, random);
            }
        };
    }

    /**
     * Reopens a settled concern as the raiser, the owner or anyone else: in this rig everyone moderates, so the rule
     * checked is that only a resolved concern opens again, never one a decision overruled or a moderator hid.
     *
     * @param rig    the services
     * @param key    the project key
     * @param talk   the discussion number
     * @param model  the model
     * @param people who acts
     * @param random the source of randomness
     * @return what the step did
     */
    @NotNull
    private String reopen(@NotNull final DiscussionRig rig, @NotNull final String key, final int talk,
                          @NotNull final Model model, @NotNull final List<Actor> people, @NotNull final Random random) {
        final List<ModelPost> settled = model.posts.values().stream().filter(post -> post.concern != null
                && post.concern != ConcernState.OPEN).toList();
        if (settled.isEmpty()) {
            return "no concern";
        }
        final ModelPost target = settled.get(random.nextInt(settled.size()));
        final Actor reopener = switch (random.nextInt(3)) {
            case 0 -> target.author;
            case 1 -> OWNER;
            default -> people.get(random.nextInt(people.size()));
        };
        // Everyone moderates in this rig, so who reopens does not matter here; the flow test covers the refusal.
        final boolean allowed = target.concern == ConcernState.RESOLVED && !target.hidden;
        try {
            rig.concerns.reopen(reopener, key, talk, target.seq);
            assertThat(allowed).as("reopened by " + reopener + " from " + target.concern).isTrue();
            target.concern = ConcernState.OPEN;
        } catch (final ApiException refusal) {
            assertThat(allowed).as("refused: " + refusal.getMessage()).isFalse();
        }
        return "reopen";
    }

    /**
     * Decides the proposal, sometimes without answering every concern.
     *
     * @param rig    the services
     * @param key    the project key
     * @param number the proposal number
     * @param model  the model
     * @param random the source of randomness
     * @return what the step did
     */
    @NotNull
    private String decide(@NotNull final DiscussionRig rig, @NotNull final String key, final int number,
                          @NotNull final Model model, @NotNull final Random random) {
        if (!model.state.equals("review")) {
            return "no decision";
        }
        final List<ModelPost> open = model.posts.values().stream().filter(post -> post.concern == ConcernState.OPEN)
                .toList();
        final boolean skipOne = !open.isEmpty() && random.nextInt(3) == 0;
        final List<DecisionRequest.Answer> answers = open.stream().skip(skipOne ? 1 : 0).map(post ->
                new DecisionRequest.Answer(post.seq, null, "Answered.")).toList();
        final String to = random.nextInt(5) == 0 ? "accepted" : "draft";
        try {
            final Post post = rig.decisions.decide(OWNER, key, number, new DecisionRequest("review", to, model.head,
                    "Decided.", answers)).post();
            assertThat(skipOne).isFalse();
            model.add(post, OWNER, "Decided.", false);
            open.forEach(concern -> concern.concern = ConcernState.OVERRULED);
            model.state = to;
            model.decided = true;
            model.decisions++;
        } catch (final ApiException refusal) {
            assertThat(skipOne).isTrue();
            assertThat(refusal.type()).isEqualTo(ProblemType.CONCERNS_UNANSWERED);
        }
        return "decide " + to;
    }

    /**
     * Checks every invariant against the stored data.
     *
     * @param rig     the services
     * @param project the project
     * @param number  the proposal number
     * @param model   the model
     * @param people  who acts
     * @param context what happened, for failure messages
     */
    private void check(@NotNull final DiscussionRig rig, @NotNull final Project project, final int number,
                       @NotNull final Model model, @NotNull final List<Actor> people, @NotNull final String context) {
        final String key = project.key();
        final ProjectDiscussion found = rig.discussions.get(OWNER, key, model.talk);
        assertThat(found.discussion().lastSeq()).as(context).isEqualTo(model.lastSeq);
        final List<Post> stored = rig.postRows.page(found.discussion().id(), 0, 10_000);
        assertThat(stored).as(context).extracting(Post::seq).containsExactlyElementsOf(IntStream.rangeClosed(1,
                model.lastSeq).boxed().toList());
        for (final Post post : stored) {
            final ModelPost expected = model.posts.get(post.seq());
            assertThat(post.body()).as(context).isEqualTo(expected.versions.getLast());
            assertThat(post.kind()).as(context).isEqualTo(expected.kind);
            assertThat(post.hidden() != null).as(context).isEqualTo(expected.hidden);
            assertThat(post.afterDecision()).as(context).isEqualTo(expected.afterDecision);
            assertThat(post.concern() == null ? null : post.concern().state()).as(context).isEqualTo(expected.concern);
            assertThat(rig.postRows.versions(post.id())).as(context).extracting(PostVersion::body)
                    .containsExactlyElementsOf(expected.versions);
        }
        final Map<UUID, de.splatgames.aether.proposals.server.discussion.anchor.Anchor> anchors = stored.stream()
                .filter(post -> post.anchor() != null).collect(Collectors.toMap(Post::id, Post::anchor));
        final Map<UUID, AnchorPosition> positions = rig.anchors.positions(rig.posts.located(found, "quotes"),
                anchors);
        assertThat(positions.keySet()).as(context).containsExactlyInAnyOrderElementsOf(anchors.keySet());
        assertThat(positions.values()).as(context).allSatisfy(position ->
                assertThat(position.status()).isNotEqualTo(AnchorStatus.OUTDATED));
        assertThat(rig.core.proposalRows.find(project.id(), number).orElseThrow().state()).as(context)
                .isEqualTo(model.state);
        final List<Decision> decisions = rig.decisions.list(OWNER, key, number);
        assertThat(decisions).as(context).hasSize(model.decisions);
        assertThat(decisions).as(context).allSatisfy(decision ->
                assertThat(model.posts.get(decision.postSeq()).kind).isEqualTo(PostKind.DECISION));
        final List<ReviewRound> rounds = rig.reviews.rounds(OWNER, key, number);
        assertThat(rounds).as(context + ": a round for every entry into review").hasSize(model.rounds);
        assertThat(rounds).as(context + ": exactly one open round while in review, none outside")
                .filteredOn(round -> !round.closed()).hasSize(model.state.equals("review") ? 1 : 0);
        if (model.state.equals("review")) {
            assertThat(rounds.getLast().closed()).as(context + ": the open round is the newest").isFalse();
        }
        for (final Actor person : people) {
            assertThat(rig.reads.marker(person, key, model.talk).lastReadSeq()).as(context)
                    .isEqualTo(model.read.getOrDefault(person, 0));
        }
    }

    /**
     * What the discussion should hold.
     */
    private static final class Model {

        /**
         * The discussion number.
         */
        private final int talk;

        /**
         * The posts by number.
         */
        private final Map<Integer, ModelPost> posts = new LinkedHashMap<>();

        /**
         * The furthest post each person marked read.
         */
        private final Map<Actor, Integer> read = new HashMap<>();

        /**
         * The last post number.
         */
        private int lastSeq;

        /**
         * The newest version.
         */
        private int head = 1;

        /**
         * The proposal's state.
         */
        private String state = "review";

        /**
         * Whether a decision was made since the last review round opened.
         */
        private boolean decided;

        /**
         * How many decisions were made.
         */
        private int decisions;

        /**
         * How many times the proposal entered review, so how many review rounds it has.
         */
        private int rounds = 1;

        /**
         * Creates the model of an empty discussion.
         *
         * @param talk the discussion number
         */
        Model(final int talk) {
            this.talk = talk;
        }

        /**
         * Records a stored post.
         *
         * @param post    the post as returned
         * @param author  who wrote it
         * @param body    its words
         * @param concern whether it raised a concern
         */
        void add(@NotNull final Post post, @NotNull final Actor author, @NotNull final String body,
                 final boolean concern) {
            this.lastSeq++;
            assertThat(post.seq()).isEqualTo(this.lastSeq);
            final ModelPost model = new ModelPost(post.seq(), post.kind(), author, this.decided
                    && post.kind() == PostKind.COMMENT);
            model.versions.add(body);
            model.concern = concern ? ConcernState.OPEN : null;
            this.posts.put(post.seq(), model);
        }

        /**
         * Returns a random post of a kind, or {@code null} if there is none.
         *
         * @param random the source of randomness
         * @param kind   the kind
         * @return the post, or {@code null}
         */
        @Nullable
        ModelPost random(@NotNull final Random random, @NotNull final PostKind kind) {
            final List<ModelPost> candidates = this.posts.values().stream().filter(post -> post.kind == kind).toList();
            return candidates.isEmpty() ? null : candidates.get(random.nextInt(candidates.size()));
        }
    }

    /**
     * What one post should hold.
     */
    private static final class ModelPost {

        /**
         * Its number.
         */
        private final int seq;

        /**
         * What it is.
         */
        private final PostKind kind;

        /**
         * Who wrote it.
         */
        private final Actor author;

        /**
         * Whether it was written after a decision.
         */
        private final boolean afterDecision;

        /**
         * Every wording, oldest first.
         */
        private final List<String> versions = new ArrayList<>();

        /**
         * Whether it is hidden.
         */
        private boolean hidden;

        /**
         * The state of its concern, or {@code null}.
         */
        private ConcernState concern;

        /**
         * Creates the model of a post.
         *
         * @param seq           its number
         * @param kind          what it is
         * @param author        who wrote it
         * @param afterDecision whether it was written after a decision
         */
        ModelPost(final int seq, @NotNull final PostKind kind, @NotNull final Actor author,
                  final boolean afterDecision) {
            this.seq = seq;
            this.kind = kind;
            this.author = author;
            this.afterDecision = afterDecision;
        }
    }
}
