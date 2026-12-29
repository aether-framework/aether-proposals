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


package de.splatgames.aether.proposals.server.proposal.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.proposal.XipFixture;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks asking for a state change under the XINI template, where only the owner moves proposals and authors ask
 * the owner to open the review.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AskTest {

    /**
     * The owner, who decides.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * The author of the proposal.
     */
    private static final Actor AUTHOR = Actor.person(new PersonId(UUID.randomUUID()));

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
     * The XINI project; its proposal 1 is XIP-0007, written and published once by the author.
     */
    private Project project;

    /**
     * Creates the project and the proposal.
     */
    @BeforeEach
    void xini() {
        this.rig = new ProposalRig(this.database, this.transactions, new TestClock(Instant.parse(
                "2026-12-17T09:00:00Z")));
        this.project = this.rig.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("ask"), "XINI",
                Visibility.PUBLIC, "XIP", 4, Set.of(), XiniTemplate.definition()));
        final ProposalContent xip = XipFixture.xip7();
        this.rig.proposals.create(AUTHOR, this.project.key(), xip.title(), xip.group());
        this.rig.proposals.saveDraft(AUTHOR, this.project.key(), 1, new DraftEdit(1, 1, xip.title(), xip.group(),
                xip.fields(), xip.sections()));
        this.rig.proposals.publish(AUTHOR, this.project.key(), 1, 2, "");
    }

    /**
     * Returns the trail of the proposal.
     *
     * @return the entries
     */
    @NotNull
    private List<TrailEntry> trail() {
        return this.rig.states.trail(OWNER, this.project.key(), 1);
    }

    /**
     * Returns the open asks of the proposal.
     *
     * @return the asks
     */
    @NotNull
    private List<TrailEntry> open() {
        return StateService.openAsks(this.trail());
    }

    /**
     * Returns the type of a refusal.
     *
     * @param call the refused call
     * @return its problem type
     */
    @NotNull
    private static ProblemType refusal(@NotNull final Runnable call) {
        try {
            call.run();
        } catch (final ApiException refused) {
            return Objects.requireNonNull(refused.type(), refused.getMessage());
        }
        throw new AssertionError("expected a refusal");
    }

    @Test
    @DisplayName("the author cannot open the review but can ask; the ask moves nothing and stays open until the "
            + "owner acts")
    void askThenOwnerActs() {
        assertThat(refusal(() -> this.rig.states.change(AUTHOR, this.project.key(), 1, "draft", "review", "")))
                .isEqualTo(ProblemType.TRANSITION_REFUSED);

        final TrailEntry asked = this.rig.states.ask(AUTHOR, this.project.key(), 1, "draft", "review", "Ready");

        assertThat(asked.kind()).isEqualTo(TrailKind.ASKED);
        assertThat(asked.from()).isEqualTo("draft");
        assertThat(asked.to()).isEqualTo("review");
        assertThat(asked.reason()).isEqualTo("Ready");
        assertThat(asked.actor()).isEqualTo(AUTHOR);
        assertThat(asked.revision()).isEqualTo(1);
        final Proposal stored = this.rig.proposalRows.find(this.project.id(), 1).orElseThrow();
        assertThat(stored.state()).isEqualTo("draft");
        assertThat(this.open()).containsExactly(asked);
        final Located located = new Located(this.project, stored);
        assertThat(this.rig.states.options(AUTHOR, located)).filteredOn(option -> option.transition().to()
                .equals("review")).singleElement().satisfies(option -> {
                    assertThat(option.verdict().allowed()).isFalse();
                    assertThat(option.ask()).isNotNull();
                    assertThat(option.ask().allowed()).isTrue();
                });

        this.rig.states.change(OWNER, this.project.key(), 1, "draft", "review", "");

        assertThat(this.open()).isEmpty();
        assertThat(this.trail()).extracting(TrailEntry::kind).containsExactly(TrailKind.CREATED, TrailKind.ASKED,
                TrailKind.TRANSITION);
    }

    @Test
    @DisplayName("the same ask twice is refused while open; a stale state, a stranger and the owner are refused")
    void refusals() {
        this.rig.states.ask(AUTHOR, this.project.key(), 1, "draft", "review", "");

        assertThat(refusal(() -> this.rig.states.ask(AUTHOR, this.project.key(), 1, "draft", "review", "again")))
                .isEqualTo(ProblemType.ASK_OPEN);
        assertThat(refusal(() -> this.rig.states.ask(AUTHOR, this.project.key(), 1, "review", "accepted", "")))
                .isEqualTo(ProblemType.STATE_CHANGED);
        assertThat(refusal(() -> this.rig.states.ask(Actor.person(new PersonId(UUID.randomUUID())),
                this.project.key(), 1, "draft", "review", ""))).isEqualTo(ProblemType.TRANSITION_REFUSED);
        assertThat(refusal(() -> this.rig.states.ask(OWNER, this.project.key(), 1, "draft", "review", "")))
                .isEqualTo(ProblemType.TRANSITION_REFUSED);
        assertThat(this.trail()).hasSize(2);
    }

    @Test
    @DisplayName("the owner declines an ask with a reason: it closes, the author can ask again, and the decline "
            + "reaches the asker")
    void declineClosesTheAsk() {
        final List<StateAsk> told = new ArrayList<>();
        this.rig.stateListeners.add(new AskRecorder(told));
        final TrailEntry asked = this.rig.states.ask(AUTHOR, this.project.key(), 1, "draft", "review", "Ready");

        assertThat(told).singleElement().satisfies(ask -> {
            assertThat(ask.entry()).isEqualTo(asked);
            assertThat(ask.recipients()).as("the owner moves draft to review").containsExactly(OWNER.person());
        });
        assertThat(status(() -> this.rig.states.decline(OWNER, this.project.key(), 1, "review", " ")))
                .as("a decline needs a reason").isEqualTo(422);
        assertThat(refusal(() -> this.rig.states.decline(AUTHOR, this.project.key(), 1, "review", "No")))
                .as("only who could make the move declines").isEqualTo(ProblemType.TRANSITION_REFUSED);
        assertThat(refusal(() -> this.rig.states.decline(OWNER, this.project.key(), 1, "accepted", "No")))
                .as("nothing asked for accepted").isEqualTo(ProblemType.ASK_NOT_OPEN);

        final TrailEntry declined = this.rig.states.decline(OWNER, this.project.key(), 1, "review",
                "The design section is still empty.");

        assertThat(declined.kind()).isEqualTo(TrailKind.ASK_DECLINED);
        assertThat(declined.from()).isEqualTo("draft");
        assertThat(declined.to()).isEqualTo("review");
        assertThat(declined.reason()).isEqualTo("The design section is still empty.");
        assertThat(this.open()).isEmpty();
        assertThat(told).hasSize(2).last().satisfies(ask -> {
            assertThat(ask.entry()).isEqualTo(declined);
            assertThat(ask.recipients()).containsExactly(AUTHOR.person());
        });
        assertThat(refusal(() -> this.rig.states.decline(OWNER, this.project.key(), 1, "review", "Again")))
                .isEqualTo(ProblemType.ASK_NOT_OPEN);
        final TrailEntry again = this.rig.states.ask(AUTHOR, this.project.key(), 1, "draft", "review", "Filled in");
        assertThat(this.open()).containsExactly(again);
    }

    @Test
    @DisplayName("a new version keeps the ask open; only a state change or a decline ends it")
    void newVersionKeepsTheAsk() {
        final TrailEntry asked = this.rig.states.ask(AUTHOR, this.project.key(), 1, "draft", "review", "Ready");
        final ProposalContent xip = XipFixture.xip7();
        this.rig.proposals.saveDraft(AUTHOR, this.project.key(), 1, new DraftEdit(2, 1, xip.title() + " (2)",
                xip.group(), xip.fields(), xip.sections()));
        this.rig.proposals.publish(AUTHOR, this.project.key(), 1, 3, "Clearer title");

        assertThat(this.open()).containsExactly(asked);
        final Located located = new Located(this.project, this.rig.proposalRows.find(this.project.id(), 1)
                .orElseThrow());
        assertThat(this.rig.states.waitingFor(located, asked)).containsExactly(OWNER.person());

        this.rig.states.change(OWNER, this.project.key(), 1, "draft", "review", "");

        assertThat(this.open()).isEmpty();
        assertThat(refusal(() -> this.rig.states.decline(OWNER, this.project.key(), 1, "review", "Late")))
                .as("a state change ended the ask").isEqualTo(ProblemType.ASK_NOT_OPEN);
    }

    @Test
    @DisplayName("open asks: each target on its own; a decline closes only its target, a move closes all")
    void openAsksModel() {
        final List<TrailEntry> trail = List.of(
                entry(1, TrailKind.CREATED, null, "draft"),
                entry(2, TrailKind.ASKED, "draft", "review"),
                entry(3, TrailKind.ASKED, "draft", "withdrawn"),
                entry(4, TrailKind.ASK_DECLINED, "draft", "review"),
                entry(5, TrailKind.REVIEW_OPENED, "draft", "draft"));
        assertThat(StateService.openAsks(trail)).extracting(TrailEntry::seq).containsExactly(3);
        final List<TrailEntry> moved = new ArrayList<>(trail);
        moved.add(entry(6, TrailKind.TRANSITION, "draft", "review"));
        assertThat(StateService.openAsks(moved)).isEmpty();
    }

    /**
     * Returns the status of a refusal.
     *
     * @param call the refused call
     * @return its HTTP status
     */
    private static int status(@NotNull final Runnable call) {
        try {
            call.run();
        } catch (final ApiException refused) {
            return refused.status().value();
        }
        throw new AssertionError("expected a refusal");
    }

    /**
     * Returns a trail entry for the model of open asks.
     *
     * @param seq  its number
     * @param kind its kind
     * @param from the state before
     * @param to   the state after or asked for
     * @return the entry
     */
    @NotNull
    private static TrailEntry entry(final int seq, @NotNull final TrailKind kind, @Nullable final String from,
                                    @NotNull final String to) {
        return new TrailEntry(seq, kind, Instant.parse("2026-12-17T09:00:00Z"), AUTHOR, from, to, "", null, 1,
                List.of());
    }

    @Test
    @DisplayName("parallel identical asks write exactly one entry")
    void parallelAsks() throws Exception {
        final int parallel = 6;
        final ExecutorService pool = Executors.newFixedThreadPool(parallel);
        try {
            final CountDownLatch go = new CountDownLatch(1);
            final List<Future<Boolean>> results = new ArrayList<>();
            for (int index = 0; index < parallel; index++) {
                results.add(pool.submit(() -> {
                    assertThat(go.await(30, TimeUnit.SECONDS)).isTrue();
                    try {
                        this.rig.states.ask(AUTHOR, this.project.key(), 1, "draft", "review", "");
                        return true;
                    } catch (final ApiException refused) {
                        assertThat(refused.type()).isEqualTo(ProblemType.ASK_OPEN);
                        return false;
                    }
                }));
            }
            go.countDown();
            int passed = 0;
            for (final Future<Boolean> result : results) {
                passed += result.get(30, TimeUnit.SECONDS) ? 1 : 0;
            }
            assertThat(passed).isEqualTo(1);
            assertThat(this.open()).hasSize(1);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
    }

    /**
     * Keeps the asks the state service tells about and ignores the moves.
     *
     * @param told where the asks go
     */
    private record AskRecorder(@NotNull List<StateAsk> told) implements StateMoveListener {

        /**
         * Ignores a move; only the asks matter here.
         *
         * @param move the move
         */
        @Override
        public void moved(@NotNull final StateMove move) {
            // Only the asks matter here.
        }

        /**
         * Keeps the ask.
         *
         * @param ask the ask
         */
        @Override
        public void asked(@NotNull final StateAsk ask) {
            this.told.add(ask);
        }
    }
}
