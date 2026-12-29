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
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostKind;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
 * Writes that race each other: posts, read markers, edits, decisions and promotions. Every race ends with all
 * accepted writes stored and every refused one leaving nothing behind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DiscussionConcurrencyTest {

    /**
     * How many calls race.
     */
    private static final int PARALLEL = 8;

    /**
     * The longest a race may take.
     */
    private static final long TIMEOUT_SECONDS = 30;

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
     * Runs the racing calls.
     */
    private ExecutorService pool;

    /**
     * Wires the services.
     */
    @BeforeEach
    void start() {
        this.rig = new DiscussionRig(this.database, this.transactions, new TestClock(DiscussionRig.start()));
        this.pool = Executors.newFixedThreadPool(PARALLEL);
    }

    /**
     * Stops the pool.
     *
     * @throws InterruptedException if interrupted while waiting
     */
    @AfterEach
    void stop() throws InterruptedException {
        this.pool.shutdownNow();
        assertThat(this.pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("parallel posts get distinct numbers without gaps and every text is stored")
    void posts() throws Exception {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final List<Callable<Post>> calls = new ArrayList<>();
        for (int index = 0; index < PARALLEL; index++) {
            final String body = "post " + index;
            final Actor author = DiscussionRig.someone();
            calls.add(() -> this.rig.posts.create(author, project.key(), talk, new NewPost(body, null, null, false)));
        }
        final List<Post> made = this.raceAll(calls);
        assertThat(made).extracting(Post::seq).containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, PARALLEL)
                .boxed().toList());
        final List<Post> stored = this.rig.posts.page(OWNER, project.key(), talk, 0, 100).posts();
        assertThat(stored).extracting(Post::body).containsExactlyInAnyOrderElementsOf(made.stream().map(Post::body)
                .toList());
        assertThat(this.rig.discussions.get(OWNER, project.key(), talk).discussion().lastSeq()).isEqualTo(PARALLEL);
    }

    @Test
    @DisplayName("parallel read markers of one person end at the furthest post")
    void readMarkers() throws Exception {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        for (int index = 0; index < PARALLEL; index++) {
            this.rig.posts.create(OWNER, project.key(), talk, new NewPost("p" + index, null, null, false));
        }
        final Actor reader = DiscussionRig.someone();
        final List<Callable<Object>> calls = new ArrayList<>();
        for (int index = 1; index <= PARALLEL; index++) {
            final int upTo = index;
            calls.add(() -> this.rig.reads.markRead(reader, project.key(), talk, upTo));
        }
        this.raceAll(calls);
        assertThat(this.rig.reads.marker(reader, project.key(), talk).lastReadSeq()).isEqualTo(PARALLEL);
        assertThat(this.rig.reads.marker(reader, project.key(), talk).unreadCount()).isZero();
    }

    @Test
    @DisplayName("of parallel edits from the same version exactly one is kept, the others are refused")
    void edits() throws Exception {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final Post post = this.rig.posts.create(OWNER, project.key(), talk, new NewPost("v1", null, null, false));
        final List<Callable<Object>> calls = new ArrayList<>();
        for (int index = 0; index < PARALLEL; index++) {
            final String body = "edit " + index;
            calls.add(() -> this.rig.posts.edit(OWNER, project.key(), talk, post.seq(), body, 1));
        }
        final List<ApiException> refusals = this.race(calls);
        assertThat(refusals).filteredOn(Objects::isNull).hasSize(1);
        assertThat(refusals).filteredOn(Objects::nonNull).allSatisfy(refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.VERSION_CONFLICT));
        assertThat(this.rig.posts.history(OWNER, project.key(), talk, post.seq()).versions()).hasSize(2)
                .first().satisfies(version -> assertThat(version.body()).isEqualTo("v1"));
    }

    @Test
    @DisplayName("of two deciders racing, exactly one decides and only one decision post exists")
    void decisions() throws Exception {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of("summary", "s"));
        final int talk = this.rig.discussionOf(project, number);
        final List<Callable<Object>> calls = new ArrayList<>();
        for (int index = 0; index < PARALLEL; index++) {
            final String to = index % 2 == 0 ? "accepted" : "rejected";
            calls.add(() -> this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review", to,
                    1, "Decided " + to, List.of())));
        }
        final List<ApiException> refusals = this.race(calls);
        assertThat(refusals).filteredOn(Objects::isNull).hasSize(1);
        assertThat(refusals).filteredOn(Objects::nonNull).allSatisfy(refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.STATE_CHANGED));
        assertThat(this.rig.decisions.list(OWNER, project.key(), number)).hasSize(1);
        assertThat(this.rig.posts.page(OWNER, project.key(), talk, 0, 100).posts())
                .filteredOn(post -> post.kind() == PostKind.DECISION).hasSize(1);
        final String state = this.rig.core.proposalRows.find(project.id(), number).orElseThrow().state();
        assertThat(this.rig.decisions.list(OWNER, project.key(), number).getFirst().to()).isEqualTo(state);
    }

    @Test
    @DisplayName("a topic promoted in parallel becomes exactly one proposal")
    void promotions() throws Exception {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int talk = this.rig.discussions.open(OWNER, project.key(), "Idea", "An idea.").discussion()
                .discussion().number();
        final List<Callable<Object>> calls = new ArrayList<>();
        for (int index = 0; index < PARALLEL; index++) {
            calls.add(() -> this.rig.discussions.promote(OWNER, project.key(), talk, "Idea", null));
        }
        final List<ApiException> refusals = this.race(calls);
        assertThat(refusals).filteredOn(Objects::isNull).hasSize(1);
        assertThat(refusals).filteredOn(Objects::nonNull).allSatisfy(refusal ->
                assertThat(refusal.type()).isEqualTo(ProblemType.ALREADY_PROMOTED));
        assertThat(this.database.sql("select count(*) from proposal where project_id = :project")
                .param("project", project.id()).query(Long.class).single()).isEqualTo(1L);
    }

    /**
     * Runs calls at once and returns their results; any failure fails the test.
     *
     * @param calls the calls
     * @param <T>   what they return
     * @return the results in call order
     * @throws Exception if a call failed
     */
    @NotNull
    private <T> List<T> raceAll(@NotNull final List<Callable<T>> calls) throws Exception {
        final List<T> results = new ArrayList<>();
        for (final Future<T> future : this.submit(calls)) {
            results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
        return results;
    }

    /**
     * Runs calls at once and returns the refusal of each, or {@code null} where it succeeded.
     *
     * @param calls the calls
     * @return the refusals in call order
     * @throws Exception if a call failed with anything but a refusal
     */
    @NotNull
    private List<ApiException> race(@NotNull final List<? extends Callable<?>> calls) throws Exception {
        final List<Callable<ApiException>> wrapped = new ArrayList<>();
        for (final Callable<?> call : calls) {
            wrapped.add(() -> {
                try {
                    call.call();
                    return null;
                } catch (final ApiException refusal) {
                    return refusal;
                }
            });
        }
        return this.raceAll(wrapped);
    }

    /**
     * Starts calls behind one gate so they run as nearly at once as possible.
     *
     * @param calls the calls
     * @param <T>   what they return
     * @return their futures
     */
    @NotNull
    private <T> List<Future<T>> submit(@NotNull final List<Callable<T>> calls) {
        final CountDownLatch gate = new CountDownLatch(1);
        final List<Future<T>> futures = new ArrayList<>();
        for (final Callable<T> call : calls) {
            futures.add(this.pool.submit(() -> {
                gate.await();
                return call.call();
            }));
        }
        gate.countDown();
        return futures;
    }
}
