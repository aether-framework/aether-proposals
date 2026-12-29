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
package de.splatgames.aether.proposals.server.project.access;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks that the role "reader" means read only, in a public project as in a private one: a reader opens everything
 * and marks what it read, and is refused every write action, while a member and a signed-in person the public project
 * does not name still take part. Each refusal also leaves nothing behind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ReaderRoleTest {

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * Finds accounts by username.
     */
    @Autowired
    private AccountRows rows;

    /**
     * Counts what was stored.
     */
    @Autowired
    private JdbcClient database;

    /**
     * The client.
     */
    private ApiClient api;

    /**
     * The owner of the project.
     */
    private UUID owner;

    /**
     * The username of the person added as reader.
     */
    private String readerName;

    /**
     * The person added as reader.
     */
    private UUID reader;

    /**
     * The username of the person added as member.
     */
    private String memberName;

    /**
     * The person added as member.
     */
    private UUID member;

    /**
     * A signed-in person the project does not name.
     */
    private UUID stranger;

    /**
     * The key of the public project.
     */
    private String key;

    /**
     * Creates a public project with proposal 1 in review, adds a member and a reader, and gives the reader a proposal
     * of their own (number 2, one published version) written while they were still a member.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void project() throws IOException {
        ApiClient.administrator(this.port);
        this.api = new ApiClient(this.port);
        this.owner = this.account(TestAccounts.member(this.accounts));
        this.readerName = TestAccounts.member(this.accounts);
        this.reader = this.account(this.readerName);
        this.memberName = TestAccounts.member(this.accounts);
        this.member = this.account(this.memberName);
        this.stranger = this.account(TestAccounts.member(this.accounts));
        this.key = ProposalRig.uniqueKey("rdr");
        this.expect(201, "POST", "/api/v1/projects", this.owner, Map.of("key", this.key, "name", "Readers",
                "visibility", "public", "numberPrefix", "RD", "numberWidth", 3, "preset", "simple"));
        this.expect(201, "POST", path("/proposals"), this.owner, Map.of("title", "First"));
        this.publish(this.owner, 1, "First");
        this.expect(200, "POST", path("/proposals/1/state"), this.owner, Map.of("from", "draft", "to", "review"));
        this.expect(201, "POST", path("/members"), this.owner, Map.of("login", this.memberName, "role", "member"));
        this.expect(201, "POST", path("/members"), this.owner, Map.of("login", this.readerName, "role", "member"));
        this.expect(201, "POST", path("/proposals"), this.reader, Map.of("title", "Mine"));
        this.publish(this.reader, 2, "Mine");
        this.expect(200, "PUT", path("/members/" + this.reader), this.owner, Map.of("role", "reader"));
    }

    @Test
    @DisplayName("a reader of a public project reads everything and marks what it read")
    void readerReads() throws IOException {
        assertThat(this.send("GET", path(""), this.reader, null).status()).isEqualTo(200);
        assertThat(this.send("GET", path("/proposals/1"), this.reader, null).status()).isEqualTo(200);
        assertThat(this.send("GET", path("/proposals/1/trail"), this.reader, null).status()).isEqualTo(200);
        final int discussion = this.discussionOf(1);
        this.expect(201, "POST", path("/discussions/" + discussion + "/posts"), this.owner, Map.of("body", "Hello."));
        final Reply posts = this.send("GET", path("/discussions/" + discussion + "/posts"), this.reader, null);
        assertThat(posts.status()).as(posts.body().toString()).isEqualTo(200);
        final Reply read = this.send("PUT", path("/discussions/" + discussion + "/read"), this.reader,
                Map.of("upTo", 1));
        assertThat(read.status()).as(read.body().toString()).isBetween(200, 204);
    }

    @Test
    @DisplayName("a reader of a public project is refused every write action, and nothing is stored")
    void readerWritesNothing() throws IOException {
        final int discussion = this.discussionOf(1);
        final int proposals = this.count("SELECT count(*) FROM proposal p JOIN project pr ON pr.id = p.project_id "
                + "WHERE pr.key = ?");
        final int posts = this.count("SELECT count(*) FROM post po JOIN discussion d ON d.id = po.discussion_id "
                + "JOIN project pr ON pr.id = d.project_id WHERE pr.key = ?");
        final int topics = this.count("SELECT count(*) FROM discussion d JOIN project pr ON pr.id = d.project_id "
                + "WHERE pr.key = ?");
        final int positions = this.count("SELECT count(*) FROM proposal_position po JOIN proposal p "
                + "ON p.id = po.proposal_id "
                + "JOIN project pr ON pr.id = p.project_id WHERE pr.key = ?");

        this.refused("start a proposal", "POST", path("/proposals"), Map.of("title", "Reader here"));
        this.refused("save a draft of their own proposal", "PUT", path("/proposals/2/draft"), Map.of("draftVersion",
                2, "templateVersion", 1, "title", "Changed", "fields", Map.of(), "sections", Map.of("summary", "S",
                        "motivation", "M", "design", "D")));
        this.refused("publish a version", "POST", path("/proposals/2/revisions"), Map.of("draftVersion", 2,
                "message", ""));
        this.refused("move their own proposal", "POST", path("/proposals/2/state"), Map.of("from", "draft", "to",
                "review"));
        this.refused("take a position", "PUT", path("/proposals/1/revisions/1/positions/mine"), Map.of("stance",
                "support"));
        this.refused("withdraw a position", "DELETE", path("/proposals/1/revisions/1/positions/mine"), null);
        this.refused("post", "POST", path("/discussions/" + discussion + "/posts"), Map.of("body",
                "Reader here: can I post?"));
        this.refused("open a topic", "POST", path("/discussions"), Map.of("title", "Reader topic", "body", "Hi"));

        assertThat(this.count("SELECT count(*) FROM proposal p JOIN project pr ON pr.id = p.project_id "
                + "WHERE pr.key = ?")).isEqualTo(proposals);
        assertThat(this.count("SELECT count(*) FROM post po JOIN discussion d ON d.id = po.discussion_id "
                + "JOIN project pr ON pr.id = d.project_id WHERE pr.key = ?")).isEqualTo(posts);
        assertThat(this.count("SELECT count(*) FROM discussion d JOIN project pr ON pr.id = d.project_id "
                + "WHERE pr.key = ?")).isEqualTo(topics);
        assertThat(this.count("SELECT count(*) FROM proposal_position po JOIN proposal p "
                + "ON p.id = po.proposal_id "
                + "JOIN project pr ON pr.id = p.project_id WHERE pr.key = ?")).isEqualTo(positions);
        assertThat(this.send("GET", path("/proposals/2/draft"), this.owner, null).body().path("title").asString())
                .isEqualTo("Mine");
    }

    @Test
    @DisplayName("in a public project a member and a signed-in person it does not name still post and take positions")
    void othersTakePart() throws IOException {
        final int discussion = this.discussionOf(1);
        for (final UUID person : new UUID[] {this.member, this.stranger}) {
            this.expect(201, "POST", path("/discussions/" + discussion + "/posts"), person, Map.of("body",
                    "I take part."));
            this.expect(200, "PUT", path("/proposals/1/revisions/1/positions/mine"), person, Map.of("stance",
                    "support"));
        }
        this.expect(201, "POST", path("/proposals"), this.stranger, Map.of("title", "Stranger's"));
    }

    @Test
    @DisplayName("the may-post and may-start answers are exactly what posting and starting do, for every person")
    void answersMatchEnforcement() throws IOException {
        final int discussion = this.discussionOf(1);
        for (final UUID person : new UUID[] {this.owner, this.member, this.stranger, this.reader, null}) {
            final String who = person == null ? "signed out" : person.equals(this.reader) ? "reader" : "taker";
            final boolean mayPost = this.send("GET", path("/proposals/1/discussion"), person, null).body()
                    .path("mayPost").asBoolean();
            final boolean mayStart = this.send("GET", path(""), person, null).body().path("mayCreateProposal")
                    .asBoolean();
            final int posted = this.send("POST", path("/discussions/" + discussion + "/posts"), person,
                    Map.of("body", "Check.")).status();
            final int started = this.send("POST", path("/proposals"), person, Map.of("title", "Check")).status();
            assertThat(mayPost).as(who).isEqualTo(posted == 201);
            assertThat(mayStart).as(who).isEqualTo(started == 201);
            assertThat(mayPost).as(who).isEqualTo(person != null && !person.equals(this.reader));
        }
    }

    @Test
    @DisplayName("a reader who is also a decider keeps the decider's rights")
    void deciderStaysDecider() throws IOException {
        this.expect(200, "PUT", path("/deciders"), this.owner, Map.of("deciders", new UUID[] {this.owner,
                this.reader}));
        final int discussion = this.discussionOf(1);
        this.expect(201, "POST", path("/discussions/" + discussion + "/posts"), this.reader, Map.of("body",
                "As decider."));
    }

    /**
     * Expects the reader to be refused an action.
     *
     * @param what   what the reader tries, for the failure message
     * @param method the method
     * @param path   the address
     * @param body   the body, or {@code null}
     * @throws IOException if the request fails
     */
    private void refused(@NotNull final String what, @NotNull final String method, @NotNull final String path,
                         @Nullable final Object body) throws IOException {
        final Reply reply = this.send(method, path, this.reader, body);
        assertThat(reply.status()).as(what + ": " + reply.body()).isEqualTo(403);
    }

    /**
     * Saves a draft with every required section and publishes it as the next version.
     *
     * @param author who writes
     * @param number the proposal's number
     * @param title  the title
     * @throws IOException if a request fails
     */
    private void publish(@NotNull final UUID author, final int number, @NotNull final String title)
            throws IOException {
        this.expect(200, "PUT", path("/proposals/" + number + "/draft"), author, Map.of("draftVersion", 1,
                "templateVersion", 1, "title", title, "fields", Map.of(), "sections", Map.of("summary", "S",
                        "motivation", "M", "design", "D")));
        this.expect(201, "POST", path("/proposals/" + number + "/revisions"), author, Map.of("draftVersion", 2,
                "message", ""));
    }

    /**
     * Returns the number of a proposal's discussion.
     *
     * @param proposal the proposal's number
     * @return the discussion's number
     * @throws IOException if the request fails
     */
    private int discussionOf(final int proposal) throws IOException {
        final Reply found = this.send("GET", path("/proposals/" + proposal + "/discussion"), this.owner, null);
        assertThat(found.status()).as(found.body().toString()).isEqualTo(200);
        return found.body().path("number").asInt();
    }

    /**
     * Counts rows of this project.
     *
     * @param sql a count query with the project key as its only parameter
     * @return the count
     */
    private int count(@NotNull final String sql) {
        return this.database.sql(sql).param(this.key).query(Integer.class).single();
    }

    /**
     * Returns an address below the project.
     *
     * @param rest what follows the project's address
     * @return the address
     */
    @NotNull
    private String path(@NotNull final String rest) {
        return "/api/v1/projects/" + this.key + rest;
    }

    /**
     * Returns the identifier of an account.
     *
     * @param username the username
     * @return the identifier
     */
    @NotNull
    private UUID account(@NotNull final String username) {
        return this.rows.findByUsername(username).orElseThrow().id();
    }

    /**
     * Sends a request.
     *
     * @param method the method
     * @param path   the address
     * @param person who sends it, or {@code null} for nobody
     * @param body   the body, or {@code null}
     * @return the reply
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply send(@NotNull final String method, @NotNull final String path, @Nullable final UUID person,
                       @Nullable final Object body) throws IOException {
        return this.api.send(method, path, person, body);
    }

    /**
     * Sends a request and checks its status.
     *
     * @param status the status expected
     * @param method the method
     * @param path   the address
     * @param person who sends it
     * @param body   the body
     * @throws IOException if the request fails
     */
    private void expect(final int status, @NotNull final String method, @NotNull final String path,
                        @NotNull final UUID person, @NotNull final Object body) throws IOException {
        final Reply reply = this.api.send(method, path, person, body);
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(status);
    }
}
