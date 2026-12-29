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
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs writes side by side and checks that none is lost and none overwrites another: numbers under parallel
 * creation, draft saves and publishes from the same save count, and positions racing a decision.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProposalConcurrencyTest {

    /**
     * How many writes run side by side.
     */
    private static final int PARALLEL = 8;

    /**
     * How long a test waits for its writes at most.
     */
    private static final long TIMEOUT_SECONDS = 30;

    /**
     * The owner.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.fromString(
            "00000000-0000-0000-0000-0000000000c1")));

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
     * Runs the parallel writes.
     */
    private ExecutorService pool;

    /**
     * Wires the services and starts the threads.
     */
    @BeforeEach
    void start() {
        this.rig = new ProposalRig(this.database, this.transactions, new TestClock(Instant.parse(
                "2026-12-01T09:00:00Z")));
        this.pool = Executors.newFixedThreadPool(PARALLEL);
    }

    /**
     * Stops the threads.
     *
     * @throws InterruptedException if interrupted while waiting
     */
    @AfterEach
    void stop() throws InterruptedException {
        this.pool.shutdownNow();
        assertThat(this.pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    /**
     * Creates a project under a preset.
     *
     * @param preset the preset
     * @return the project
     */
    @NotNull
    private Project project(@NotNull final Preset preset) {
        return this.rig.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("race"), "Race",
                Visibility.PUBLIC, "R", 4, Set.of(), preset.definition()));
    }

    /**
     * Runs calls at the same moment and returns each one's refusal or {@code null}.
     *
     * @param calls the calls
     * @return per call its refusal, {@code null} if it passed
     * @throws Exception if a call fails other than with a refusal, or the wait runs out
     */
    @NotNull
    private List<ApiException> race(@NotNull final List<Callable<?>> calls) throws Exception {
        final CountDownLatch go = new CountDownLatch(1);
        final List<Future<ApiException>> futures = new ArrayList<>();
        for (final Callable<?> call : calls) {
            futures.add(this.pool.submit(() -> {
                assertThat(go.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
                try {
                    call.call();
                    return null;
                } catch (final ApiException refusal) {
                    return refusal;
                }
            }));
        }
        go.countDown();
        final List<ApiException> results = new ArrayList<>();
        for (final Future<ApiException> future : futures) {
            results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
        return results;
    }

    @Test
    @DisplayName("parallel creations get the numbers 1 to n, each once")
    void numbers() throws Exception {
        final Project project = this.project(Preset.SIMPLE);
        final List<Callable<?>> calls = new ArrayList<>();
        for (int index = 0; index < PARALLEL * 2; index++) {
            final int title = index;
            calls.add(() -> this.rig.proposals.create(OWNER, project.key(), "P" + title, null));
        }

        assertThat(this.race(calls)).containsOnlyNulls();
        assertThat(this.rig.proposalRows.list(project.id(), 100)).extracting(Proposal::number)
                .containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, PARALLEL * 2)
                        .boxed().toList());
    }

    @Test
    @DisplayName("of parallel draft saves from one save count exactly one wins; the others change nothing")
    void draftSaves() throws Exception {
        final Project project = this.project(Preset.SIMPLE);
        this.rig.proposals.create(OWNER, project.key(), "Shared", null);
        final List<Callable<?>> calls = new ArrayList<>();
        for (int index = 0; index < PARALLEL; index++) {
            final String text = "Version from writer " + index;
            calls.add(() -> this.rig.proposals.saveDraft(OWNER, project.key(), 1, new DraftEdit(1, 1, "Shared",
                    null, Map.of(), Map.of("summary", text))));
        }

        final List<ApiException> results = this.race(calls);

        assertThat(results).filteredOn(result -> result == null).hasSize(1);
        assertThat(results).filteredOn(result -> result != null).allSatisfy(refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.VERSION_CONFLICT));
        final Proposal stored = this.rig.proposalRows.find(project.id(), 1).orElseThrow();
        final int winner = results.indexOf(null);
        assertThat(stored.draftVersion()).isEqualTo(2);
        assertThat(stored.draft().section("summary")).isEqualTo("Version from writer " + winner);
    }

    @Test
    @DisplayName("of parallel publishes of one draft exactly one makes a version")
    void publishes() throws Exception {
        final Project project = this.project(Preset.SIMPLE);
        this.rig.proposals.create(OWNER, project.key(), "Shared", null);
        final List<Callable<?>> calls = new ArrayList<>();
        for (int index = 0; index < PARALLEL; index++) {
            calls.add(() -> this.rig.proposals.publish(OWNER, project.key(), 1, 1, "first"));
        }

        final List<ApiException> results = this.race(calls);

        assertThat(results).filteredOn(result -> result == null).hasSize(1);
        assertThat(results).filteredOn(result -> result != null).allSatisfy(refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.NOTHING_TO_PUBLISH));
        final Proposal stored = this.rig.proposalRows.find(project.id(), 1).orElseThrow();
        assertThat(this.rig.revisionRows.list(stored.id())).extracting(Revision::number).containsExactly(1);
    }

    @Test
    @DisplayName("parallel state changes from one state: exactly one passes, and the trail holds it once")
    void stateChanges() throws Exception {
        final Project project = this.project(Preset.SIMPLE);
        this.rig.proposals.create(OWNER, project.key(), "Race", null);
        final List<Callable<?>> calls = new ArrayList<>();
        for (int index = 0; index < PARALLEL; index++) {
            calls.add(() -> this.rig.decide(OWNER, project.key(), 1, "draft", "withdrawn", "dropped"));
        }

        final List<ApiException> results = this.race(calls);

        assertThat(results).filteredOn(result -> result == null).hasSize(1);
        assertThat(results).filteredOn(result -> result != null).allSatisfy(refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.STATE_CHANGED));
        final Proposal stored = this.rig.proposalRows.find(project.id(), 1).orElseThrow();
        assertThat(this.rig.trailRows.list(stored.id())).extracting(TrailEntry::to).containsExactly("draft",
                "withdrawn");
    }

    @Test
    @DisplayName("an objection racing an acceptance either blocks it or comes after it, never both missed")
    void objectionRacesDecision() throws Exception {
        final Project project = this.project(Preset.REVIEWED);
        this.rig.proposals.create(OWNER, project.key(), "Contested", null);
        this.rig.proposals.saveDraft(OWNER, project.key(), 1, new DraftEdit(1, 1, "Contested", null, Map.of(),
                Map.of("summary", "s", "motivation", "m", "design", "d")));
        this.rig.proposals.publish(OWNER, project.key(), 1, 2, "");
        this.rig.states.change(OWNER, project.key(), 1, "draft", "review", "");
        this.rig.clock.advance(Duration.ofDays(15));
        final Actor critic = Actor.person(new PersonId(UUID.randomUUID()));

        final List<ApiException> results = this.race(List.of(
                () -> this.rig.positions.set(critic, project.key(), 1, 1, Stance.OBJECTION),
                () -> this.rig.decide(OWNER, project.key(), 1, "review", "accepted", "Agreed")));

        assertThat(results.get(0)).isNull();
        final Proposal stored = this.rig.proposalRows.find(project.id(), 1).orElseThrow();
        final List<TrailEntry> trail = this.rig.trailRows.list(stored.id());
        if (results.get(1) == null) {
            assertThat(stored.state()).isEqualTo("accepted");
            assertThat(trail.getLast().openPositions()).isEmpty();
        } else {
            assertThat(results.get(1).type()).isEqualTo(ProblemType.TRANSITION_REFUSED);
            assertThat(stored.state()).isEqualTo("review");
        }
    }
}
