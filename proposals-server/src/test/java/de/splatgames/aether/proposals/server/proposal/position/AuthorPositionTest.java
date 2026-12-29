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
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
 * Checks that the authors of a proposal take no position on it, in any state, while everybody else still does, and
 * that a position an author already held, set before they joined the authors, can still be changed and withdrawn.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AuthorPositionTest {

    /**
     * The project's owner, who is no author of the proposal.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * The author of the proposal.
     */
    private static final Actor AUTHOR = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * A reviewer, who joins the authors in one test.
     */
    private static final Actor REVIEWER = Actor.person(new PersonId(UUID.randomUUID()));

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
     * The project under the Reviewed preset; its proposal 1 is a draft with version 1.
     */
    private Project project;

    /**
     * Creates the project and a published draft.
     */
    @BeforeEach
    void draft() {
        this.rig = new ProposalRig(this.database, this.transactions, new TestClock(Instant.parse(
                "2026-12-27T09:00:00Z")));
        this.project = this.rig.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("own"), "Own",
                Visibility.PUBLIC, "OW", 3, Set.of(), Preset.REVIEWED.definition()));
        this.rig.proposals.create(AUTHOR, this.key(), "Cache the atlas", null);
        this.rig.proposals.saveDraft(AUTHOR, this.key(), 1, new DraftEdit(1, 1, "Cache the atlas", null, Map.of(),
                Map.of("summary", "The atlas is cached.", "motivation", "Loading is slow.", "design", "An LRU.")));
        this.rig.proposals.publish(AUTHOR, this.key(), 1, 2, "");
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
     * Returns the positions that count on version 1.
     *
     * @return the positions
     */
    @NotNull
    private List<Position> positions() {
        return this.rig.positions.list(OWNER, this.key(), 1, 1);
    }

    /**
     * Returns the type and status of a refusal.
     *
     * @param call the refused call
     * @return the refusal
     */
    @NotNull
    private static ApiException refusal(@NotNull final Runnable call) {
        try {
            call.run();
        } catch (final ApiException refused) {
            return refused;
        }
        throw new AssertionError("expected a refusal");
    }

    @Test
    @DisplayName("the author takes no position on their own draft nor in review; nothing is written")
    void authorRefused() {
        for (final Stance stance : Stance.values()) {
            final ApiException refused = refusal(() -> this.rig.positions.set(AUTHOR, this.key(), 1, 1, stance));
            assertThat(refused.type()).isEqualTo(ProblemType.OWN_PROPOSAL);
            assertThat(refused.status().value()).isEqualTo(403);
        }
        this.rig.states.change(AUTHOR, this.key(), 1, "draft", "review", "");

        assertThat(Objects.requireNonNull(refusal(() -> this.rig.positions.set(AUTHOR, this.key(), 1, 1,
                Stance.SUPPORT)).type())).isEqualTo(ProblemType.OWN_PROPOSAL);
        assertThat(this.positions()).isEmpty();
        assertThat(this.rig.positions.withdraw(AUTHOR, this.key(), 1, 1)).isFalse();
    }

    @Test
    @DisplayName("an older or missing version is still refused as such for the author, before the author rule")
    void versionFirst() {
        assertThat(refusal(() -> this.rig.positions.set(AUTHOR, this.key(), 1, 2, Stance.SUPPORT)).type())
                .isEqualTo(ProblemType.VERSION_NOT_FOUND);
    }

    @Test
    @DisplayName("the owner and a reviewer who are no authors take positions on the draft")
    void othersTake() {
        this.rig.positions.set(OWNER, this.key(), 1, 1, Stance.SUPPORT);
        this.rig.positions.set(REVIEWER, this.key(), 1, 1, Stance.CONCERN);

        assertThat(this.positions()).extracting(position -> position.actor().person(), Position::stance)
                .containsExactlyInAnyOrder(tuple(OWNER.person(), Stance.SUPPORT),
                        tuple(REVIEWER.person(), Stance.CONCERN));
    }

    @Test
    @DisplayName("a position held before its holder joined the authors stays, can be changed and withdrawn, and is "
            + "not taken again once withdrawn")
    void heldBeforeJoining() {
        this.rig.positions.set(REVIEWER, this.key(), 1, 1, Stance.OBJECTION);
        final UUID proposal = this.rig.proposalRows.find(this.project.id(), 1).orElseThrow().id();
        this.transactions.executeWithoutResult(status -> this.rig.proposalRows.addAuthor(proposal,
                REVIEWER.person(), Instant.parse("2026-12-27T10:00:00Z")));

        this.rig.positions.set(REVIEWER, this.key(), 1, 1, Stance.SUPPORT);
        assertThat(this.positions()).extracting(Position::stance).containsExactly(Stance.SUPPORT);

        assertThat(this.rig.positions.withdraw(REVIEWER, this.key(), 1, 1)).isTrue();
        assertThat(refusal(() -> this.rig.positions.set(REVIEWER, this.key(), 1, 1, Stance.SUPPORT)).type())
                .isEqualTo(ProblemType.OWN_PROPOSAL);
        assertThat(this.positions()).isEmpty();
    }
}
