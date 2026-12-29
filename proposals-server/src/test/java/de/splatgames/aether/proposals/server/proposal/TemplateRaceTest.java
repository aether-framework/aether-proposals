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
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Races a template change against the writes it affects: a draft save, a publish, a creation, and a state change
 * against a state rename. Whichever comes first, nothing is lost: a write that passed is in the shape of the newest
 * template, a write that lost is refused with its problem type and changed nothing, and the trail tells the order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class TemplateRaceTest {

    /**
     * How often each race runs, so that both orders come up.
     */
    private static final int ROUNDS = 4;

    /**
     * How long a race waits for its writes at most.
     */
    private static final long TIMEOUT_SECONDS = 30;

    /**
     * The owner, who decides.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.fromString(
            "00000000-0000-0000-0000-0000000000e1")));

    /**
     * The texts of a filled draft under the first template version.
     */
    private static final Map<String, String> FILLED = Map.of("summary", "s", "motivation", "m", "design", "d");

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
     * Runs the two sides of a race.
     */
    private ExecutorService pool;

    /**
     * Wires the services and starts the threads.
     */
    @BeforeEach
    void start() {
        this.rig = new ProposalRig(this.database, this.transactions, new TestClock(Instant.parse(
                "2026-12-01T09:00:00Z")));
        this.pool = Executors.newFixedThreadPool(2);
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
     * Creates a project under the Reviewed template with one proposal.
     *
     * @return the project
     */
    @NotNull
    private Project project() {
        final Project project = this.rig.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("tpl"),
                "Template race", Visibility.PUBLIC, "T", 3, Set.of(), ProposalModelTest.definition(0)));
        this.rig.proposals.create(OWNER, project.key(), "Raced", null);
        return project;
    }

    /**
     * Publishes the template step to a level.
     *
     * @param project the project
     * @param level   the level, 1 to 3
     * @return the call
     */
    @NotNull
    private Callable<Object> evolve(@NotNull final Project project, final int level) {
        return () -> this.rig.projects.publishTemplate(OWNER, project.key(), level, ProposalModelTest.definition(
                level), ProposalModelTest.changes(level));
    }

    /**
     * Runs two calls at the same moment and returns each one's refusal or {@code null}.
     *
     * @param first  the first call
     * @param second the second call
     * @return per call its refusal, {@code null} if it passed
     * @throws Exception if a call fails other than with a refusal, or the wait runs out
     */
    @NotNull
    private List<ApiException> race(@NotNull final Callable<?> first, @NotNull final Callable<?> second)
            throws Exception {
        final CountDownLatch go = new CountDownLatch(1);
        final List<Future<ApiException>> futures = new ArrayList<>();
        for (final Callable<?> call : List.of(first, second)) {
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

    /**
     * Returns the type of a refusal.
     *
     * @param refusal the refusal, or {@code null}
     * @return its type, {@code null} if the call passed
     */
    @Nullable
    private static ProblemType type(@Nullable final ApiException refusal) {
        return refusal == null ? null : refusal.type();
    }

    @RepeatedTest(ROUNDS)
    @DisplayName("a draft save racing a section rename is either migrated or refused, never lost")
    void saveAgainstRename() throws Exception {
        final Project project = this.project();

        final List<ApiException> results = this.race(this.evolve(project, 1), () -> this.rig.proposals.saveDraft(
                OWNER, project.key(), 1, new DraftEdit(1, 1, "Raced", null, Map.of(), FILLED)));

        assertThat(results.get(0)).isNull();
        final ProposalContent draft = this.rig.proposals.draft(OWNER, project.key(), 1).content();
        final Proposal stored = this.rig.proposalRows.find(project.id(), 1).orElseThrow();
        if (results.get(1) == null) {
            assertThat(stored.draftVersion()).isEqualTo(2);
            assertThat(draft.sections()).containsExactlyInAnyOrderEntriesOf(Map.of("summary", "s", "motivation",
                    "m", "specification", "d"));
        } else {
            assertThat(type(results.get(1))).isEqualTo(ProblemType.TEMPLATE_CHANGED);
            assertThat(stored.draftVersion()).isEqualTo(1);
            assertThat(draft.sections()).isEmpty();
        }
    }

    @RepeatedTest(ROUNDS)
    @DisplayName("a publish racing a section rename makes one version that reads in the newest template")
    void publishAgainstRename() throws Exception {
        final Project project = this.project();
        this.rig.proposals.saveDraft(OWNER, project.key(), 1, new DraftEdit(1, 1, "Raced", null, Map.of(), FILLED));

        final List<ApiException> results = this.race(this.evolve(project, 1), () -> this.rig.proposals.publish(
                OWNER, project.key(), 1, 2, ""));

        assertThat(results).containsOnlyNulls();
        final Proposal stored = this.rig.proposalRows.find(project.id(), 1).orElseThrow();
        final List<Revision> revisions = this.rig.revisionRows.list(stored.id());
        assertThat(revisions).hasSize(1);
        final Revision revision = revisions.getFirst();
        final String key = revision.templateVersion() == 1 ? "design" : "specification";
        assertThat(revision.templateVersion()).isIn(1, 2);
        assertThat(revision.content().section(key)).isEqualTo("d");
        assertThat(this.rig.proposals.draft(OWNER, project.key(), 1).content().section("specification"))
                .isEqualTo("d");
        assertThat(type(this.attempt(() -> this.rig.proposals.publish(OWNER, project.key(), 1, 2, ""))))
                .isEqualTo(ProblemType.NOTHING_TO_PUBLISH);
    }

    @RepeatedTest(ROUNDS)
    @DisplayName("a creation racing a template change passes and records the template version it was made under")
    void createAgainstChange() throws Exception {
        final Project project = this.project();

        final List<ApiException> results = this.race(this.evolve(project, 1), () -> this.rig.proposals.create(
                OWNER, project.key(), "Second", null));

        assertThat(results).containsOnlyNulls();
        final Proposal stored = this.rig.proposalRows.find(project.id(), 2).orElseThrow();
        final List<TrailEntry> trail = this.rig.trailRows.list(stored.id());
        assertThat(trail).singleElement().satisfies(entry -> {
            assertThat(entry.kind()).isEqualTo(TrailKind.CREATED);
            assertThat(entry.templateVersion()).isIn(1, 2);
        });
        assertThat(this.rig.proposals.saveDraft(OWNER, project.key(), 2, new DraftEdit(1, 2, "Second", null,
                Map.of(), Map.of("specification", "d"))).draftVersion()).isEqualTo(2);
    }

    @RepeatedTest(ROUNDS)
    @DisplayName("a state change racing a state rename lands in one order, and the trail tells which")
    void transitionAgainstStateRename() throws Exception {
        final Project project = this.project();
        this.rig.proposals.saveDraft(OWNER, project.key(), 1, new DraftEdit(1, 1, "Raced", null, Map.of(), FILLED));
        this.rig.proposals.publish(OWNER, project.key(), 1, 2, "");
        this.rig.states.change(OWNER, project.key(), 1, "draft", "review", "");
        this.evolve(project, 1).call();
        this.evolve(project, 2).call();

        final List<ApiException> results = this.race(this.evolve(project, 3), () -> this.rig.states.change(OWNER,
                project.key(), 1, "review", "revision", "Rework the design"));

        assertThat(results.get(0)).isNull();
        final Proposal stored = this.rig.proposalRows.find(project.id(), 1).orElseThrow();
        final List<TrailEntry> trail = this.rig.trailRows.list(stored.id());
        if (results.get(1) == null) {
            assertThat(stored.state()).isEqualTo("rework");
            assertThat(trail).extracting(TrailEntry::kind).containsExactly(TrailKind.CREATED, TrailKind.TRANSITION,
                    TrailKind.TRANSITION, TrailKind.RENAMED);
            assertThat(trail.getLast().from()).isEqualTo("revision");
            assertThat(trail.getLast().to()).isEqualTo("rework");
        } else {
            assertThat(type(results.get(1))).isEqualTo(ProblemType.TRANSITION_REFUSED);
            assertThat(stored.state()).isEqualTo("review");
            assertThat(trail).extracting(TrailEntry::kind).containsExactly(TrailKind.CREATED, TrailKind.TRANSITION);
        }
    }

    /**
     * Runs a call and returns its refusal.
     *
     * @param call the call
     * @return the refusal, {@code null} if the call passed
     */
    @Nullable
    private ApiException attempt(@NotNull final Runnable call) {
        try {
            call.run();
            return null;
        } catch (final ApiException refusal) {
            return refusal;
        }
    }
}
