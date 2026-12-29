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

import de.splatgames.aether.proposals.server.discussion.concern.Concern;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionAnswer;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRequest;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionService;
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks that a decision needs no fresh answer for a concern an author already marked as answered: without one of
 * the decider's, the author's note, or a sentence naming the version, stands as the answer, while a concern nobody
 * answered still blocks the decision and leaves everything as it was.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AnsweredConcernDecisionTest {

    /**
     * The database of the test server.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Its transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

    /**
     * The services under test.
     */
    private DiscussionRig rig;

    /**
     * The project under the Simple preset, owned by {@link DiscussionRig#OWNER}, who writes and decides.
     */
    private Project project;

    /**
     * The proposal in review, with version 1.
     */
    private int number;

    /**
     * Its discussion.
     */
    private int talk;

    /**
     * Creates the rig, the project and the proposal in review.
     */
    @BeforeEach
    void start() {
        this.rig = new DiscussionRig(this.database, this.transactions, new TestClock(DiscussionRig.start()));
        this.project = this.rig.project(Preset.SIMPLE.definition());
        this.number = this.rig.proposalInReview(this.project, Map.of("summary", "s"));
        this.talk = this.rig.discussionOf(this.project, this.number);
    }

    /**
     * Raises a concern as somebody else.
     *
     * @param words the words of the post
     * @return the post
     */
    @NotNull
    private Post concern(@NotNull final String words) {
        return this.rig.posts.create(DiscussionRig.someone(), this.project.key(), this.talk, new NewPost(words, null,
                null, true));
    }

    /**
     * Marks a concern as answered in version 1, as the author.
     *
     * @param post the concern post
     * @param note the author's note, may be empty
     */
    private void mark(@NotNull final Post post, @NotNull final String note) {
        this.rig.concerns.address(OWNER, this.project.key(), this.talk, post.seq(), 1, note);
    }

    /**
     * Accepts the proposal with the given answers.
     *
     * @param answers the answers
     * @return the decision
     */
    @NotNull
    private DecisionService.Decided accept(@NotNull final List<DecisionRequest.Answer> answers) {
        return this.rig.decisions.decide(OWNER, this.project.key(), this.number, new DecisionRequest("review",
                "accepted", 1, "Agreed.", answers));
    }

    /**
     * Returns the answer a decision gave to a concern post.
     *
     * @param decided the decision
     * @param post    the concern post
     * @return the answer
     */
    @NotNull
    private static String answerTo(@NotNull final DecisionService.Decided decided, @NotNull final Post post) {
        return decided.decision().answers().stream().filter(answer -> Objects.equals(answer.post(), post.seq()))
                .map(DecisionAnswer::answer).findFirst().orElseThrow();
    }

    /**
     * Returns the settled concern of a post as stored.
     *
     * @param post the post
     * @return its concern
     */
    @NotNull
    private Concern stored(@NotNull final Post post) {
        return Objects.requireNonNull(this.rig.posts.get(OWNER, this.project.key(), this.talk, post.seq()).post()
                .concern());
    }

    @Test
    @DisplayName("without an answer of the decider's, the author's note answers the concern and overrules it")
    void authorsNoteStands() {
        final Post concern = this.concern("The cache never shrinks.");
        this.mark(concern, "Eviction is in the design.");

        final DecisionService.Decided decided = this.accept(List.of());

        assertThat(answerTo(decided, concern)).isEqualTo("Eviction is in the design.");
        assertThat(this.stored(concern).state()).isEqualTo(ConcernState.OVERRULED);
        assertThat(this.stored(concern).note()).isEqualTo("Eviction is in the design.");
    }

    @Test
    @DisplayName("a mark without a note answers with the version it names; a blank answer counts as none")
    void markWithoutNote() {
        final Post concern = this.concern("The cache never shrinks.");
        this.mark(concern, "");

        final DecisionService.Decided decided = this.accept(List.of(new DecisionRequest.Answer(concern.seq(), null,
                "   ")));

        assertThat(answerTo(decided, concern)).isEqualTo("Answered in version 1.");
    }

    @Test
    @DisplayName("the decider's own answer wins over the author's note")
    void decidersAnswerWins() {
        final Post concern = this.concern("The cache never shrinks.");
        this.mark(concern, "Eviction is in the design.");

        final DecisionService.Decided decided = this.accept(List.of(new DecisionRequest.Answer(concern.seq(), null,
                "Accepted with a size limit.")));

        assertThat(answerTo(decided, concern)).isEqualTo("Accepted with a size limit.");
    }

    @Test
    @DisplayName("a concern nobody answered still blocks the decision, named alone, and nothing changes")
    void unansweredStillBlocks() {
        final Post answered = this.concern("The cache never shrinks.");
        final Post open = this.concern("What about memory on phones?");
        this.mark(answered, "Eviction is in the design.");

        assertThatThrownBy(() -> this.accept(List.of())).isInstanceOfSatisfying(ApiException.class, refusal -> {
            assertThat(refusal.type()).isEqualTo(ProblemType.CONCERNS_UNANSWERED);
            assertThat(refusal.properties()).containsEntry("posts", List.of(open.seq()));
        });

        assertThat(this.rig.core.proposalRows.find(this.project.id(), this.number).orElseThrow().state())
                .isEqualTo("review");
        assertThat(this.stored(answered).state()).isEqualTo(ConcernState.OPEN);
        assertThat(this.stored(open).state()).isEqualTo(ConcernState.OPEN);
        assertThat(this.rig.decisions.list(OWNER, this.project.key(), this.number)).isEmpty();
    }
}
