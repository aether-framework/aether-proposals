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

package de.splatgames.aether.proposals.server.notification;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.notification.delivery.NotificationWorker;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Random sequences of watching, posting, mentioning and reading, checked against a model of the inbox after every
 * step.
 *
 * <p>The model holds every person's subscriptions and inbox entries. After every third step the test compares every
 * person's inbox from the API with the model, and checks against the database that no person was ever counted a post
 * of their own. A failure names the seed and the steps so far.
 *
 * <p>The number of seeds comes from {@code proposals.seeds}: a number, or {@code all} for {@value #ALL_SEEDS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class InboxModelTest {

    /**
     * How many seeds run by default.
     */
    private static final int DEFAULT_SEEDS = 3;

    /**
     * How many seeds run with {@code all}.
     */
    private static final int ALL_SEEDS = 60;

    /**
     * How many steps a sequence takes.
     */
    private static final int STEPS = 24;

    /**
     * The levels a person can choose.
     */
    private static final List<String> LEVELS = List.of("all", "important", "none");

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * The account rows.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * The notification worker, drained after every change.
     */
    @Autowired
    private NotificationWorker worker;

    /**
     * Returns the seeds to run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random sequences of posts, mentions, edits, hides and watches keep the inbox equal to the model")
    void randomSequences(final long seed) throws IOException {
        final Random random = new Random(seed);
        final NotificationRig rig = new NotificationRig(this.port, this.accounts, this.rows, this.database,
                this.worker);
        final List<UUID> people = List.of(rig.person(), rig.person(), rig.person(), rig.person());
        final String project = rig.project(people.getFirst(), "public");
        final UUID projectId = this.database.sql("SELECT id FROM project WHERE key = ?").param(project)
                .query(UUID.class).single();
        final Model model = new Model();
        // Whoever creates a project watches all of it from the start.
        model.subscriptions.put(new Watch(people.getFirst(), 0), "all");
        final List<Integer> topics = new ArrayList<>();
        for (int index = 0; index < 2; index++) {
            final int topic = rig.topic(project, people.getFirst(), "Topic " + index);
            topics.add(topic);
            model.post(people.getFirst(), topic, 1, null);
        }
        final List<String> steps = new ArrayList<>();
        final List<Written> written = new ArrayList<>();
        for (int step = 0; step < STEPS; step++) {
            final UUID person = people.get(random.nextInt(people.size()));
            final int topic = topics.get(random.nextInt(topics.size()));
            final int choice = random.nextInt(100);
            if (choice < 15) {
                final String level = LEVELS.get(random.nextInt(LEVELS.size()));
                rig.watch(person, project, "project", 0, level);
                model.subscriptions.put(new Watch(person, 0), level);
                steps.add(people.indexOf(person) + " watches the project: " + level);
            } else if (choice < 30) {
                final String level = LEVELS.get(random.nextInt(LEVELS.size()));
                rig.watch(person, project, "discussion", topic, level);
                model.subscriptions.put(new Watch(person, topic), level);
                steps.add(people.indexOf(person) + " watches topic " + topic + ": " + level);
            } else if (choice < 38) {
                rig.expect(204, "DELETE", "/api/v1/notifications/subscriptions/" + project + "/discussion/" + topic,
                        person, null);
                model.subscriptions.remove(new Watch(person, topic));
                steps.add(people.indexOf(person) + " unwatches topic " + topic);
            } else if (choice < 48) {
                rig.expect(200, "POST", "/api/v1/notifications/inbox/read-all", person, null);
                model.readAll(person);
                steps.add(people.indexOf(person) + " reads all");
            } else if (choice < 54 && !written.isEmpty()) {
                final Written post = written.get(random.nextInt(written.size()));
                if (post.hidden) {
                    continue;
                }
                rig.expect(200, "PUT", "/api/v1/projects/" + project + "/discussions/" + post.topic + "/posts/"
                        + post.seq, post.author, Map.of("body", "Edited in step " + step + ".", "version",
                        post.version));
                post.version++;
                steps.add(people.indexOf(post.author) + " edits " + post.seq + " in topic " + post.topic);
            } else if (choice < 58 && !written.isEmpty()) {
                final Written post = written.get(random.nextInt(written.size()));
                if (post.hidden) {
                    continue;
                }
                rig.expect(200, "POST", "/api/v1/projects/" + project + "/discussions/" + post.topic + "/posts/"
                        + post.seq + "/hide", people.getFirst(), Map.of("reason", "Step " + step + "."));
                post.hidden = true;
                steps.add("the owner hides " + post.seq + " in topic " + post.topic);
            } else {
                final UUID named = random.nextInt(4) == 0 ? people.get(random.nextInt(people.size())) : null;
                final String body = named == null ? "Step " + step + "." : "Step " + step + " for @"
                        + rig.username(named) + " please";
                final int seq = rig.post(project, topic, person, body);
                written.add(new Written(topic, seq, person));
                model.post(person, topic, seq, named);
                steps.add(people.indexOf(person) + " posts " + seq + " in topic " + topic
                        + (named == null ? "" : " naming " + people.indexOf(named)));
            }
            if (step % 3 != 2) {
                continue;
            }
            final String where = "seed " + seed + ", step " + step + ": " + steps;
            for (final UUID someone : people) {
                assertThat(this.inbox(rig, someone)).as(where + ", inbox of " + people.indexOf(someone))
                        .isEqualTo(model.inbox(someone));
            }
            assertThat(this.ownPostsCounted(projectId)).as(where).isZero();
        }
        for (final UUID someone : people) {
            assertThat(rig.unread(someone)).as("seed " + seed + ", unread of " + people.indexOf(someone))
                    .isEqualTo((int) model.inbox(someone).values().stream().filter(Entry::unread).count());
        }
    }

    /**
     * Reads a person's inbox from the API.
     *
     * @param rig    the rig
     * @param person the person
     * @return the entries by discussion
     * @throws IOException if the request fails
     */
    @NotNull
    private Map<Integer, Entry> inbox(@NotNull final NotificationRig rig, @NotNull final UUID person)
            throws IOException {
        final Map<Integer, Entry> found = new HashMap<>();
        for (final JsonNode entry : rig.inbox(person)) {
            found.put(entry.path("discussion").asInt(), new Entry(entry.path("posts").asInt(),
                    entry.path("firstPost").asInt(), entry.path("lastPost").asInt(), entry.path("unread")
                    .asBoolean()));
        }
        return found;
    }

    /**
     * Counts the counted posts whose author is the person they were counted for.
     *
     * @param projectId the project's id
     * @return the count
     */
    private int ownPostsCounted(@NotNull final UUID projectId) {
        return this.database.sql("SELECT count(*) FROM notification_counted c JOIN discussion d "
                        + "ON d.project_id = c.project_id AND d.number = c.discussion JOIN post p "
                        + "ON p.discussion_id = d.id AND p.seq = c.post WHERE c.project_id = ? "
                        + "AND p.author_id = c.person_id")
                .param(projectId).query(Integer.class).single();
    }

    /**
     * One subscription's place: a person and a topic, 0 for the project.
     *
     * @param person the person
     * @param topic  the topic, 0 for the project
     */
    private record Watch(@NotNull UUID person, int topic) {
    }

    /**
     * A post the test wrote, for edits and hides.
     */
    private static final class Written {

        /**
         * The topic.
         */
        private final int topic;

        /**
         * The post's number.
         */
        private final int seq;

        /**
         * Who wrote it.
         */
        @NotNull
        private final UUID author;

        /**
         * The number of its current wording.
         */
        private int version = 1;

        /**
         * Whether the owner hid it.
         */
        private boolean hidden;

        /**
         * Remembers a post.
         *
         * @param topic  the topic
         * @param seq    the post's number
         * @param author who wrote it
         */
        Written(final int topic, final int seq, @NotNull final UUID author) {
            this.topic = topic;
            this.seq = seq;
            this.author = author;
        }
    }

    /**
     * One inbox entry as the test compares it.
     *
     * @param posts     the posts it counts
     * @param firstPost the first post it counts
     * @param lastPost  the last post it counts
     * @param unread    whether it is unread
     */
    private record Entry(int posts, int firstPost, int lastPost, boolean unread) {
    }

    /**
     * What the inbox should hold.
     */
    private static final class Model {

        /**
         * The subscriptions with their levels.
         */
        @NotNull
        private final Map<Watch, String> subscriptions = new HashMap<>();

        /**
         * The entries by person and topic.
         */
        @NotNull
        private final Map<UUID, Map<Integer, Entry>> entries = new HashMap<>();

        /**
         * The posts counted for each person, as topic and post.
         */
        @NotNull
        private final Set<List<Object>> counted = new HashSet<>();

        /**
         * Applies a post and the mention in it.
         *
         * @param author the author
         * @param topic  the topic
         * @param seq    the post's number
         * @param named  who it mentions, or {@code null}
         */
        void post(@NotNull final UUID author, final int topic, final int seq, @Nullable final UUID named) {
            this.subscriptions.putIfAbsent(new Watch(author, topic), "all");
            final Set<UUID> watchers = new HashSet<>();
            for (final Watch watch : this.subscriptions.keySet()) {
                watchers.add(watch.person());
            }
            for (final UUID watcher : watchers) {
                if (!watcher.equals(author) && "all".equals(this.level(watcher, topic))) {
                    this.fold(watcher, topic, seq);
                }
            }
            if (named != null) {
                if (!named.equals(author) && !"none".equals(this.subscriptions.get(new Watch(named, topic)))) {
                    this.fold(named, topic, seq);
                }
                if (!"none".equals(this.level(named, topic))) {
                    this.subscriptions.putIfAbsent(new Watch(named, topic), "all");
                }
            }
        }

        /**
         * Marks all of a person's entries read.
         *
         * @param person the person
         */
        void readAll(@NotNull final UUID person) {
            this.entries.computeIfAbsent(person, ignored -> new HashMap<>()).replaceAll((topic, entry) ->
                    new Entry(entry.posts(), entry.firstPost(), entry.lastPost(), false));
        }

        /**
         * Returns a person's entries.
         *
         * @param person the person
         * @return the entries by topic
         */
        @NotNull
        Map<Integer, Entry> inbox(@NotNull final UUID person) {
            return this.entries.getOrDefault(person, Map.of());
        }

        /**
         * Returns the level that applies to a person in a topic: the topic's own, else the project's.
         *
         * @param person the person
         * @param topic  the topic
         * @return the level, or {@code null} if the person watches neither
         */
        @Nullable
        private String level(@NotNull final UUID person, final int topic) {
            final String own = this.subscriptions.get(new Watch(person, topic));
            return own != null ? own : this.subscriptions.get(new Watch(person, 0));
        }

        /**
         * Folds a post into a person's entry.
         *
         * @param person the person
         * @param topic  the topic
         * @param seq    the post
         */
        private void fold(@NotNull final UUID person, final int topic, final int seq) {
            final int fresh = this.counted.add(List.of(person, topic, seq)) ? 1 : 0;
            final Map<Integer, Entry> own = this.entries.computeIfAbsent(person, ignored -> new HashMap<>());
            final Entry before = own.get(topic);
            if (before == null || !before.unread()) {
                own.put(topic, new Entry(fresh, seq, seq, true));
            } else {
                own.put(topic, new Entry(before.posts() + fresh, Math.min(before.firstPost(), seq),
                        Math.max(before.lastPost(), seq), true));
            }
        }
    }
}
