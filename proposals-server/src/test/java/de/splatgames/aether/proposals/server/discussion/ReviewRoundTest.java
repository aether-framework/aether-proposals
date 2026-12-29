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

import de.splatgames.aether.proposals.server.discussion.decision.DecisionRequest;
import de.splatgames.aether.proposals.server.discussion.review.ReviewRound;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks that a review round opens and closes with the review state, whoever moves the proposal and however, and
 * that proposals left in review without a round get one without losing anything.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ReviewRoundTest {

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
    @DisplayName("an agent's move into review opens the round in the agent's name, marked as the agent's")
    void agentOpens() {
        final Project project = this.rig.project(Preset.REVIEWED.definition());
        final int number = this.rig.core.proposals.create(OWNER, project.key(), "Typed attributes", null).proposal()
                .number();
        this.rig.publish(project, number, Map.of("summary", "S.", "motivation", "M.", "design", "D."));
        final Actor agent = Actor.agent(OWNER.person(), "Claude");
        this.rig.core.states.change(agent, project.key(), number, "draft", "review", "");
        final ReviewRound round = this.rig.reviews.rounds(OWNER, project.key(), number).getFirst();
        assertThat(round.openedBy()).isEqualTo(agent);
        assertThat(round.openedBy().agent()).isEqualTo("Claude");
        assertThat(round.closed()).isFalse();
    }

    @Test
    @DisplayName("every entry into review opens exactly one round and every exit closes it; nothing is removed")
    void oneOpenRoundPerStay() {
        final Project project = this.rig.project(Preset.REVIEWED.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", "revision", 1,
                "Changes first.", List.of()));
        assertThat(this.rounds(project, number)).extracting(ReviewRound::closed).containsExactly(true);
        this.rig.clock.advance(Duration.ofDays(2));
        this.rig.core.states.change(OWNER, project.key(), number, "revision", "review", "");
        final List<ReviewRound> rounds = this.rounds(project, number);
        assertThat(rounds).extracting(ReviewRound::closed).containsExactly(true, false);
        assertThat(rounds.getLast().openedAt()).isEqualTo(DiscussionRig.start().plus(Duration.ofDays(2)));
        assertThat(rounds.getLast().endsOn()).as("the minimum time counts anew from the second entry")
                .isEqualTo(LocalDate.of(2026, 12, 17));
    }

    @Test
    @DisplayName("a proposal in review without a round gets one from the moment it entered, in the name of whoever "
            + "moved it; an open round outside review closes; a second pass changes nothing")
    void reconcileBringsRoundsInStep() {
        final Project project = this.rig.project(Preset.REVIEWED.definition());
        final int missing = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int stray = this.rig.proposalInReview(project, Map.of("summary", "t"));
        final Instant entered = this.proposal(project, missing).stateEnteredAt();
        this.database.sql("DELETE FROM review_round WHERE discussion_id = (SELECT id FROM discussion "
                + "WHERE proposal_id = ?)").param(this.proposal(project, missing).id()).update();
        this.database.sql("UPDATE proposal SET state = 'revision' WHERE id = ?")
                .param(this.proposal(project, stray).id()).update();
        this.rig.clock.advance(Duration.ofDays(3));

        assertThat(this.rig.reviews.reconcile(project)).isEqualTo(2);

        final ReviewRound opened = this.rounds(project, missing).getFirst();
        assertThat(opened.closed()).isFalse();
        assertThat(opened.openedAt()).isEqualTo(entered);
        assertThat(opened.openedBy()).isEqualTo(OWNER);
        assertThat(opened.revision()).isEqualTo(1);
        assertThat(opened.endsAt()).isEqualTo(entered.plus(Duration.ofDays(14)));
        assertThat(this.rounds(project, stray)).as("the stray round is closed, not removed").singleElement()
                .satisfies(round -> assertThat(round.closed()).isTrue());
        assertThat(this.rig.reviews.reconcile(project)).isZero();
    }

    /**
     * Reads the rounds of a proposal.
     *
     * @param project the project
     * @param number  the proposal number
     * @return the rounds, oldest first
     */
    @NotNull
    private List<ReviewRound> rounds(@NotNull final Project project, final int number) {
        return this.rig.reviews.rounds(OWNER, project.key(), number);
    }

    /**
     * Reads a proposal.
     *
     * @param project the project
     * @param number  the proposal number
     * @return the proposal
     */
    @NotNull
    private Proposal proposal(@NotNull final Project project, final int number) {
        return this.rig.core.proposalRows.find(project.id(), number).orElseThrow();
    }
}
