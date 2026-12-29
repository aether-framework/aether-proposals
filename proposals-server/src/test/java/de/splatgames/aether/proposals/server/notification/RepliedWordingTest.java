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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.notification.delivery.NotificationWorker;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Tests that an edit of a post never changes what a later post took from it: a reply keeps showing the words it
 * answered, a quote keeps the words it quoted, and both say that the original reads differently now.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class RepliedWordingTest {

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
     * The notification worker.
     */
    @Autowired
    private NotificationWorker worker;

    /**
     * The rig.
     */
    private NotificationRig rig;

    /**
     * The owner of the project, who moderates it.
     */
    private UUID owner;

    /**
     * A member who writes in the project.
     */
    private UUID member;

    /**
     * Another member who writes in the project.
     */
    private UUID other;

    /**
     * The project key.
     */
    private String project;

    /**
     * The topic number.
     */
    private int topic;

    /**
     * Creates the rig, a private project with two members besides its owner, and a topic.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void rig() throws IOException {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
        this.owner = this.rig.person();
        this.member = this.rig.person();
        this.other = this.rig.person();
        this.project = this.rig.project(this.owner, "private");
        this.join(this.member);
        this.join(this.other);
        this.topic = this.rig.topic(this.project, this.owner, "Names");
    }

    @Test
    @DisplayName("an edit of the answered post leaves the reply's answered words and the quote's words as they were, "
            + "and both say the original was edited")
    void editKeepsWhatWasTaken() throws IOException {
        final int source = this.rig.post(this.project, this.topic, this.member, "Does the language server read it?");
        final int reply = this.rig.reply(this.project, this.topic, this.other, source, "Yes, it reads the setting.");
        final int quote = this.rig.expect(201, "POST", this.posts(), this.other, Map.of("body", "Agreed.",
                "quotedPost", Map.of("seq", source))).path("seq").asInt();
        final JsonNode before = this.read(this.other, reply).path("replied");
        assertThat(before.path("version").asInt()).isEqualTo(1);
        assertThat(before.path("excerpt").asString()).isEqualTo("Does the language server read it?");
        assertThat(before.path("changed").asBoolean()).isFalse();

        this.edit(source, "Does the language server read it, and the CLI?", 1);
        this.edit(source, "Do the language server and the CLI read it?", 2);

        final JsonNode replied = this.read(this.other, reply).path("replied");
        assertThat(replied.path("version").asInt()).isEqualTo(1);
        assertThat(replied.path("excerpt").asString()).isEqualTo("Does the language server read it?");
        assertThat(replied.path("changed").asBoolean()).isTrue();
        final JsonNode quoted = this.read(this.other, quote).path("quotedPost");
        assertThat(quoted.path("excerpt").asString()).isEqualTo("Does the language server read it?");
        assertThat(quoted.path("changed").asBoolean()).isTrue();
        assertThat(this.database.sql("SELECT quoted_excerpt FROM post WHERE discussion_id = ? AND seq = ?")
                .params(List.of(this.discussion(), quote)).query(String.class).single())
                .as("the stored quote").isEqualTo("Does the language server read it?");
        assertThat(this.read(this.other, source).path("body").asString())
                .isEqualTo("Do the language server and the CLI read it?");

        final JsonNode page = this.rig.expect(200, "GET", this.posts() + "?limit=100", this.owner, null)
                .path("items");
        assertThat(page.get(reply - 1).path("replied").path("excerpt").asString())
                .as("the page reads the same").isEqualTo("Does the language server read it?");
        final int later = this.rig.reply(this.project, this.topic, this.owner, source, "Both do.");
        assertThat(this.read(this.owner, later).path("replied").path("version").asInt())
                .as("a later reply answers the newest wording").isEqualTo(3);
        assertThat(this.read(this.owner, source).path("replied").isNull()).as("no reply").isTrue();
    }

    @Test
    @DisplayName("a reply to a reply answers the top-level post's wording that stood then")
    void replyToReply() throws IOException {
        final int source = this.rig.post(this.project, this.topic, this.member, "Tabs or spaces?");
        final int first = this.rig.reply(this.project, this.topic, this.other, source, "Spaces.");
        this.edit(source, "Tabs or spaces, finally?", 1);
        final int second = this.rig.reply(this.project, this.topic, this.owner, first, "Spaces, finally.");
        final JsonNode read = this.read(this.owner, second);
        assertThat(read.path("replyTo").asInt()).isEqualTo(source);
        assertThat(read.path("replied").path("version").asInt()).isEqualTo(2);
        assertThat(read.path("replied").path("excerpt").asString()).isEqualTo("Tabs or spaces, finally?");
        assertThat(this.read(this.owner, first).path("replied").path("excerpt").asString())
                .isEqualTo("Tabs or spaces?");
    }

    @Test
    @DisplayName("the answered words of a hidden post are shown only to those who may read it")
    void hiddenSource() throws IOException {
        final int source = this.rig.post(this.project, this.topic, this.member, "A rude thought.");
        final int reply = this.rig.reply(this.project, this.topic, this.other, source, "Calm down.");
        this.rig.expect(200, "POST", this.posts() + "/" + source + "/hide", this.owner, Map.of("reason", "Rude."));

        final JsonNode seen = this.read(this.other, reply).path("replied");
        assertThat(seen.path("hidden").asBoolean()).isTrue();
        assertThat(seen.path("excerpt").isNull()).as("withheld from a reader").isTrue();
        assertThat(this.read(this.owner, reply).path("replied").path("excerpt").asString()).as("a moderator")
                .isEqualTo("A rude thought.");
        assertThat(this.read(this.member, reply).path("replied").path("excerpt").asString())
                .as("the answered author").isEqualTo("A rude thought.");
    }

    @Test
    @DisplayName("a long answered post is shown by its start, cut at a word")
    void longSource() throws IOException {
        final String words = "word ".repeat(200).strip();
        final int source = this.rig.post(this.project, this.topic, this.member, words);
        final int reply = this.rig.reply(this.project, this.topic, this.other, source, "Long.");
        final String excerpt = this.read(this.other, reply).path("replied").path("excerpt").asString();
        assertThat(excerpt).endsWith("word…").hasSizeLessThanOrEqualTo(301);
        assertThat(words).startsWith(excerpt.substring(0, excerpt.length() - 1));
    }

    @Test
    @DisplayName("the database keeps what a reply answers: it can be neither changed nor dropped, and a reply "
            + "without its wording is refused")
    void kept() throws IOException {
        final int source = this.rig.post(this.project, this.topic, this.member, "Keep me.");
        final int reply = this.rig.reply(this.project, this.topic, this.other, source, "Kept.");
        this.edit(source, "Keep me, please.", 1);
        final UUID discussion = this.discussion();
        assertThatThrownBy(() -> this.database.sql("UPDATE post SET reply_version = 2 WHERE discussion_id = ? AND "
                + "seq = ?").params(List.of(discussion, reply)).update()).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> this.database.sql("UPDATE post SET reply_to = NULL, reply_version = NULL WHERE "
                + "discussion_id = ? AND seq = ?").params(List.of(discussion, reply)).update())
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> this.database.sql("INSERT INTO post (id, discussion_id, seq, kind, reply_to, "
                        + "author_id, actor_kind, body, version, created_at) SELECT ?, discussion_id, ?, 'comment', ?, "
                        + "author_id, 'person', 'x', 1, now() FROM post WHERE discussion_id = ? AND seq = ?")
                .params(List.of(UUID.randomUUID(), reply + 50, source, discussion, source)).update())
                .isInstanceOf(DataAccessException.class);
        assertThat(this.read(this.other, reply).path("replied").path("excerpt").asString()).isEqualTo("Keep me.");
    }

    @Test
    @DisplayName("the migration's rule names the wording that stood when a reply was written, the same one a new "
            + "reply stores")
    void migrationRule() throws IOException {
        final int source = this.rig.post(this.project, this.topic, this.member, "First.");
        final int early = this.rig.reply(this.project, this.topic, this.other, source, "On the first.");
        this.edit(source, "Second.", 1);
        final int middle = this.rig.reply(this.project, this.topic, this.other, source, "On the second.");
        this.edit(source, "Third.", 2);
        final int late = this.rig.reply(this.project, this.topic, this.other, source, "On the third.");
        final UUID discussion = this.discussion();
        for (final int reply : new int[]{early, middle, late}) {
            final Map<String, Object> row = this.database.sql("SELECT post_version_at(a.id, r.created_at) AS rule, "
                            + "r.reply_version AS stored FROM post r JOIN post a ON a.discussion_id = r.discussion_id "
                            + "AND a.seq = r.reply_to WHERE r.discussion_id = ? AND r.seq = ?")
                    .params(List.of(discussion, reply)).query().singleRow();
            assertThat(row.get("rule")).as("reply " + reply).isEqualTo(row.get("stored"));
        }
        final UUID answered = this.database.sql("SELECT id FROM post WHERE discussion_id = ? AND seq = ?")
                .params(List.of(discussion, source)).query(UUID.class).single();
        assertThat(this.database.sql("SELECT post_version_at(?, ?)").params(List.of(answered,
                Timestamp.valueOf("2000-01-01 00:00:00"))).query(Integer.class).single())
                .as("before the first wording, the first is the nearest").isEqualTo(1);
    }

    /**
     * Edits a post of {@link #member}.
     *
     * @param seq     the post
     * @param body    the new words
     * @param version the wording edited
     * @throws IOException if the request fails
     */
    private void edit(final int seq, @NotNull final String body, final int version) throws IOException {
        this.rig.expect(200, "PUT", this.posts() + "/" + seq, this.member, Map.of("body", body, "version", version));
    }

    /**
     * Adds a person to the project as a member.
     *
     * @param person the person
     * @throws IOException if the request fails
     */
    private void join(@NotNull final UUID person) throws IOException {
        this.rig.expect(201, "POST", "/api/v1/projects/" + this.project + "/members", this.owner,
                Map.of("login", this.rig.username(person), "role", "member"));
    }

    /**
     * Returns the path of the topic's posts.
     *
     * @return the path
     */
    @NotNull
    private String posts() {
        return "/api/v1/projects/" + this.project + "/discussions/" + this.topic + "/posts";
    }

    /**
     * Returns the identifier of the topic's discussion.
     *
     * @return the identifier
     */
    @NotNull
    private UUID discussion() {
        return this.database.sql("SELECT d.id FROM discussion d JOIN project p ON p.id = d.project_id WHERE p.key = ? "
                + "AND d.number = ?").params(List.of(this.project, this.topic)).query(UUID.class).single();
    }

    /**
     * Reads one post.
     *
     * @param reader who reads
     * @param seq    the post
     * @return the post
     * @throws IOException if the request fails
     */
    @NotNull
    private JsonNode read(@NotNull final UUID reader, final int seq) throws IOException {
        return this.rig.expect(200, "GET", this.posts() + "/" + seq, reader, null);
    }
}
