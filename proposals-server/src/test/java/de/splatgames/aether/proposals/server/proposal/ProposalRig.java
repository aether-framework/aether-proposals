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

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import de.splatgames.aether.proposals.server.proposal.position.PositionRepository;
import de.splatgames.aether.proposals.server.proposal.position.PositionService;
import de.splatgames.aether.proposals.server.proposal.revision.RevisionRepository;
import de.splatgames.aether.proposals.server.proposal.workflow.StateMoveListener;
import de.splatgames.aether.proposals.server.proposal.workflow.StateRenames;
import de.splatgames.aether.proposals.server.proposal.workflow.StateService;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailRepository;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import de.splatgames.aether.proposals.server.testing.AllowAllPermissions;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The proposal services wired by hand on the test server's database, with a clock the test moves and permissions
 * that allow everything, so tests reach every rule of the proposal process.
 *
 * <p>Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProposalRig {

    /**
     * The clock of every service.
     */
    @NotNull
    public final TestClock clock;

    /**
     * The project service.
     */
    @NotNull
    public final ProjectService projects;

    /**
     * The proposal service.
     */
    @NotNull
    public final ProposalService proposals;

    /**
     * The state service.
     */
    @NotNull
    public final StateService states;

    /**
     * The position service.
     */
    @NotNull
    public final PositionService positions;

    /**
     * Reads proposals directly.
     */
    @NotNull
    public final ProposalRepository proposalRows;

    /**
     * Reads versions directly.
     */
    @NotNull
    public final RevisionRepository revisionRows;

    /**
     * Reads the trail directly.
     */
    @NotNull
    public final TrailRepository trailRows;

    /**
     * Reads positions directly.
     */
    @NotNull
    public final PositionRepository positionRows;

    /**
     * Reads projects directly.
     */
    @NotNull
    public final ProjectRepository projectRows;

    /**
     * The listeners that take part in every state change; a rig of a feature adds its own.
     */
    @NotNull
    public final List<StateMoveListener> stateListeners = new CopyOnWriteArrayList<>();

    /**
     * Runs the decided moves in transactions.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Wires the services.
     *
     * @param database     the test server's database
     * @param transactions its transactions
     * @param clock        the clock
     */
    public ProposalRig(@NotNull final JdbcClient database,
                       @NotNull final TransactionTemplate transactions,
                       @NotNull final TestClock clock) {
        this(database, transactions, clock, new AllowAllPermissions());
    }

    /**
     * Wires the services with given permissions.
     *
     * @param database     the test server's database
     * @param transactions its transactions
     * @param clock        the clock
     * @param permissions  decides who may do what
     */
    public ProposalRig(@NotNull final JdbcClient database,
                       @NotNull final TransactionTemplate transactions,
                       @NotNull final TestClock clock,
                       @NotNull final ProposalPermissions permissions) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.projectRows = new ProjectRepository(database);
        final TemplateStore templates = new TemplateStore(database);
        this.proposalRows = new ProposalRepository(database);
        this.revisionRows = new RevisionRepository(database);
        this.trailRows = new TrailRepository(database);
        this.positionRows = new PositionRepository(database);
        this.projects = new ProjectService(this.projectRows, templates, new StateRenames(this.proposalRows,
                this.trailRows, () -> this.stateListeners), new InvalidatedValues(this.proposalRows, templates),
                permissions, transactions, clock, event -> { });
        final ProposalLookup lookup = new ProposalLookup(this.projects, this.projectRows, this.proposalRows,
                templates);
        this.proposals = new ProposalService(lookup, this.projectRows, this.proposalRows, this.revisionRows,
                this.trailRows, transactions, clock);
        this.states = new StateService(lookup, this.proposalRows, this.revisionRows, this.positionRows,
                this.trailRows, transactions, clock, this.stateListeners);
        this.positions = new PositionService(lookup, this.positionRows, transactions, clock);
    }

    /**
     * Moves a proposal as a decision does, in a transaction of its own: decided and final states are reached this
     * way only, with every rule of a plain state change applied.
     *
     * @param actor  who decides
     * @param key    the project key
     * @param number the proposal number
     * @param from   the state the actor saw
     * @param to     the target state
     * @param reason why
     * @return the new trail entry
     */
    @NotNull
    public TrailEntry decide(@NotNull final Actor actor, @NotNull final String key, final int number,
                             @NotNull final String from, @NotNull final String to, @NotNull final String reason) {
        return Objects.requireNonNull(this.transactions.execute(status -> this.states.changeForDecision(actor, key,
                number, from, to, reason)));
    }

    /**
     * Returns a project key no other test uses.
     *
     * @param prefix the start of the key, lower-case letters
     * @return the key
     */
    @NotNull
    public static String uniqueKey(@NotNull final String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
