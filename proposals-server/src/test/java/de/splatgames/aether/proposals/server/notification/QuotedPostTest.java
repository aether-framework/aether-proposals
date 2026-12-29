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
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Quoting an earlier post: what is stored, who may quote what, how a quote stands after its source is edited or
 * hidden, and who is told.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class QuotedPostTest {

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
    @DisplayName("a whole post is quoted with its author and wording, and its author is told once, as a quote")
    void whole() throws IOException {
        final JsonNode written = this.write(this.member, "I agree.", 1, null, 201);
        final JsonNode quoted = written.path("quotedPost");
        assertThat(quoted.path("seq").asInt()).isEqualTo(1);
        assertThat(quoted.path("author").asString()).isEqualTo(this.owner.toString());
        assertThat(quoted.path("version").asInt()).isEqualTo(1);
        assertThat(quoted.path("excerpt").asString()).isEqualTo("Opening Names.");
        assertThat(quoted.path("changed").asBoolean()).isFalse();
        assertThat(quoted.path("hidden").asBoolean()).isFalse();
        assertThat(written.path("replyTo").isNull()).as("a quote is no reply").isTrue();

        final JsonNode inbox = this.rig.inbox(this.owner);
        assertThat(inbox).hasSize(1);
        assertThat(inbox.get(0).path("reason").asString()).isEqualTo("quote");
        final String address = this.rig.email(this.owner);
        assertThat(this.rig.mails(address, "notification.quote")).isEqualTo(1);
        assertThat(this.rig.mails(address, "notification.post")).as("one mail for one post").isZero();
    }

    @Test
    @DisplayName("picked words are kept as written when they are in the newest wording, white space aside; other "
            + "words, a missing post and empty words are refused")
    void picked() throws IOException {
        final int source = this.post(this.owner, "First thought.\n\nAttribute names stay case-sensitive, always.");
        final JsonNode written = this.write(this.member, "Why always?", source,
                "  Attribute names   stay case-sensitive  ", 201);
        assertThat(written.path("quotedPost").path("excerpt").asString())
                .isEqualTo("Attribute names   stay case-sensitive");

        assertThat(this.problem(this.write(this.member, "x", source, "Names never matter.", 422)))
                .isEqualTo("quote-not-found");
        assertThat(this.problem(this.write(this.member, "x", 99, null, 422))).isEqualTo("quote-not-found");
        assertThat(this.problem(this.write(this.member, "x", 0, null, 422))).isEqualTo("quote-not-found");
        assertThat(this.problem(this.write(this.member, "x", source, "   ", 422))).isEqualTo("quote-not-found");
        assertThat(this.problem(this.write(this.member, "x", source + 5, null, 422))).as("a later post")
                .isEqualTo("quote-not-found");
    }

    @Test
    @DisplayName("an edit of the quoted post keeps the quoted words and marks the quote changed; the old words can "
            + "no longer be picked")
    void editedSource() throws IOException {
        final int source = this.post(this.member, "Use tabs.");
        final int quoting = this.write(this.other, "No.", source, "tabs", 201).path("seq").asInt();
        this.rig.expect(200, "PUT", this.posts() + "/" + source, this.member, Map.of("body", "Use spaces.",
                "version", 1));

        final JsonNode quoted = this.read(this.other, quoting).path("quotedPost");
        assertThat(quoted.path("excerpt").asString()).isEqualTo("tabs");
        assertThat(quoted.path("version").asInt()).isEqualTo(1);
        assertThat(quoted.path("changed").asBoolean()).isTrue();
        assertThat(this.problem(this.write(this.other, "x", source, "tabs", 422))).isEqualTo("quote-not-found");
        assertThat(this.write(this.other, "Better.", source, "spaces", 201).path("quotedPost").path("version")
                .asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("a hidden post is quoted only by those who may read it, and a quote of a post hidden later still "
            + "loads but shows its words only to them")
    void hiddenSource() throws IOException {
        final int hidden = this.post(this.member, "Something rude.");
        this.rig.expect(200, "POST", this.posts() + "/" + hidden + "/hide", this.owner, Map.of("reason", "Rude."));
        assertThat(this.problem(this.write(this.other, "x", hidden, null, 403))).isEqualTo("post-hidden");
        this.write(this.owner, "Hidden for this.", hidden, null, 201);
        this.write(this.member, "I take it back.", hidden, "rude", 201);

        final int source = this.post(this.member, "A fine thought.");
        final int quoting = this.write(this.other, "Indeed.", source, null, 201).path("seq").asInt();
        this.rig.expect(200, "POST", this.posts() + "/" + source + "/hide", this.owner, Map.of("reason", "Spam."));

        final UUID reader = this.rig.person();
        this.join(reader);
        final JsonNode seen = this.read(reader, quoting);
        assertThat(seen.path("body").asString()).isEqualTo("Indeed.");
        assertThat(seen.path("quotedPost").path("hidden").asBoolean()).isTrue();
        assertThat(seen.path("quotedPost").path("excerpt").isNull()).as("withheld from a reader").isTrue();
        assertThat(this.read(this.owner, quoting).path("quotedPost").path("excerpt").asString())
                .as("a moderator").isEqualTo("A fine thought.");
        assertThat(this.read(this.member, quoting).path("quotedPost").path("excerpt").asString())
                .as("the quoted author").isEqualTo("A fine thought.");
        final JsonNode page = this.rig.expect(200, "GET", this.posts() + "?limit=100", reader, null).path("items");
        assertThat(page).hasSize(quoting);
        assertThat(page.get(quoting - 1).path("quotedPost").path("excerpt").isNull()).isTrue();
    }

    @Test
    @DisplayName("quoting one's own post tells nobody, and a quote that also mentions its author is told once")
    void whoIsTold() throws IOException {
        // A member watches the project, so the topic's opening post is already news to them.
        final List<JsonNode> before = this.news(this.member);
        final int own = this.post(this.member, "My idea.");
        this.write(this.member, "To be precise.", own, null, 201);
        assertThat(this.news(this.member)).isEqualTo(before);

        final String address = this.rig.email(this.member);
        this.write(this.other, "@" + this.rig.username(this.member) + " see this.", own, null, 201);
        final List<JsonNode> inbox = this.news(this.member);
        assertThat(inbox).hasSize(1);
        assertThat(inbox.get(0).path("reason").asString()).isEqualTo("mention");
        assertThat(this.rig.mails(address, "notification.mention")).isEqualTo(1);
        assertThat(this.rig.mails(address, "notification.quote")).isZero();
    }

    @Test
    @DisplayName("the database keeps the quoted post and the quoted words: neither can be deleted or changed")
    void kept() throws IOException {
        final int source = this.post(this.member, "Keep me.");
        final int quoting = this.write(this.other, "Kept.", source, null, 201).path("seq").asInt();
        final UUID discussion = this.database.sql("SELECT d.id FROM discussion d JOIN project p ON p.id = "
                + "d.project_id WHERE p.key = ? AND d.number = ?").params(List.of(this.project, this.topic))
                .query(UUID.class).single();
        assertThatThrownBy(() -> this.database.sql("DELETE FROM post WHERE discussion_id = ? AND seq = ?")
                .params(List.of(discussion, source)).update()).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> this.database.sql("UPDATE post SET quoted_excerpt = 'Changed.' WHERE "
                + "discussion_id = ? AND seq = ?").params(List.of(discussion, quoting)).update())
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> this.database.sql("UPDATE post SET quoted_seq = NULL, quoted_version = NULL, "
                + "quoted_excerpt = NULL WHERE discussion_id = ? AND seq = ?").params(List.of(discussion, quoting))
                .update()).isInstanceOf(DataAccessException.class);
        assertThat(this.read(this.other, quoting).path("quotedPost").path("excerpt").asString())
                .isEqualTo("Keep me.");
    }

    /**
     * Returns a person's inbox entries about the discussion, without the line that tells them they joined the project.
     *
     * @param person the person
     * @return the entries, newest first
     * @throws IOException if the request fails
     */
    @NotNull
    private List<JsonNode> news(@NotNull final UUID person) throws IOException {
        final List<JsonNode> entries = new ArrayList<>();
        this.rig.inbox(person).forEach(entry -> {
            if (!"member".equals(entry.path("reason").asString())) {
                entries.add(entry);
            }
        });
        return entries;
    }

    /**
     * Makes a person a member of the project.
     *
     * @param person the person
     * @throws IOException if the request fails
     */
    private void join(@NotNull final UUID person) throws IOException {
        this.rig.expect(201, "POST", "/api/v1/projects/" + this.project + "/members", this.owner,
                Map.of("login", this.rig.username(person), "role", "member"));
    }

    /**
     * The path of the topic's posts.
     *
     * @return the path
     */
    @NotNull
    private String posts() {
        return "/api/v1/projects/" + this.project + "/discussions/" + this.topic + "/posts";
    }

    /**
     * Writes a plain post.
     *
     * @param author who writes it
     * @param body   the words
     * @return its number
     * @throws IOException if the request fails
     */
    private int post(@NotNull final UUID author, @NotNull final String body) throws IOException {
        return this.rig.post(this.project, this.topic, author, body);
    }

    /**
     * Writes a post that quotes an earlier one and expects a status.
     *
     * @param author  who writes it
     * @param body    the words
     * @param seq     the quoted post
     * @param excerpt the picked words, or {@code null} for the whole post
     * @param status  the expected status
     * @return the answer's body
     * @throws IOException if the request fails
     */
    @NotNull
    private JsonNode write(@NotNull final UUID author, @NotNull final String body, final int seq,
                           @Nullable final String excerpt, final int status) throws IOException {
        final Map<String, Object> quoted = new LinkedHashMap<>();
        quoted.put("seq", seq);
        if (excerpt != null) {
            quoted.put("excerpt", excerpt);
        }
        final Reply reply = this.rig.send("POST", this.posts(), author, Map.of("body", body, "quotedPost", quoted));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(status);
        return reply.body();
    }

    /**
     * Reads one post.
     *
     * @param reader who reads it
     * @param seq    its number
     * @return the post
     * @throws IOException if the request fails
     */
    @NotNull
    private JsonNode read(@NotNull final UUID reader, final int seq) throws IOException {
        return this.rig.expect(200, "GET", this.posts() + "/" + seq, reader, null);
    }

    /**
     * Names the problem of a refused request.
     *
     * @param problem the answer's body
     * @return the last part of its type
     */
    @NotNull
    private String problem(@NotNull final JsonNode problem) {
        final String type = problem.path("type").asString();
        return type.substring(type.lastIndexOf(':') + 1);
    }
}
