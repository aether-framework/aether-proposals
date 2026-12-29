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
import de.splatgames.aether.proposals.server.discussion.anchor.AnchorPosition;
import de.splatgames.aether.proposals.server.discussion.anchor.AnchorStatus;
import de.splatgames.aether.proposals.server.discussion.anchor.Quote;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRequest;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionService;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.discussion.read.ReadMarker;
import de.splatgames.aether.proposals.server.discussion.review.ReviewRound;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The discussion of a proposal from the first post to the decision: posts, replies, quotes, concerns, review rounds,
 * read markers and the decision with its trail line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DiscussionFlowTest {

    /**
     * The sections of the first version.
     */
    private static final Map<String, String> FIRST = Map.of("summary", "Attributes are inert data on a declaration.",
            "motivation", "A library cannot retire a type today.", "design", "Written `#[name(args)]` on the line "
                    + "before the declaration.");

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
    @DisplayName("every proposal has its discussion from the start")
    void proposalHasDiscussion() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.core.proposals.create(OWNER, project.key(), "Typed", null).proposal().number();
        final ProjectDiscussion found = this.rig.discussions.forProposal(OWNER, project.key(), number);
        assertThat(found.discussion().proposalNumber()).isEqualTo(number);
        assertThat(found.discussion().lastSeq()).isZero();
    }

    @Test
    @DisplayName("posts, replies and edits keep every wording; a reply to a reply joins the same thread")
    void postsAndReplies() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, FIRST);
        final int talk = this.rig.discussionOf(project, number);
        final Actor critic = DiscussionRig.someone();
        final Post first = this.rig.posts.create(critic, project.key(), talk, new NewPost("Why not `@name`?", null,
                null, false));
        final Post reply = this.rig.posts.create(OWNER, project.key(), talk, new NewPost("It clashes.", first.seq(),
                null, false));
        final Post deeper = this.rig.posts.create(critic, project.key(), talk, new NewPost("Deeper", reply.seq(), null,
                false));
        assertThat(reply.replyTo()).isEqualTo(first.seq());
        assertThat(deeper.replyTo()).isEqualTo(first.seq());
        assertThatThrownBy(() -> this.rig.posts.create(critic, project.key(), talk, new NewPost("Nowhere", 99, null,
                false))).isInstanceOf(ApiException.class);

        final Post edited = this.rig.posts.edit(critic, project.key(), talk, first.seq(), "Why not `@name`, as in 0.1?",
                1);
        assertThat(edited.version()).isEqualTo(2);
        assertThatThrownBy(() -> this.rig.posts.edit(critic, project.key(), talk, first.seq(), "lost?", 1))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.VERSION_CONFLICT));
        assertThatThrownBy(() -> this.rig.posts.edit(OWNER, project.key(), talk, first.seq(), "not mine", 2))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.NOT_THE_AUTHOR));
        final PostService.History history = this.rig.posts.history(critic, project.key(), talk, first.seq());
        assertThat(history.versions()).extracting(version -> version.body()).containsExactly("Why not `@name`?",
                "Why not `@name`, as in 0.1?");
        assertThat(this.rig.events).filteredOn(DiscussionEvent.PostCreated.class::isInstance).hasSize(3);
    }

    @Test
    @DisplayName("a quote follows its sentence through edits around it, and into another section")
    void quoteFollows() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, FIRST);
        final int talk = this.rig.discussionOf(project, number);
        final Post quoted = this.rig.posts.create(OWNER, project.key(), talk, new NewPost("Which library?", null,
                new Quote("motivation", 1, "cannot retire a type", null), false));
        assertThat(quoted.anchor()).isNotNull();
        this.rig.publish(project, number, Map.of("summary", FIRST.get("summary"), "motivation", "Four gaps. A "
                + "library cannot retire a type today.", "design", FIRST.get("design")));

        final ProjectDiscussion found = this.rig.discussions.get(OWNER, project.key(), talk);
        final Located located = this.rig.posts.located(found, "quote");
        final AnchorPosition position = this.rig.anchors.positions(located, Map.of(quoted.id(), quoted.anchor()))
                .get(quoted.id());
        assertThat(position.status()).isEqualTo(AnchorStatus.UNCHANGED);
        assertThat(position.revision()).isEqualTo(2);
        assertThat(position.start()).isEqualTo(quoted.anchor().start() + "Four gaps. ".length());
        assertThat(position.text()).isEqualTo("cannot retire a type");

        this.rig.publish(project, number, Map.of("summary", FIRST.get("summary") + " A library cannot retire a type "
                + "today.", "motivation", "Four gaps.", "design", FIRST.get("design")));
        final ProjectDiscussion again = this.rig.discussions.get(OWNER, project.key(), talk);
        final AnchorPosition moved = this.rig.anchors.positions(this.rig.posts.located(again, "quote"),
                Map.of(quoted.id(), quoted.anchor())).get(quoted.id());
        assertThat(moved.status()).isEqualTo(AnchorStatus.MOVED);
        assertThat(moved.section()).isEqualTo("summary");
        assertThat(moved.revision()).isEqualTo(3);
    }

    @Test
    @DisplayName("a concern blocks the decision until it is answered, and the answer overrules it")
    void concernAndDecision() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, FIRST);
        final int talk = this.rig.discussionOf(project, number);
        final Actor critic = DiscussionRig.someone();
        final Post concern = this.rig.posts.create(critic, project.key(), talk, new NewPost("This breaks `@name`.",
                null, null, true));
        final DecisionRequest bare = new DecisionRequest("review", "accepted", 1, "Agreed in the meeting.",
                List.of());
        assertThatThrownBy(() -> this.rig.decisions.decide(OWNER, project.key(), number, bare))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.CONCERNS_UNANSWERED));
        assertThat(this.rig.core.proposalRows.find(project.id(), number).orElseThrow().state()).isEqualTo("review");

        final DecisionService.Decided decided = this.rig.decisions.decide(OWNER, project.key(), number,
                new DecisionRequest("review", "accepted", 1, "Agreed in the meeting.", List.of(
                        new DecisionRequest.Answer(concern.seq(), null, "The old spelling keeps working."))));
        assertThat(decided.decision().answers()).hasSize(1);
        assertThat(this.rig.core.proposalRows.find(project.id(), number).orElseThrow().state())
                .isEqualTo("accepted");
        final Post overruled = this.rig.posts.get(OWNER, project.key(), talk, concern.seq()).post();
        assertThat(overruled.concern().state()).isEqualTo(ConcernState.OVERRULED);
        assertThat(overruled.body()).isEqualTo("This breaks `@name`.");

        final Post later = this.rig.posts.create(critic, project.key(), talk, new NewPost("Fine.", null, null,
                false));
        assertThat(later.afterDecision()).isTrue();
        assertThat(this.rig.events).filteredOn(DiscussionEvent.DecisionMade.class::isInstance).hasSize(1);
    }

    @Test
    @DisplayName("a concern resolved by its raiser no longer blocks; nobody else may resolve it")
    void concernResolved() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, FIRST);
        final int talk = this.rig.discussionOf(project, number);
        final Actor critic = DiscussionRig.someone();
        final Post concern = this.rig.posts.create(critic, project.key(), talk, new NewPost("Unclear.", null, null,
                true));
        assertThatThrownBy(() -> this.rig.concerns.resolve(OWNER, project.key(), talk, concern.seq(), 1, ""))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.NOT_THE_AUTHOR));
        this.rig.concerns.address(OWNER, project.key(), talk, concern.seq(), 1, "See the design.");
        final Post resolved = this.rig.concerns.resolve(critic, project.key(), talk, concern.seq(), 1, "Clear now.");
        assertThat(resolved.concern().state()).isEqualTo(ConcernState.RESOLVED);
        assertThat(resolved.concern().revision()).isEqualTo(1);
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "accepted", 1, "Done.",
                List.of()));
    }

    @Test
    @DisplayName("a resolved concern is reopened by its raiser or a moderator and blocks again; nobody else reopens it")
    void concernReopened() {
        // Only the owner moderates here, so a stranger is refused as in a real project.
        final DiscussionRig rig = new DiscussionRig(this.database, this.transactions,
                new TestClock(DiscussionRig.start()), (actor, action, project) -> action != DiscussionAction.MODERATE
                || (actor != null && project.owner().equals(actor.person())));
        final Project project = rig.project(Preset.SIMPLE.definition());
        final int number = rig.proposalInReview(project, FIRST);
        final int talk = rig.discussionOf(project, number);
        final Actor critic = DiscussionRig.someone();
        final Actor stranger = DiscussionRig.someone();
        final Post concern = rig.posts.create(critic, project.key(), talk, new NewPost("Unclear.", null, null,
                true));
        assertThatThrownBy(() -> rig.concerns.reopen(critic, project.key(), talk, concern.seq()))
                .as("an open concern is not reopened")
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.status().value())
                        .isEqualTo(409));
        rig.concerns.resolve(critic, project.key(), talk, concern.seq(), 1, "Clear now.");
        assertThatThrownBy(() -> rig.concerns.reopen(stranger, project.key(), talk, concern.seq()))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.NOT_THE_AUTHOR));
        final Post reopened = rig.concerns.reopen(critic, project.key(), talk, concern.seq());
        assertThat(reopened.concern().state()).isEqualTo(ConcernState.OPEN);
        assertThat(reopened.concern().note()).isEmpty();
        assertThat(reopened.concern().by()).isNull();
        assertThat(reopened.body()).as("the post itself is kept").isEqualTo("Unclear.");
        assertThatThrownBy(() -> rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest(
                "review", "accepted", 1, "Done.", List.of())))
                .as("a reopened concern needs an answer again")
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.CONCERNS_UNANSWERED));
        rig.concerns.resolve(critic, project.key(), talk, concern.seq(), 1, "Clear after all.");
        final Post byModerator = rig.concerns.reopen(OWNER, project.key(), talk, concern.seq());
        assertThat(byModerator.concern().state()).isEqualTo(ConcernState.OPEN);
        rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "accepted", 1, "Done.",
                List.of(new DecisionRequest.Answer(concern.seq(), null, "Covered by the design."))));
        assertThatThrownBy(() -> rig.concerns.reopen(critic, project.key(), talk, concern.seq()))
                .as("a concern a decision overruled stays with that decision")
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.status().value())
                        .isEqualTo(409));
        assertThat(rig.posts.get(critic, project.key(), talk, concern.seq()).post().concern().state())
                .isEqualTo(ConcernState.OVERRULED);
    }

    @Test
    @DisplayName("moving to review opens the round on the template's minimum time; extending moves the guard too")
    void reviewRound() {
        final Project project = this.rig.project(Preset.REVIEWED.definition());
        final int number = this.rig.proposalInReview(project, FIRST);
        final LocalDate today = LocalDate.of(2026, 12, 1);
        final ReviewRound round = this.rig.reviews.rounds(OWNER, project.key(), number).getFirst();
        assertThat(round.closed()).isFalse();
        assertThat(round.postSeq()).as("an opened round tells nobody by a post").isNull();
        assertThat(round.revision()).isEqualTo(1);
        assertThat(round.openedBy()).isEqualTo(OWNER);
        assertThat(round.endsOn()).as("the minimum review time of the Reviewed template").isEqualTo(today
                .plusDays(14));
        assertThat(round.endsAt()).isEqualTo(DiscussionRig.start().plus(Duration.ofDays(14)));

        final ReviewRound extended = this.rig.reviews.extend(OWNER, project.key(), number, round.round(),
                today.plusDays(21), "Holidays.");
        assertThat(extended.endsOn()).isEqualTo(today.plusDays(21));
        assertThat(extended.endsAt()).isEqualTo(DiscussionRig.start().plus(Duration.ofDays(21)));
        assertThat(extended.extensions()).hasSize(1);
        assertThatThrownBy(() -> this.rig.reviews.extend(OWNER, project.key(), number, round.round(),
                today.plusDays(17), "Shorter")).isInstanceOf(ApiException.class);

        this.rig.clock.advance(Duration.ofDays(15));
        assertThatThrownBy(() -> this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest(
                "review", "accepted", 1, "Done.", List.of())))
                .as("the extension holds the decision as long as it holds the round").isInstanceOf(ApiException.class);
        this.rig.clock.advance(Duration.ofDays(6));
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "accepted", 1, "Done.",
                List.of()));
        assertThat(this.rig.reviews.rounds(OWNER, project.key(), number)).singleElement()
                .satisfies(closed -> assertThat(closed.closed()).isTrue());
        final List<TrailEntry> trail = this.rig.core.trailRows.list(this.rig.core.proposalRows.find(project.id(),
                number).orElseThrow().id());
        assertThat(trail).extracting(TrailEntry::kind).contains(TrailKind.REVIEW_EXTENDED)
                .doesNotContain(TrailKind.REVIEW_OPENED);
        assertThat(trail.getLast().to()).isEqualTo("accepted");
    }

    @Test
    @DisplayName("a state without a minimum review time has a round that cannot be extended")
    void reviewRoundWithoutMinimum() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, FIRST);
        final ReviewRound round = this.rig.reviews.rounds(OWNER, project.key(), number).getFirst();
        assertThat(round.closed()).isFalse();
        assertThat(round.endsAt()).isNull();
        assertThatThrownBy(() -> this.rig.reviews.extend(OWNER, project.key(), number, round.round(),
                LocalDate.of(2026, 12, 9), "More time.")).isInstanceOfSatisfying(ApiException.class, refusal ->
                assertThat(refusal.status().value()).isEqualTo(409));
    }

    @Test
    @DisplayName("read markers count others' posts and only move forward")
    void readMarkers() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, FIRST);
        final int talk = this.rig.discussionOf(project, number);
        final Actor reader = DiscussionRig.someone();
        this.rig.posts.create(OWNER, project.key(), talk, new NewPost("one", null, null, false));
        this.rig.posts.create(OWNER, project.key(), talk, new NewPost("two", null, null, false));
        this.rig.posts.create(reader, project.key(), talk, new NewPost("mine", null, null, false));
        ReadMarker marker = this.rig.reads.marker(reader, project.key(), talk);
        assertThat(marker.unreadCount()).isEqualTo(2);
        assertThat(marker.firstUnreadSeq()).isEqualTo(1);
        marker = this.rig.reads.markRead(reader, project.key(), talk, 2);
        assertThat(marker.unreadCount()).isZero();
        marker = this.rig.reads.markRead(reader, project.key(), talk, 1);
        assertThat(marker.lastReadSeq()).isEqualTo(2);
        assertThatThrownBy(() -> this.rig.reads.markRead(reader, project.key(), talk, 99))
                .isInstanceOf(ApiException.class);
    }

    @Test
    @DisplayName("a hidden post keeps its text, leaves a trace and comes back on restore")
    void moderation() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, FIRST);
        final int talk = this.rig.discussionOf(project, number);
        final Actor troll = DiscussionRig.someone();
        final Post post = this.rig.posts.create(troll, project.key(), talk, new NewPost("Rude words", null, null,
                false));
        final Post hidden = this.rig.posts.hide(OWNER, project.key(), talk, post.seq(), "Off topic.");
        assertThat(hidden.hidden()).isNotNull();
        assertThat(hidden.body()).isEqualTo("Rude words");
        assertThatThrownBy(() -> this.rig.posts.edit(troll, project.key(), talk, post.seq(), "x", 1))
                .isInstanceOf(ApiException.class);
        final Post restored = this.rig.posts.restore(OWNER, project.key(), talk, post.seq(), "");
        assertThat(restored.hidden()).isNull();
        assertThat(this.rig.posts.history(OWNER, project.key(), talk, post.seq()).moderation()).hasSize(2);
    }

    @Test
    @DisplayName("a topic becomes a proposal once; the second promotion is refused and the topic takes no posts")
    void promotion() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final DiscussionService.Opened topic = this.rig.discussions.open(OWNER, project.key(), "Attributes?",
                "Should XINI have attributes?");
        final int talk = topic.discussion().discussion().number();
        final DiscussionService.Promoted promoted = this.rig.discussions.promote(OWNER, project.key(), talk,
                "Attributes", null);
        assertThat(promoted.topic().discussion().promotedToNumber()).isEqualTo(promoted.proposal().proposal()
                .number());
        final ProjectDiscussion child = this.rig.discussions.forProposal(OWNER, project.key(),
                promoted.proposal().proposal().number());
        assertThat(child.discussion().originNumber()).isEqualTo(talk);
        assertThatThrownBy(() -> this.rig.discussions.promote(OWNER, project.key(), talk, "Again", null))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.ALREADY_PROMOTED));
        assertThatThrownBy(() -> this.rig.posts.create(OWNER, project.key(), talk, new NewPost("more", null, null,
                false))).isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.DISCUSSION_CLOSED));
    }
}
