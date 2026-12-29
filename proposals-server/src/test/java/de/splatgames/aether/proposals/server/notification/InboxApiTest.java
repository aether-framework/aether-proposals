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
import de.splatgames.aether.proposals.server.notification.inbox.Inbox;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * The inbox and the subscriptions through the API: folding, the own actions, read access at delivery and at reading
 * time, and the problems the endpoints answer with.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class InboxApiTest {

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
     * The inbox, for its clean-up.
     */
    @Autowired
    private Inbox inbox;

    /**
     * The rig.
     */
    private NotificationRig rig;

    /**
     * Creates the rig.
     */
    @BeforeEach
    void rig() {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
    }

    @Test
    @DisplayName("a resolved concern updates the entry without counting a post; a decision reaches the watchers")
    void concernsAndDecisions() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int number = this.rig.review(project, owner, "Concerned");
        final int discussion = this.database.sql("SELECT d.number FROM discussion d JOIN proposal p ON p.id = "
                + "d.proposal_id JOIN project j ON j.id = p.project_id WHERE j.key = ? AND p.number = ?")
                .params(project, number).query(Integer.class).single();
        this.rig.watch(owner, project, "discussion", discussion, "all");
        final int concern = this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/discussions/" + discussion
                + "/posts", reader, Map.of("body", "This breaks old files.", "concern", true)).path("seq").asInt();
        final JsonNode raised = this.rig.inbox(owner).get(0);
        assertThat(raised.path("posts").asInt()).isEqualTo(1);

        this.rig.expect(200, "POST", "/api/v1/projects/" + project + "/discussions/" + discussion + "/posts/" + concern
                + "/concern/resolution", reader, Map.of("note", "Settled."));
        final JsonNode resolved = this.rig.inbox(owner).get(0);
        assertThat(resolved.path("posts").asInt()).as("a resolution is no post").isEqualTo(1);
        assertThat(resolved.path("lastPost").asInt()).isEqualTo(raised.path("lastPost").asInt());
        assertThat(resolved.path("lastActor").asString()).isEqualTo(raised.path("lastActor").asString());

        this.rig.accept(project, number, owner, "Accepted after all.");
        final JsonNode decided = this.rig.inbox(reader).get(0);
        assertThat(decided.path("reason").asString()).isEqualTo("decision");
        assertThat(decided.path("unread").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("an entry marked unread again counts afresh from the next post, and reading forgets what was counted")
    void markUnread() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.watch(reader, project, "project", 0, "all");
        final int topic = this.rig.topic(project, owner, "Again");
        this.rig.post(project, topic, owner, "Second.");
        final String id = this.rig.inbox(reader).get(0).path("id").asString();
        assertThat(this.rig.inbox(reader).get(0).path("posts").asInt()).isEqualTo(2);
        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + id + "/read", reader, null);
        assertThat(this.database.sql("SELECT count(*) FROM notification_counted WHERE person_id = ?").param(reader)
                .query(Integer.class).single()).as("reading forgets the counted posts").isZero();

        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + id + "/unread", reader, null);
        assertThat(this.rig.unread(reader)).isEqualTo(1);
        this.rig.post(project, topic, owner, "Third.");
        final JsonNode entry = this.rig.inbox(reader).get(0);
        assertThat(entry.path("posts").asInt()).as("counts afresh after mark unread").isEqualTo(1);
        assertThat(entry.path("firstPost").asInt()).isEqualTo(3);
        this.rig.post(project, topic, owner, "Fourth.");
        assertThat(this.rig.inbox(reader).get(0).path("posts").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("read entries older than the retention are deleted, unread ones stay")
    void retention() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.watch(reader, project, "project", 0, "all");
        this.rig.topic(project, owner, "Old and read");
        this.rig.topic(project, owner, "Old and unread");
        final String read = this.rig.inbox(reader).get(1).path("id").asString();
        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + read + "/read", reader, null);
        this.database.sql("UPDATE notification_entry SET updated_at = updated_at - interval '400 days', "
                + "read_at = read_at - interval '400 days' WHERE person_id = ?").param(reader).update();
        this.inbox.forget(Instant.now().minus(Duration.ofDays(180)));
        final JsonNode left = this.rig.inbox(reader);
        assertThat(left).hasSize(1);
        assertThat(left.get(0).path("id").asString()).isNotEqualTo(read);
        assertThat(left.get(0).path("unread").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("posts fold into one entry per discussion, and nobody is ever notified of their own posts")
    void foldsAndSkipsOwnPosts() throws IOException {
        final UUID owner = this.rig.person();
        final UUID guest = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int topic = this.rig.topic(project, owner, "Macros");
        assertThat(this.rig.inbox(owner)).as("the opener's own first post").isEmpty();

        this.rig.post(project, topic, guest, "First answer.");
        this.rig.post(project, topic, guest, "Second answer.");
        final JsonNode entries = this.rig.inbox(owner);
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).path("posts").asInt()).isEqualTo(2);
        assertThat(entries.get(0).path("firstPost").asInt()).isEqualTo(2);
        assertThat(entries.get(0).path("lastPost").asInt()).isEqualTo(3);
        assertThat(entries.get(0).path("lastActor").asString()).isEqualTo(guest.toString());
        assertThat(entries.get(0).path("link").asString()).endsWith("#post-2");
        assertThat(this.rig.inbox(guest)).as("the guest wrote both posts").isEmpty();

        this.rig.post(project, topic, owner, "Thanks.");
        assertThat(this.rig.inbox(guest)).as("the guest watches since posting").hasSize(1);
        assertThat(this.rig.inbox(owner).get(0).path("posts").asInt()).as("the own reply is not counted")
                .isEqualTo(2);

        assertThat(this.rig.unread(owner)).isEqualTo(1);
        final String id = entries.get(0).path("id").asString();
        assertThat(this.rig.send("GET", "/api/v1/notifications/inbox/" + id, guest, null).status())
                .as("another person's entry").isEqualTo(404);
        assertThat(this.rig.send("POST", "/api/v1/notifications/inbox/" + id + "/read", guest, null).status())
                .isEqualTo(404);
        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + id + "/read", owner, null);
        assertThat(this.rig.unread(owner)).isZero();
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/inbox?unread=true", owner, null).path("items"))
                .isEmpty();
        this.rig.post(project, topic, guest, "One more.");
        final JsonNode again = this.rig.inbox(owner).get(0);
        assertThat(again.path("unread").asBoolean()).as("a new post opens a read entry again").isTrue();
        assertThat(again.path("posts").asInt()).as("a read entry counts afresh").isEqualTo(1);
        assertThat(again.path("firstPost").asInt()).isEqualTo(5);
        assertThat(this.rig.expect(200, "POST", "/api/v1/notifications/inbox/read-all", owner, null).path("marked")
                .asInt()).isEqualTo(1);
        assertThat(this.rig.unread(owner)).isZero();
    }

    @Test
    @DisplayName("who lost read access gets nothing new and no longer sees what came before")
    void lostAccess() throws IOException {
        final UUID owner = this.rig.person();
        final UUID decider = this.rig.person();
        final UUID outsider = this.rig.person();
        final String project = this.rig.project(owner, "private");
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders",
                List.of(decider)));
        this.rig.watch(decider, project, "project", 0, "all");
        assertThat(this.rig.send("PUT", "/api/v1/notifications/subscriptions/" + project + "/project/0", outsider,
                Map.of("level", "all")).status()).as("no watching what one may not read").isEqualTo(404);

        final int topic = this.rig.topic(project, owner, "Secret plan");
        this.rig.post(project, topic, owner, "Step one.");
        assertThat(this.rig.inbox(decider)).hasSize(1);
        assertThat(this.rig.inbox(outsider)).isEmpty();
        final String id = this.rig.inbox(decider).get(0).path("id").asString();

        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders", List.of()));
        assertThat(this.rig.inbox(decider)).as("the old entry is hidden").isEmpty();
        assertThat(this.rig.unread(decider)).isZero();
        assertThat(this.rig.send("GET", "/api/v1/notifications/inbox/" + id, decider, null).status())
                .isEqualTo(404);
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions", decider, null)).isEmpty();

        this.rig.post(project, topic, owner, "Step two.");
        final Integer posts = this.database.sql("SELECT posts FROM notification_entry WHERE id = ?")
                .param(UUID.fromString(id)).query(Integer.class).single();
        assertThat(posts).as("nothing is delivered to who may no longer read").isEqualTo(2);
        assertThat(this.rig.mails(this.rig.email(decider), "notification.post")).isEqualTo(2);
    }

    @Test
    @DisplayName("the watch list names each item as people know it: project name, label and title, and why it is there")
    void watchesAreNamed() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int proposal = this.rig.review(project, owner, "Pixel-snapped camera");
        final int topic = this.rig.topic(project, owner, "Release plan");
        this.rig.watch(reader, project, "project", 0, "important");
        this.rig.watch(reader, project, "proposal", proposal, "all");
        this.rig.watch(reader, project, "discussion", topic, "none");

        final List<String> told = new ArrayList<>();
        for (final JsonNode watch : this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions", reader, null)) {
            told.add(watch.path("projectName").asString() + " | " + watch.path("label").toString() + " | "
                    + watch.path("title").toString() + " | " + watch.path("level").asString());
        }
        assertThat(told).containsExactly("Notes " + project + " | null | null | important",
                "Notes " + project + " | \"N-" + String.format(Locale.ROOT, "%03d", proposal)
                        + "\" | \"Pixel-snapped camera\" | all",
                "Notes " + project + " | null | \"Release plan\" | none");
        final JsonNode own = this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions", owner, null);
        assertThat(own).as("the author follows their own proposal by having written it").anySatisfy(watch -> {
            assertThat(watch.path("label").isString()).isTrue();
            assertThat(watch.path("origin").asString()).isEqualTo("authored");
        });
    }

    @Test
    @DisplayName("a deleted project leaves the inbox, the unread count and the watches of everyone")
    void deletedProject() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.watch(reader, project, "project", 0, "all");
        final int topic = this.rig.topic(project, owner, "Soon gone");
        this.rig.post(project, topic, owner, "Last words.");
        assertThat(this.rig.inbox(reader)).hasSize(1);
        assertThat(this.rig.unread(reader)).isEqualTo(1);
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions", reader, null)).hasSize(1);
        final String id = this.rig.inbox(reader).get(0).path("id").asString();

        this.rig.expect(204, "DELETE", "/api/v1/projects/" + project + "?confirm=" + project, owner, null);
        assertThat(this.rig.inbox(reader)).isEmpty();
        assertThat(this.rig.unread(reader)).isZero();
        assertThat(this.rig.send("GET", "/api/v1/notifications/inbox/" + id, reader, null).status()).isEqualTo(404);
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions", reader, null)).isEmpty();
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions", owner, null)).isEmpty();
    }

    @Test
    @DisplayName("an entry named by a mention quotes the mentioning post, not a weaker post written after it")
    void mentionQuotesItsPost() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final UUID writer = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int number = this.rig.review(project, owner, "Mentioned");
        final int discussion = this.database.sql("SELECT d.number FROM discussion d JOIN proposal p ON p.id = "
                + "d.proposal_id JOIN project j ON j.id = p.project_id WHERE j.key = ? AND p.number = ?")
                .params(project, number).query(Integer.class).single();
        this.rig.watch(reader, project, "discussion", discussion, "all");
        final int mention = this.rig.post(project, discussion, writer,
                "Ping @" + this.rig.username(reader) + " about the names.");
        this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/discussions/" + discussion + "/posts", writer,
                Map.of("body", "This breaks old files.", "concern", true));
        this.rig.post(project, discussion, owner, "Noted.");

        final JsonNode entry = this.rig.inbox(reader).get(0);
        assertThat(entry.path("reason").asString()).isEqualTo("mention");
        assertThat(entry.path("lastActor").asString()).isEqualTo(writer.toString());
        assertThat(entry.path("excerpt").asString()).isEqualTo("Ping @" + this.rig.username(reader)
                + " about the names.");
        assertThat(entry.path("link").asString()).endsWith("#post-" + mention);
    }

    @Test
    @DisplayName("watch levels: none silences a discussion, important lets only decisions and mentions through")
    void levels() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.watch(reader, project, "project", 0, "all");
        final int loud = this.rig.topic(project, owner, "Loud");
        final int quiet = this.rig.topic(project, owner, "Quiet");
        this.rig.watch(reader, project, "discussion", quiet, "none");
        this.rig.post(project, loud, owner, "Something.");
        this.rig.post(project, quiet, owner, "Something else.");
        assertThat(this.posts(reader, loud)).isEqualTo(2);
        assertThat(this.posts(reader, quiet)).as("only the opening, from before the silence").isEqualTo(1);

        this.rig.watch(reader, project, "discussion", quiet, "important");
        this.rig.post(project, quiet, owner, "Plain.");
        assertThat(this.posts(reader, quiet)).isEqualTo(1);
        this.rig.post(project, quiet, owner, "Ping @" + this.rig.username(reader) + " please");
        final JsonNode mentioned = this.rig.inbox(reader).get(0);
        assertThat(mentioned.path("discussion").asInt()).isEqualTo(quiet);
        assertThat(mentioned.path("reason").asString()).isEqualTo("mention");
        assertThat(this.rig.mails(this.rig.email(reader), "notification.mention")).isEqualTo(1);

        final JsonNode state = this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions/" + project
                + "/discussion/" + quiet, reader, null);
        assertThat(state.path("level").asString()).isEqualTo("important");
        this.rig.expect(204, "DELETE", "/api/v1/notifications/subscriptions/" + project + "/discussion/" + quiet,
                reader, null);
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions/" + project + "/discussion/"
                + quiet, reader, null).path("watching").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("writing a post makes its author watch at once, before the notification worker ran, so the watch "
            + "shown right after posting is the server's")
    void watchesAtOnce() throws IOException {
        final UUID owner = this.rig.person();
        final UUID nora = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int topic = this.rig.topic(project, owner, "Asked at once");
        this.worker.stop();
        try {
            this.rig.postQuietly(project, topic, nora, "How do I start?");
            final JsonNode state = this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions/" + project
                    + "/discussion/" + topic, nora, null);
            assertThat(state.path("watching").asBoolean()).isTrue();
            assertThat(state.path("level").asString()).isEqualTo("all");
            assertThat(state.path("origin").asString()).isEqualTo("posted");
        } finally {
            this.worker.start();
            this.rig.drain();
        }
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions/" + project + "/discussion/"
                + topic, nora, null).path("origin").asString()).as("the worker leaves the watch as it is")
                .isEqualTo("posted");
    }

    @Test
    @DisplayName("an answer to someone's post reaches them although they chose only mentions and the decision there, "
            + "and does not once they muted it")
    void answerReachesTheAsker() throws IOException {
        final UUID owner = this.rig.person();
        final UUID nora = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int topic = this.rig.topic(project, owner, "Lost answer");
        final int question = this.rig.post(project, topic, nora, "Does this work for nested files?");
        // The two presses on a button that showed her as not watching: on, then off again.
        this.rig.watch(nora, project, "discussion", topic, "all");
        this.rig.watch(nora, project, "discussion", topic, "important");

        this.rig.post(project, topic, owner, "Unrelated note.");
        assertThat(this.rig.inbox(nora)).as("a post that answers nobody stays out").isEmpty();
        this.rig.reply(project, topic, owner, question, "Yes, it works for nested files.");
        final JsonNode entries = this.rig.inbox(nora);
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).path("discussion").asInt()).isEqualTo(topic);

        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/read-all", nora, null);
        this.rig.watch(nora, project, "discussion", topic, "none");
        this.rig.reply(project, topic, owner, question, "And for links too.");
        assertThat(this.rig.unread(nora)).as("a muted discussion stays silent").isZero();
    }

    @Test
    @DisplayName("an entry says that it answers the person's post and quotes the start of the newest post, without "
            + "the quoted lines, and nothing of a hidden one")
    void entrySaysWhatHappened() throws IOException {
        final UUID owner = this.rig.person();
        final UUID nora = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int topic = this.rig.topic(project, owner, "Excerpts");
        final int question = this.rig.post(project, topic, nora, "Which encoding?");
        final String longAnswer = "UTF-8, always.\n\nThe reader " + "rejects anything else ".repeat(12);
        this.rig.reply(project, topic, owner, question, "> Which encoding?\n\n" + longAnswer);
        JsonNode entry = this.rig.inbox(nora).get(0);
        assertThat(entry.path("replyToYou").asBoolean()).isTrue();
        final String excerpt = entry.path("excerpt").asString();
        assertThat(excerpt).startsWith("UTF-8, always. The reader rejects").endsWith("…")
                .doesNotContain("Which encoding").doesNotContain("\n");
        assertThat(excerpt.length()).isLessThanOrEqualTo(161);

        final int plain = this.rig.post(project, topic, owner, "A note for everyone.");
        entry = this.rig.inbox(nora).get(0);
        assertThat(entry.path("replyToYou").asBoolean()).as("the answer still counts in the folded entry").isTrue();
        assertThat(entry.path("excerpt").asString()).as("the answer, not the later note").startsWith("UTF-8");

        final JsonNode ownerEntry = this.rig.inbox(owner).get(0);
        assertThat(ownerEntry.path("replyToYou").asBoolean()).isFalse();
        assertThat(ownerEntry.path("excerpt").asString()).isEqualTo("Which encoding?");

        this.rig.expect(200, "POST", "/api/v1/projects/" + project + "/discussions/" + topic + "/posts/" + question
                + "/hide", owner, Map.of("reason", "Off topic."));
        assertThat(this.rig.inbox(owner).get(0).path("excerpt").isNull()).as("a hidden post is not quoted").isTrue();
        assertThat(plain).isPositive();
    }

    @Test
    @DisplayName("reading a discussion up to an entry's newest post marks the entry read, and reading less does not")
    void readingTheDiscussionReadsTheEntry() throws IOException {
        final UUID owner = this.rig.person();
        final UUID nora = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int topic = this.rig.topic(project, owner, "Read where it happens");
        final int question = this.rig.post(project, topic, nora, "Is this read?");
        final int first = this.rig.reply(project, topic, owner, question, "First answer.");
        final int second = this.rig.post(project, topic, owner, "Second note.");
        assertThat(this.rig.unread(nora)).isEqualTo(1);

        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/discussions/" + topic + "/read", nora,
                Map.of("upTo", first));
        assertThat(this.rig.unread(nora)).as("the second note is not seen yet").isEqualTo(1);
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/discussions/" + topic + "/read", nora,
                Map.of("upTo", second));
        assertThat(this.rig.unread(nora)).isZero();
        assertThat(this.rig.inbox(nora).get(0).path("unread").asBoolean()).isFalse();

        this.rig.post(project, topic, owner, "Third note.");
        assertThat(this.rig.unread(nora)).as("news after the read is unread again").isEqualTo(1);
    }

    @Test
    @DisplayName("bad cursors, limits, levels and targets answer with problem documents")
    void problems() throws IOException {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        assertThat(this.rig.send("GET", "/api/v1/notifications/inbox", null, null).status()).isEqualTo(401);
        assertThat(this.rig.send("GET", "/api/v1/notifications/inbox?cursor=nonsense", owner, null).status())
                .isEqualTo(422);
        assertThat(this.rig.send("GET", "/api/v1/notifications/inbox?limit=0", owner, null).status()).isEqualTo(422);
        assertThat(this.rig.send("GET", "/api/v1/notifications/inbox/" + UUID.randomUUID(), owner, null).status())
                .isEqualTo(404);
        final String base = "/api/v1/notifications/subscriptions/" + project;
        assertThat(this.rig.send("PUT", base + "/project/0", owner, Map.of("level", "loud")).status())
                .isEqualTo(422);
        assertThat(this.rig.send("PUT", base + "/project/0", owner, Map.of()).status()).isEqualTo(400);
        assertThat(this.rig.send("PUT", base + "/planet/0", owner, Map.of("level", "all")).status())
                .isEqualTo(404);
        assertThat(this.rig.send("PUT", base + "/discussion/999", owner, Map.of("level", "all")).status())
                .isEqualTo(404);
    }

    /**
     * Pages a long inbox and checks that every entry comes exactly once.
     *
     * @throws IOException if a request fails
     */
    @Test
    @DisplayName("cursor paging returns every entry exactly once, newest first")
    void paging() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.watch(reader, project, "project", 0, "all");
        for (int index = 0; index < 5; index++) {
            this.rig.topic(project, owner, "Topic " + index);
        }
        final List<String> seen = new ArrayList<>();
        String cursor = "";
        do {
            final JsonNode page = this.rig.expect(200, "GET", "/api/v1/notifications/inbox?limit=2" + cursor, reader,
                    null);
            page.path("items").forEach(entry -> seen.add(entry.path("title").asString()));
            cursor = page.path("nextCursor").isNull() ? null : "&cursor=" + page.path("nextCursor").asString();
        } while (cursor != null);
        assertThat(seen).containsExactly("Topic 4", "Topic 3", "Topic 2", "Topic 1", "Topic 0");
    }

    /**
     * Returns how many posts a person's entry for a discussion counts.
     *
     * @param person     the person
     * @param discussion the discussion number
     * @return the count, 0 without an entry
     * @throws IOException if the request fails
     */
    private int posts(@NotNull final UUID person, final int discussion) throws IOException {
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("discussion").asInt() == discussion) {
                return entry.path("posts").asInt();
            }
        }
        return 0;
    }
}
