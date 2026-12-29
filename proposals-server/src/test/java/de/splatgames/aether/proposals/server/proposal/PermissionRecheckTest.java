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


package de.splatgames.aether.proposals.server.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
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
 * Checks that every write asks for its permission again on the project row it locks, so that a permission taken away
 * between the first check and the lock is honored and nothing is written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PermissionRecheckTest {

    /**
     * The owner of the project.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * A member who loses a permission while a write runs.
     */
    private static final Actor MEMBER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * A member who is no author of the proposal, so takes positions on it, and loses a permission while one of
     * those writes runs.
     */
    private static final Actor CRITIC = Actor.person(new PersonId(UUID.randomUUID()));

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
     * The permissions, which can be taken away after a number of checks.
     */
    private Revoking permissions;

    /**
     * The services under test.
     */
    private ProposalRig rig;

    /**
     * The project; its proposal 1 is in review with version 1, written by the member.
     */
    private Project project;

    /**
     * Creates the project and the proposal.
     */
    @BeforeEach
    void project() {
        this.permissions = new Revoking();
        this.rig = new ProposalRig(this.database, this.transactions, new TestClock(Instant.parse(
                "2026-12-17T09:00:00Z")), this.permissions);
        this.project = this.rig.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("recheck"), "Recheck",
                Visibility.PUBLIC, "RC", 3, Set.of(), Preset.SIMPLE.definition()));
        this.rig.proposals.create(MEMBER, this.project.key(), "Cache the atlas", null);
        this.rig.proposals.saveDraft(MEMBER, this.project.key(), 1, new DraftEdit(1, 1, "Cache the atlas", null,
                Map.of(), Map.of("summary", "S", "motivation", "M", "design", "D")));
        this.rig.proposals.publish(MEMBER, this.project.key(), 1, 2, "");
        this.rig.states.change(MEMBER, this.project.key(), 1, "draft", "review", "");
        this.rig.positions.set(CRITIC, this.project.key(), 1, 1, Stance.CONCERN);
    }

    /**
     * Runs a write while the given action is allowed once, at the first check, and refused at the second.
     *
     * @param action the action that is taken away
     * @param write  the write
     * @return the status of the refusal
     */
    private int refusedOnRecheck(@NotNull final ProposalAction action, @NotNull final Runnable write) {
        this.permissions.revokeAfter(action, 1);
        try {
            write.run();
        } catch (final ApiException refused) {
            assertThat(this.permissions.checks(action)).isEqualTo(2);
            return refused.status().value();
        } finally {
            this.permissions.restore();
        }
        throw new AssertionError("expected a refusal");
    }

    @Test
    @DisplayName("creating, saving, publishing, changing state, asking, taking and withdrawing a position all check "
            + "again under the lock")
    void everyWriteChecksAgain() {
        final String key = this.project.key();
        assertThat(this.refusedOnRecheck(ProposalAction.CREATE_PROPOSAL, () -> this.rig.proposals.create(MEMBER,
                key, "Second", null))).isEqualTo(403);
        assertThat(this.rig.proposalRows.find(this.project.id(), 2)).isEmpty();

        assertThat(this.refusedOnRecheck(ProposalAction.EDIT_PROPOSAL, () -> this.rig.proposals.saveDraft(MEMBER,
                key, 1, new DraftEdit(2, 1, "Taken", null, Map.of(), Map.of("summary", "X"))))).isEqualTo(403);
        assertThat(this.rig.proposalRows.find(this.project.id(), 1).orElseThrow().draftVersion()).isEqualTo(2);

        assertThat(this.refusedOnRecheck(ProposalAction.EDIT_PROPOSAL, () -> this.rig.proposals.publish(MEMBER,
                key, 1, 2, "again"))).isEqualTo(403);

        assertThat(this.refusedOnRecheck(ProposalAction.CHANGE_STATE, () -> this.rig.states.change(MEMBER, key, 1,
                "review", "draft", "Back"))).isEqualTo(403);
        assertThat(this.rig.proposalRows.find(this.project.id(), 1).orElseThrow().state()).isEqualTo("review");

        assertThat(this.refusedOnRecheck(ProposalAction.TAKE_POSITION, () -> this.rig.positions.set(CRITIC, key, 1,
                1, Stance.OBJECTION))).isEqualTo(403);
        assertThat(this.refusedOnRecheck(ProposalAction.TAKE_POSITION, () -> this.rig.positions.withdraw(CRITIC,
                key, 1, 1))).isEqualTo(403);
        assertThat(this.rig.positions.list(OWNER, key, 1, 1)).singleElement()
                .satisfies(position -> assertThat(position.stance()).isEqualTo(Stance.CONCERN));
        assertThat(this.rig.states.trail(OWNER, key, 1)).hasSize(2);
    }

    @Test
    @DisplayName("a project hidden from the writer between the check and the lock answers 404 and keeps its data")
    void hiddenMeanwhile() {
        assertThat(this.refusedOnRecheck(ProposalAction.READ, () -> this.rig.positions.set(CRITIC,
                this.project.key(), 1, 1, Stance.OBJECTION))).isEqualTo(404);
        assertThat(this.rig.positions.list(OWNER, this.project.key(), 1, 1)).singleElement()
                .satisfies(position -> assertThat(position.stance()).isEqualTo(Stance.CONCERN));
    }

    /**
     * Allows everything, except one action after a number of checks of it.
     */
    private static final class Revoking implements ProposalPermissions {

        /**
         * How often each action was checked since the last {@link #revokeAfter}.
         */
        private final Map<ProposalAction, Integer> counts = new EnumMap<>(ProposalAction.class);

        /**
         * The action that is taken away, or {@code null}.
         */
        @Nullable
        private ProposalAction revoked;

        /**
         * How many checks of it pass.
         */
        private int passing;

        /**
         * Takes an action away after a number of checks.
         *
         * @param action  the action
         * @param checks  how many checks pass
         */
        void revokeAfter(@NotNull final ProposalAction action, final int checks) {
            this.counts.clear();
            this.revoked = action;
            this.passing = checks;
        }

        /**
         * Gives every action back.
         */
        void restore() {
            this.revoked = null;
        }

        /**
         * Returns how often an action was checked since the last {@link #revokeAfter}.
         *
         * @param action the action
         * @return the count
         */
        int checks(@NotNull final ProposalAction action) {
            return this.counts.getOrDefault(action, 0);
        }

        /**
         * {@inheritDoc}
         *
         * @param actor who asks, or {@code null}
         * @return always {@code true}
         */
        @Override
        public boolean mayCreateProject(@Nullable final Actor actor) {
            return true;
        }

        /**
         * {@inheritDoc}
         *
         * @param actor   who asks, or {@code null}
         * @param action  what the person wants to do
         * @param project the project
         * @return {@code false} for the revoked action once its passing checks are used up
         */
        @Override
        public boolean allows(@Nullable final Actor actor,
                              @NotNull final ProposalAction action,
                              @NotNull final Project project) {
            final int count = this.counts.merge(action, 1, Integer::sum);
            return action != this.revoked || count <= this.passing;
        }
    }
}
