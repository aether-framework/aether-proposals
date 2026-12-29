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


package de.splatgames.aether.proposals.server.proposal.position;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.proposal.workflow.HeldPosition;
import de.splatgames.aether.proposals.server.proposal.workflow.Refusal;
import de.splatgames.aether.proposals.server.proposal.workflow.RefusalReason;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks that a position counts on every later version until its holder withdraws it or takes a new one, so that a
 * trivial new version never clears an objection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class CarriedPositionsTest {

    /**
     * The owner, who decides.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * The author of the proposal.
     */
    private static final Actor AUTHOR = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * A reviewer who objects.
     */
    private static final Actor OBJECTOR = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * A reviewer with a concern.
     */
    private static final Actor DOUBTER = Actor.person(new PersonId(UUID.randomUUID()));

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
    private ProposalRig rig;

    /**
     * The project under the Reviewed preset: acceptance needs 14 days of review and no open objection.
     */
    private Project project;

    /**
     * Creates the project and a proposal in review with version 1.
     */
    @BeforeEach
    void reviewed() {
        this.rig = new ProposalRig(this.database, this.transactions, new TestClock(Instant.parse(
                "2026-12-17T09:00:00Z")));
        this.project = this.rig.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("carry"), "Carry",
                Visibility.PUBLIC, "CP", 3, Set.of(), Preset.REVIEWED.definition()));
        this.rig.proposals.create(AUTHOR, this.key(), "Cache the atlas", null);
        this.save(1, "The atlas is cached.");
        this.rig.proposals.publish(AUTHOR, this.key(), 1, 2, "");
        this.rig.states.change(AUTHOR, this.key(), 1, "draft", "review", "");
    }

    /**
     * Returns the project key.
     *
     * @return the key
     */
    @NotNull
    private String key() {
        return this.project.key();
    }

    /**
     * Saves the draft with every required section filled.
     *
     * @param draftVersion the save count the edit starts from
     * @param summary      the summary
     */
    private void save(final long draftVersion, @NotNull final String summary) {
        this.rig.proposals.saveDraft(AUTHOR, this.key(), 1, new DraftEdit(draftVersion, 1, "Cache the atlas", null,
                Map.of(), Map.of("summary", summary, "motivation", "Loading is slow.", "design", "An LRU cache.")));
    }

    /**
     * Returns the reasons a refused acceptance names.
     *
     * @return the reasons, or an empty list if the acceptance went through
     */
    @NotNull
    private List<RefusalReason> accept() {
        try {
            this.rig.decide(OWNER, this.key(), 1, "review", "accepted", "Agreed in the meeting");
            return List.of();
        } catch (final ApiException refused) {
            assertThat(refused.type()).isEqualTo(ProblemType.TRANSITION_REFUSED);
            @SuppressWarnings("unchecked")
            final List<Refusal> refusals = (List<Refusal>) refused.properties().get("refusals");
            return refusals.stream().map(Refusal::reason).toList();
        }
    }

    @Test
    @DisplayName("an objection on version 1 still blocks acceptance after version 2, until its holder withdraws it")
    void objectionSurvivesNewVersion() {
        this.rig.positions.set(OBJECTOR, this.key(), 1, 1, Stance.OBJECTION);
        this.rig.positions.set(DOUBTER, this.key(), 1, 1, Stance.CONCERN);
        this.save(2, "The atlas is cached, now with a typo fixed.");
        this.rig.proposals.publish(AUTHOR, this.key(), 1, 3, "Typo");

        assertThat(this.accept()).containsExactly(RefusalReason.OPEN_OBJECTIONS, RefusalReason.REVIEW_PERIOD);
        this.rig.clock.advance(Duration.ofDays(14));
        assertThat(this.accept()).containsExactly(RefusalReason.OPEN_OBJECTIONS);

        assertThat(this.rig.positions.list(OWNER, this.key(), 1, 2)).extracting(Position::revision,
                Position::stance).containsExactlyInAnyOrder(tuple(1, Stance.OBJECTION),
                tuple(1, Stance.CONCERN));

        assertThat(this.rig.positions.withdraw(OBJECTOR, this.key(), 1, 2)).isTrue();

        assertThat(this.accept()).isEmpty();
        final List<TrailEntry> trail = this.rig.states.trail(OWNER, this.key(), 1);
        final TrailEntry accepted = trail.getLast();
        assertThat(accepted.to()).isEqualTo("accepted");
        assertThat(accepted.revision()).isEqualTo(2);
        assertThat(accepted.openPositions()).containsExactly(new HeldPosition(DOUBTER.person(), Stance.CONCERN, 1));
        assertThat(this.rig.positions.list(OWNER, this.key(), 1, 1)).extracting(Position::stance)
                .containsExactlyInAnyOrder(Stance.OBJECTION, Stance.CONCERN);
        assertThat(this.rig.positions.list(OWNER, this.key(), 1, 2)).extracting(Position::stance)
                .containsExactly(Stance.CONCERN);
    }

    @Test
    @DisplayName("a new position on the newest version replaces the carried one there and leaves the old one on "
            + "its version")
    void newPositionReplacesCarried() {
        this.rig.positions.set(OBJECTOR, this.key(), 1, 1, Stance.OBJECTION);
        this.save(2, "Reworked after the objection.");
        this.rig.proposals.publish(AUTHOR, this.key(), 1, 3, "Reworked");

        this.rig.positions.set(OBJECTOR, this.key(), 1, 2, Stance.SUPPORT);
        this.rig.clock.advance(Duration.ofDays(14));

        assertThat(this.rig.positions.list(OWNER, this.key(), 1, 2)).extracting(Position::revision,
                Position::stance).containsExactly(tuple(2, Stance.SUPPORT));
        assertThat(this.rig.positions.list(OWNER, this.key(), 1, 1)).extracting(Position::stance)
                .containsExactly(Stance.OBJECTION);
        assertThat(this.accept()).isEmpty();
    }

    @Test
    @DisplayName("withdrawing works on the newest version only, and withdrawing nothing changes nothing")
    void withdrawRules() {
        this.rig.positions.set(OBJECTOR, this.key(), 1, 1, Stance.OBJECTION);
        this.save(2, "Second version.");
        this.rig.proposals.publish(AUTHOR, this.key(), 1, 3, "Second");

        try {
            this.rig.positions.withdraw(OBJECTOR, this.key(), 1, 1);
            throw new AssertionError("expected a refusal");
        } catch (final ApiException refused) {
            assertThat(refused.type()).isEqualTo(ProblemType.NOT_NEWEST_VERSION);
        }
        assertThat(this.rig.positions.withdraw(DOUBTER, this.key(), 1, 2)).isFalse();
        assertThat(this.rig.positionRows.list(this.rig.proposalRows.find(this.project.id(), 1).orElseThrow().id(), 2))
                .extracting(Position::stance).containsExactly(Stance.OBJECTION);
        assertThat(this.rig.positions.withdraw(OBJECTOR, this.key(), 1, 2)).isTrue();
        assertThat(this.rig.positions.withdraw(OBJECTOR, this.key(), 1, 2)).isFalse();
        assertThat(this.rig.positions.list(OWNER, this.key(), 1, 2)).isEmpty();
    }
}
