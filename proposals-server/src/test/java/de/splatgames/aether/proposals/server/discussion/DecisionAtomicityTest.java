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

import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRequest;
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.template.AfterDecision;
import de.splatgames.aether.proposals.server.template.DiscussionRules;
import de.splatgames.aether.proposals.server.template.Guards;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A decision and its state change happen together or not at all, and a discussion closes after it only where its
 * template says so.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DecisionAtomicityTest {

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
     * The services.
     */
    private DiscussionRig rig;

    /**
     * Wires the services.
     */
    @BeforeEach
    void start() {
        this.rig = new DiscussionRig(this.database, this.transactions, new TestClock(DiscussionRig.start()));
    }

    @Test
    @DisplayName("a state change the template refuses writes no decision post")
    void refusedChangeWritesNoPost() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final Snapshot before = this.snapshot(project, number);
        assertThatThrownBy(() -> this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review",
                "implemented", 1, "Skip ahead.", List.of()))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("draft",
                "review", 1, "Stale.", List.of()))).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.STATE_CHANGED));
        assertThat(this.snapshot(project, number)).isEqualTo(before);
    }

    @Test
    @DisplayName("a decision post the rules refuse leaves the state where it was")
    void refusedPostKeepsState() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Post concern = this.rig.posts.create(DiscussionRig.someone(), project.key(), talk, new NewPost("No.",
                null, null, true));
        final Snapshot before = this.snapshot(project, number);

        assertThatThrownBy(() -> this.decide(project, number, List.of())).isInstanceOfSatisfying(ApiException.class,
                refusal -> assertThat(refusal.type()).isEqualTo(ProblemType.CONCERNS_UNANSWERED));
        assertThatThrownBy(() -> this.decide(project, number, List.of(new DecisionRequest.Answer(concern.seq(), null,
                "ok"), new DecisionRequest.Answer(99, null, "unknown")))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> this.decide(project, number, List.of(new DecisionRequest.Answer(concern.seq(), null,
                "ok"), new DecisionRequest.Answer(null, DiscussionRig.someone().person(), "no position"))))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review",
                "accepted", 2, "Wrong version.", List.of(new DecisionRequest.Answer(concern.seq(), null, "ok")))))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review",
                "accepted", 1, " ", List.of()))).isInstanceOf(ApiException.class);

        assertThat(this.snapshot(project, number)).isEqualTo(before);
        assertThat(this.rig.posts.get(OWNER, project.key(), talk, concern.seq()).post().concern().state())
                .isEqualTo(ConcernState.OPEN);
    }

    @Test
    @DisplayName("held objections are recorded with their answers in the decision")
    void positionsAnswered() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final Actor critic = DiscussionRig.someone();
        this.rig.core.positions.set(critic, project.key(), number, 1, Stance.CONCERN);
        final var decided = this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review",
                "rejected", 1, "Not now.", List.of(new DecisionRequest.Answer(null, critic.person(), "Agreed."))));
        assertThat(decided.decision().answers()).singleElement().satisfies(answer -> {
            assertThat(answer.person()).isEqualTo(critic.person());
            assertThat(answer.answer()).isEqualTo("Agreed.");
        });
    }

    @Test
    @DisplayName("a template that closes discussions refuses posts after a final decision, but a new round opens it")
    void closedAfterDecision() {
        final TemplateDefinition simple = Preset.SIMPLE.definition();
        final List<TransitionDefinition> transitions = new ArrayList<>(simple.transitions());
        transitions.add(new TransitionDefinition("rejected", "review", Set.of(TransitionRole.OWNER), Guards.note()));
        final Project project = this.rig.project(new TemplateDefinition(simple.name(), simple.states(), transitions,
                simple.fields(), simple.sections(), simple.groups(), new DiscussionRules(AfterDecision.CLOSED)));
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Post before = this.rig.posts.create(OWNER, project.key(), talk, new NewPost("Before.", null, null,
                false));
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "rejected", 1,
                "Not now.", List.of()));
        assertThatThrownBy(() -> this.rig.posts.create(DiscussionRig.someone(), project.key(), talk, new NewPost(
                "After.", null, null, false))).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.DISCUSSION_CLOSED));
        assertThat(this.rig.posts.get(OWNER, project.key(), talk, before.seq()).post().body()).isEqualTo("Before.");

        this.rig.core.states.change(OWNER, project.key(), number, "rejected", "review", "Revived.");
        assertThat(this.rig.reviews.rounds(OWNER, project.key(), number).getLast().closed())
                .as("the return to review opened a new round").isFalse();
        final Post after = this.rig.posts.create(DiscussionRig.someone(), project.key(), talk, new NewPost("After.",
                null, null, false));
        assertThat(after.afterDecision()).isFalse();
    }

    @Test
    @DisplayName("a template that keeps discussions open marks later posts as written after the decision")
    void openAfterDecision() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Post before = this.rig.posts.create(OWNER, project.key(), talk, new NewPost("Before.", null, null,
                false));
        this.decide(project, number, List.of());
        final Post after = this.rig.posts.create(OWNER, project.key(), talk, new NewPost("After.", null, null, false));
        assertThat(before.afterDecision()).isFalse();
        assertThat(after.afterDecision()).isTrue();
    }

    /**
     * Accepts a proposal with the given answers.
     *
     * @param project the project
     * @param number  the proposal number
     * @param answers the answers
     */
    private void decide(@NotNull final Project project, final int number,
                        @NotNull final List<DecisionRequest.Answer> answers) {
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "accepted", 1,
                "Agreed.", answers));
    }

    /**
     * Reads what a decision changes.
     *
     * @param project the project
     * @param number  the proposal number
     * @return the state, trail length, post count and decision count
     */
    @NotNull
    private Snapshot snapshot(@NotNull final Project project, final int number) {
        final Proposal proposal = this.rig.core.proposalRows.find(project.id(), number).orElseThrow();
        final int talk = this.rig.discussionOf(project, number);
        return new Snapshot(proposal.state(), this.rig.core.trailRows.list(proposal.id()).size(),
                this.rig.discussions.get(OWNER, project.key(), talk).discussion().lastSeq(),
                this.rig.decisions.list(OWNER, project.key(), number).size());
    }

    /**
     * What a decision changes.
     *
     * @param state     the proposal's state
     * @param trail     the number of trail lines
     * @param posts     the discussion's last post number
     * @param decisions the number of decisions
     */
    private record Snapshot(@NotNull String state, int trail, int posts, int decisions) {
    }
}
