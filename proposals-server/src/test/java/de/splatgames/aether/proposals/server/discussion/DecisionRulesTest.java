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

import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionPermissions;
import de.splatgames.aether.proposals.server.discussion.concern.Addressed;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRequest;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.discussion.review.ReviewRound;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.template.AfterDecision;
import de.splatgames.aether.proposals.server.template.DiscussionRules;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The rules a decision follows: decided and final states are reached only by a decision, which answers every open
 * concern, hidden or not; a discussion closes only with a final decision and opens again when the proposal returns
 * to review; and settled records are not rewritten.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DecisionRulesTest {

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
    @DisplayName("a decision back to the draft leaves a closing template's discussion open for the next round")
    void returnToReviewOpensRound() {
        final Project project = this.closing();
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "draft", 1,
                "Needs another pass.", List.of()));
        assertThat(this.phase(project, talk)).isEqualTo(DiscussionPhase.DECIDED);
        this.rig.posts.create(DiscussionRig.someone(), project.key(), talk, new NewPost("Still here.", null, null,
                false));

        this.rig.core.states.change(OWNER, project.key(), number, "draft", "review", "");
        assertThat(this.phase(project, talk)).isEqualTo(DiscussionPhase.OPEN);
        assertThat(this.rig.reviews.rounds(OWNER, project.key(), number)).extracting(ReviewRound::closed)
                .as("the decision closed the first round, the return to review opened the second")
                .containsExactly(true, false);
    }

    @Test
    @DisplayName("a closing template closes the discussion only with a final decision")
    void closesOnlyWhenFinal() {
        final Project project = this.closing();
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "accepted", 1,
                "Agreed.", List.of()));
        assertThat(this.phase(project, talk)).isEqualTo(DiscussionPhase.DECIDED);

        final int other = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int otherTalk = this.rig.discussionOf(project, other);
        this.rig.decisions.decide(OWNER, project.key(), other, new DecisionRequest("review", "rejected", 1,
                "Not now.", List.of()));
        assertThat(this.phase(project, otherTalk)).isEqualTo(DiscussionPhase.CLOSED);
    }

    @Test
    @DisplayName("the plain state change refuses decided and final states and points to the decisions")
    void stateRefusesDecisions() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        for (final String target : List.of("accepted", "rejected")) {
            assertThatThrownBy(() -> this.rig.core.states.change(OWNER, project.key(), number, "review", target,
                    "Done.")).isInstanceOfSatisfying(ApiException.class, refusal -> {
                        assertThat(refusal.type()).isEqualTo(ProblemType.DECISION_REQUIRED);
                        assertThat(refusal.status().value()).isEqualTo(409);
                    });
        }
        final int draft = this.rig.core.proposals.create(OWNER, project.key(), "Idea", null).proposal().number();
        assertThatThrownBy(() -> this.rig.core.states.change(OWNER, project.key(), draft, "draft", "withdrawn",
                "Dropped.")).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.DECISION_REQUIRED));
        assertThat(this.state(project, number)).isEqualTo("review");
    }

    @Test
    @DisplayName("a decision reaches the state the plain change refuses and answers the open concerns")
    void decisionReachesAccepted() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Post concern = this.rig.posts.create(DiscussionRig.someone(), project.key(), talk, new NewPost("No.",
                null, null, true));
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "accepted", 1,
                "Agreed.", List.of(new DecisionRequest.Answer(concern.seq(), null, "Covered in design."))));
        assertThat(this.state(project, number)).isEqualTo("accepted");
        assertThat(this.rig.posts.get(OWNER, project.key(), talk, concern.seq()).post().concern().state())
                .isEqualTo(ConcernState.OVERRULED);
    }

    @Test
    @DisplayName("an unpublished draft is withdrawn by a decision without a version")
    void withdrawUnpublished() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int draft = this.rig.core.proposals.create(OWNER, project.key(), "Idea", null).proposal().number();
        final var decided = this.rig.decisions.decide(OWNER, project.key(), draft, new DecisionRequest("draft",
                "withdrawn", 0, "Dropped.", List.of()));
        assertThat(decided.decision().revision()).isZero();
        assertThat(this.state(project, draft)).isEqualTo("withdrawn");
        assertThat(this.rig.decisions.list(OWNER, project.key(), draft)).singleElement()
                .satisfies(decision -> assertThat(decision.revision()).isZero());
    }

    @Test
    @DisplayName("leaving review by a plain state change closes the open round; the move's trail line tells it")
    void leavingReviewClosesRound() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        this.rig.core.states.change(OWNER, project.key(), number, "review", "draft", "Another pass.");
        assertThat(this.rig.reviews.rounds(OWNER, project.key(), number)).singleElement()
                .satisfies(round -> assertThat(round.closed()).isTrue());
        final Proposal proposal = this.rig.core.proposalRows.find(project.id(), number).orElseThrow();
        final List<TrailEntry> trail = this.rig.core.trailRows.list(proposal.id());
        assertThat(trail.getLast().kind()).isEqualTo(TrailKind.TRANSITION);
        assertThat(trail.getLast().to()).isEqualTo("draft");
    }

    @Test
    @DisplayName("a decision is refused while a hidden concern is open, and answers it when answered")
    void hiddenConcernsAnswered() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Post concern = this.rig.posts.create(DiscussionRig.someone(), project.key(), talk, new NewPost("No.",
                null, null, true));
        this.rig.posts.hide(OWNER, project.key(), talk, concern.seq(), "Off topic.");
        assertThatThrownBy(() -> this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest(
                "review", "accepted", 1, "Agreed.", List.of()))).isInstanceOfSatisfying(ApiException.class,
                refusal -> assertThat(refusal.type()).isEqualTo(ProblemType.CONCERNS_UNANSWERED));
        final var decided = this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review",
                "accepted", 1, "Agreed.", List.of(new DecisionRequest.Answer(concern.seq(), null, "Noted."))));
        assertThat(decided.decision().answers()).singleElement().satisfies(answer -> {
            assertThat(answer.post()).isEqualTo(concern.seq());
            assertThat(answer.postVersion()).isEqualTo(1);
        });
        assertThat(this.rig.posts.get(OWNER, project.key(), talk, concern.seq()).post().concern().state())
                .isEqualTo(ConcernState.OVERRULED);
    }

    @Test
    @DisplayName("a decision records the wording of the concern it answered")
    void answerKeepsPostVersion() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Actor critic = DiscussionRig.someone();
        final Post concern = this.rig.posts.create(critic, project.key(), talk, new NewPost("No.", null, null, true));
        this.rig.posts.edit(critic, project.key(), talk, concern.seq(), "No, because of the stage.", 1);
        final var decided = this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review",
                "accepted", 1, "Agreed.", List.of(new DecisionRequest.Answer(concern.seq(), null, "Noted."))));
        assertThat(decided.decision().answers().getFirst().postVersion()).isEqualTo(2);
        assertThat(this.rig.decisions.list(OWNER, project.key(), number).getFirst().answers().getFirst()
                .postVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("a settled concern and a post in a closed discussion are not edited")
    void settledPostsStay() {
        final Project project = this.closing();
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Actor critic = DiscussionRig.someone();
        final Post resolved = this.rig.posts.create(critic, project.key(), talk, new NewPost("Typo.", null, null,
                true));
        this.rig.concerns.resolve(critic, project.key(), talk, resolved.seq(), null, "Fixed.");
        assertThatThrownBy(() -> this.rig.posts.edit(critic, project.key(), talk, resolved.seq(), "Something else.",
                1)).isInstanceOf(ApiException.class);
        final Post comment = this.rig.posts.create(critic, project.key(), talk, new NewPost("Fine.", null, null,
                false));
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "rejected", 1,
                "Not now.", List.of()));
        assertThatThrownBy(() -> this.rig.posts.edit(critic, project.key(), talk, comment.seq(), "Not fine.", 1))
                .isInstanceOfSatisfying(ApiException.class, refusal ->
                        assertThat(refusal.type()).isEqualTo(ProblemType.DISCUSSION_CLOSED));
        assertThat(this.rig.posts.get(OWNER, project.key(), talk, comment.seq()).post().body()).isEqualTo("Fine.");
    }

    @Test
    @DisplayName("a post in a promoted topic is not edited")
    void promotedPostsStay() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final Actor writer = DiscussionRig.someone();
        final var topic = this.rig.discussions.open(writer, project.key(), "Typed attributes", "What if?");
        final int number = topic.discussion().discussion().number();
        this.rig.discussions.promote(writer, project.key(), number, "", null);
        assertThatThrownBy(() -> this.rig.posts.edit(writer, project.key(), number, topic.post().seq(), "Never "
                + "mind.", 1)).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.DISCUSSION_CLOSED));
    }

    @Test
    @DisplayName("every resolution of a topic keeps its note: resolving again or reopening appends a line")
    void resolutionNotesKept() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final var topic = this.rig.discussions.open(OWNER, project.key(), "Typed attributes", "What if?");
        final int number = topic.discussion().discussion().number();
        this.rig.discussions.resolve(OWNER, project.key(), number, true, "Settled in chat.");
        this.rig.discussions.resolve(OWNER, project.key(), number, false, "Not settled after all.");
        final ProjectDiscussion last = this.rig.discussions.resolve(OWNER, project.key(), number, true, "Agreed.");
        assertThat(last.discussion().resolution()).isNotNull();
        assertThat(last.discussion().resolution().note()).isEqualTo("Agreed.");
        final List<ResolutionEntry> lines = this.rig.discussions.resolutions(OWNER, project.key(), number);
        assertThat(lines).extracting(ResolutionEntry::seq).containsExactly(1, 2, 3);
        assertThat(lines).extracting(ResolutionEntry::resolved).containsExactly(true, false, true);
        assertThat(lines).extracting(ResolutionEntry::note).containsExactly("Settled in chat.",
                "Not settled after all.", "Agreed.");
        assertThatThrownBy(() -> this.database.sql("UPDATE discussion_resolution SET note = 'x'").update())
                .hasMessageContaining("never changed");
        assertThatThrownBy(() -> this.database.sql("DELETE FROM discussion_resolution").update())
                .hasMessageContaining("never changed");
    }

    @Test
    @DisplayName("marking a post as answered again keeps the earlier mark and its note")
    void addressedNotesKept() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Actor critic = DiscussionRig.someone();
        final Post concern = this.rig.posts.create(critic, project.key(), talk, new NewPost("Too vague.", null,
                null, true));
        this.rig.concerns.address(OWNER, project.key(), talk, concern.seq(), 1, "See the summary.");
        this.rig.publish(project, number, Map.of("summary", "sharper"));
        this.rig.concerns.address(OWNER, project.key(), talk, concern.seq(), 2, "Rewrote it.");
        final PostService.History history = this.rig.posts.history(OWNER, project.key(), talk, concern.seq());
        assertThat(history.post().addressed()).isNotNull();
        assertThat(history.post().addressed().note()).isEqualTo("Rewrote it.");
        assertThat(history.addressed()).extracting(Addressed::revision).containsExactly(1, 2);
        assertThat(history.addressed()).extracting(Addressed::note).containsExactly("See the summary.",
                "Rewrote it.");
        assertThatThrownBy(() -> this.database.sql("UPDATE post_addressed SET note = 'x'").update())
                .hasMessageContaining("never changed");
        assertThatThrownBy(() -> this.database.sql("DELETE FROM post_addressed").update())
                .hasMessageContaining("never changed");
    }

    @Test
    @DisplayName("a mention names only a person who may read the project; a stranger's name stays unresolved")
    void mentionsOnlyReaders() {
        final PersonId reader = new PersonId(UUID.randomUUID());
        final PersonId stranger = new PersonId(UUID.randomUUID());
        final DiscussionRig guarded = new DiscussionRig(this.database, this.transactions, new TestClock(
                DiscussionRig.start()), new Outsider(stranger));
        guarded.people.put("reader", reader);
        guarded.people.put("stranger", stranger);
        final Project project = guarded.project(Preset.SIMPLE.definition());
        final var topic = guarded.discussions.open(OWNER, project.key(), "Names", "Who reads this?");
        final int number = topic.discussion().discussion().number();
        guarded.posts.create(OWNER, project.key(), number, new NewPost("@reader and @stranger, and @nobody.", null,
                null, false));
        final Map<String, PersonId> named = new HashMap<>();
        guarded.events.stream().filter(DiscussionEvent.Mentioned.class::isInstance)
                .map(DiscussionEvent.Mentioned.class::cast)
                .forEach(mention -> named.put(mention.username(), mention.person()));
        assertThat(named).containsOnlyKeys("reader", "stranger", "nobody");
        assertThat(named.get("reader")).isEqualTo(reader);
        assertThat(named.get("stranger")).isNull();
        assertThat(named.get("nobody")).isNull();
    }

    @Test
    @DisplayName("the discussion of a proposal an agent created names the agent as its opener")
    void agentOpener() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final Actor agent = Actor.agent(OWNER.person(), "drafter");
        final int number = this.rig.core.proposals.create(agent, project.key(), "Drafted", null).proposal()
                .number();
        final ProjectDiscussion talk = this.rig.discussions.forProposal(OWNER, project.key(), number);
        assertThat(talk.discussion().createdBy()).isEqualTo(agent);
    }

    @Test
    @DisplayName("only the opener of a topic and the moderators promote it")
    void promoteNeedsOpenerOrModerator() {
        final NoModerators permissions = new NoModerators();
        final DiscussionRig limited = new DiscussionRig(this.database, this.transactions,
                new TestClock(DiscussionRig.start()), permissions);
        final Project project = limited.project(Preset.SIMPLE.definition());
        final Actor writer = DiscussionRig.someone();
        final int number = limited.discussions.open(writer, project.key(), "Typed attributes", "What if?")
                .discussion().discussion().number();
        assertThatThrownBy(() -> limited.discussions.promote(DiscussionRig.someone(), project.key(), number, "",
                null)).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.status().value()).isEqualTo(403));
        assertThat(limited.discussions.get(writer, project.key(), number).discussion().promotedTo()).isNull();
        limited.discussions.promote(writer, project.key(), number, "", null);
        assertThat(limited.discussions.get(writer, project.key(), number).discussion().promotedTo()).isNotNull();
    }

    @Test
    @DisplayName("a review round left open by an earlier move is extended only in review and an open discussion")
    void extendOnlyInReview() {
        final Project project = this.rig.project(Preset.REVIEWED.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        this.database.sql("UPDATE discussion SET phase = 'closed' WHERE project_id = :project AND number = :talk")
                .param("project", project.id()).param("talk", talk).update();
        assertThatThrownBy(() -> this.rig.reviews.extend(OWNER, project.key(), number, 1, LocalDate.of(2026, 12,
                24), "More time.")).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.DISCUSSION_CLOSED));
        this.database.sql("UPDATE discussion SET phase = 'open' WHERE project_id = :project AND number = :talk")
                .param("project", project.id()).param("talk", talk).update();
        this.database.sql("UPDATE proposal SET state = 'draft' WHERE project_id = :project AND number = :number")
                .param("project", project.id()).param("number", number).update();
        assertThatThrownBy(() -> this.rig.reviews.extend(OWNER, project.key(), number, 1, LocalDate.of(2026, 12,
                24), "More time.")).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.NOT_IN_REVIEW));
        assertThat(this.rig.reviews.rounds(OWNER, project.key(), number).getFirst().endsOn())
                .isEqualTo(LocalDate.of(2026, 12, 15));
    }

    /**
     * Creates a project whose template closes a proposal's discussion with its decision.
     *
     * @return the project
     */
    @NotNull
    private Project closing() {
        return this.rig.project(Preset.SIMPLE.definition().withDiscussion(new DiscussionRules(AfterDecision.CLOSED)));
    }

    /**
     * Reads a discussion's phase.
     *
     * @param project the project
     * @param talk    the discussion number
     * @return its phase
     */
    @NotNull
    private DiscussionPhase phase(@NotNull final Project project, final int talk) {
        return this.rig.discussions.get(OWNER, project.key(), talk).discussion().phase();
    }

    /**
     * Reads a proposal's state.
     *
     * @param project the project
     * @param number  the proposal number
     * @return its state
     */
    @NotNull
    private String state(@NotNull final Project project, final int number) {
        return this.rig.core.proposalRows.find(project.id(), number).orElseThrow().state();
    }

    /**
     * Permissions that allow everything to everyone but one outsider, who may do nothing, not even read.
     *
     * @param outsider the person refused everything
     */
    private record Outsider(@NotNull PersonId outsider) implements DiscussionPermissions {

        /**
         * Allows every action to everyone but the outsider.
         *
         * @param actor   who asks
         * @param action  the action
         * @param project the project
         * @return whether it is allowed
         */
        @Override
        public boolean allows(@Nullable final Actor actor, @NotNull final DiscussionAction action,
                              @NotNull final Project project) {
            return actor == null || !actor.person().equals(this.outsider);
        }
    }

    /**
     * Permissions that allow everything but moderation.
     */
    private static final class NoModerators implements DiscussionPermissions {

        /**
         * Creates the double.
         */
        NoModerators() {
        }

        /**
         * Allows every action but moderation.
         *
         * @param actor   who asks
         * @param action  the action
         * @param project the project
         * @return whether it is allowed
         */
        @Override
        public boolean allows(@Nullable final Actor actor, @NotNull final DiscussionAction action,
                              @NotNull final Project project) {
            return action != DiscussionAction.MODERATE;
        }
    }
}
