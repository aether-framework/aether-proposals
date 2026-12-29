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
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
 * An ask for a state change through the API: it reaches the people who may make the move in the inbox, by mail and
 * in the feed, every reader sees it on the proposal with who it waits for, only those people may decline it, and the
 * decline reaches the asker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class AskNotificationTest {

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
     * The rig.
     */
    private NotificationRig rig;

    /**
     * The owner of the project.
     */
    private UUID owner;

    /**
     * The decider of the project.
     */
    private UUID decider;

    /**
     * The author of the proposal.
     */
    private UUID author;

    /**
     * A reader who holds no role.
     */
    private UUID reader;

    /**
     * The project, under the staged preset: deciders advance a proposal, its authors ask them to.
     */
    private String project;

    /**
     * Creates the people, the project and a published proposal of the author in its first stage.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void staged() throws IOException {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
        this.owner = this.rig.person();
        this.decider = this.rig.person();
        this.author = this.rig.person();
        this.reader = this.rig.person();
        this.project = ProposalRig.uniqueKey("asks");
        this.rig.expect(201, "POST", "/api/v1/projects", this.owner, Map.of("key", this.project, "name", "Asks",
                "visibility", "public", "numberPrefix", "S", "numberWidth", 3, "preset", "staged"));
        this.rig.expect(200, "PUT", "/api/v1/projects/" + this.project + "/deciders", this.owner,
                Map.of("deciders", List.of(this.decider)));
        final String base = "/api/v1/projects/" + this.project + "/proposals";
        this.rig.expect(201, "POST", base, this.author, Map.of("title", "Pattern matching"));
        this.rig.expect(200, "PUT", base + "/1/draft", this.author, Map.of("draftVersion", 1, "templateVersion", 1,
                "title", "Pattern matching", "fields", Map.of("champion", this.author.toString()), "sections",
                Map.of("problem", "Casts everywhere.", "sketch", "A match expression.")));
        this.rig.expect(201, "POST", base + "/1/revisions", this.author, Map.of("draftVersion", 2, "message", ""));
    }

    /**
     * Returns the proposal as a person reads it.
     *
     * @param person the reader
     * @return the proposal body
     * @throws IOException if the request fails
     */
    @NotNull
    private JsonNode proposal(@NotNull final UUID person) throws IOException {
        return this.rig.expect(200, "GET", "/api/v1/projects/" + this.project + "/proposals/1", person, null);
    }

    /**
     * Returns the reasons of a person's inbox entries for the project, newest first.
     *
     * @param person the person
     * @return the reasons
     * @throws IOException if the request fails
     */
    @NotNull
    private List<String> reasons(@NotNull final UUID person) throws IOException {
        final List<String> reasons = new ArrayList<>();
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("project").asString().equals(this.project)) {
                reasons.add(entry.path("reason").asString());
            }
        }
        return reasons;
    }

    @Test
    @DisplayName("an ask reaches the owner and the decider in the inbox and by mail, not the asker, and links to the "
            + "proposal")
    void askReachesTheDeciders() throws IOException {
        this.rig.expect(201, "POST", "/api/v1/projects/" + this.project + "/proposals/1/asks", this.author,
                Map.of("from", "stage-0", "to", "stage-1", "reason", "Ready for a first look."));

        for (final UUID asked : List.of(this.owner, this.decider)) {
            final JsonNode entry = this.rig.inbox(asked).get(0);
            assertThat(entry.path("reason").asString()).isEqualTo("request");
            assertThat(entry.path("unread").asBoolean()).isTrue();
            assertThat(entry.path("posts").asInt()).as("an ask is no post").isZero();
            assertThat(entry.path("lastActor").asString()).isEqualTo(this.author.toString());
            assertThat(entry.path("link").asString()).isEqualTo("/p/" + this.project + "/1");
            assertThat(this.rig.mails(this.rig.email(asked), "notification.request")).isEqualTo(1);
        }
        assertThat(this.reasons(this.author)).doesNotContain("request");
        assertThat(this.reasons(this.reader)).isEmpty();
        final String feed = new String(this.rig.raw("GET", "/api/v1/projects/" + this.project
                + "/proposals/1/feed.atom").body(), StandardCharsets.UTF_8);
        assertThat(feed).contains("move to Stage 1: Proposal asked for").doesNotContain("stage-1");
    }

    @Test
    @DisplayName("every reader sees the open ask with who it waits for; only who could make the move may decline it")
    void askVisiblePerRole() throws IOException {
        this.rig.expect(201, "POST", "/api/v1/projects/" + this.project + "/proposals/1/asks", this.author,
                Map.of("from", "stage-0", "to", "stage-1", "reason", ""));

        for (final UUID person : new UUID[] {this.reader, this.author, this.decider, this.owner, null}) {
            final JsonNode asks = this.proposal(person).path("asks");
            assertThat(asks).as("asks seen by %s", person).hasSize(1);
            final JsonNode ask = asks.get(0);
            assertThat(ask.path("to").asString()).isEqualTo("stage-1");
            assertThat(ask.path("actor").path("person").asString()).isEqualTo(this.author.toString());
            final List<String> waiting = new ArrayList<>();
            ask.path("waitingFor").forEach(id -> waiting.add(id.asString()));
            assertThat(waiting).containsExactly(this.owner.toString(), this.decider.toString());
            assertThat(ask.path("mayDecline").asBoolean()).as("may %s decline", person)
                    .isEqualTo(this.decider.equals(person) || this.owner.equals(person));
        }
        final String declines = "/api/v1/projects/" + this.project + "/proposals/1/asks/declines";
        assertThat(this.rig.expect(409, "POST", declines, this.author, Map.of("to", "stage-1", "reason", "No"))
                .path("type").asString()).endsWith("transition-refused");
        this.rig.expect(422, "POST", declines, this.decider, Map.of("to", "stage-1", "reason", ""));
    }

    @Test
    @DisplayName("a decline ends the ask for everyone, shows its reason, and reaches the asker; asking again works")
    void declineReachesTheAsker() throws IOException {
        final String asks = "/api/v1/projects/" + this.project + "/proposals/1/asks";
        this.rig.expect(201, "POST", asks, this.author, Map.of("from", "stage-0", "to", "stage-1", "reason", ""));

        this.rig.expect(201, "POST", asks + "/declines", this.decider, Map.of("to", "stage-1", "reason",
                "The sketch needs an example."));

        final JsonNode entry = this.rig.inbox(this.author).get(0);
        assertThat(entry.path("reason").asString()).isEqualTo("declined");
        assertThat(entry.path("unread").asBoolean()).isTrue();
        assertThat(entry.path("link").asString()).isEqualTo("/p/" + this.project + "/1");
        assertThat(this.rig.mails(this.rig.email(this.author), "notification.declined")).isEqualTo(1);
        for (final UUID person : List.of(this.reader, this.author, this.owner)) {
            final JsonNode seen = this.proposal(person);
            assertThat(seen.path("asks")).isEmpty();
            assertThat(seen.path("declined")).singleElement().satisfies(declined -> {
                assertThat(declined.path("kind").asString()).isEqualTo("ask-declined");
                assertThat(declined.path("reason").asString()).isEqualTo("The sketch needs an example.");
            });
        }
        assertThat(this.rig.expect(409, "POST", asks + "/declines", this.decider, Map.of("to", "stage-1",
                "reason", "Again")).path("type").asString()).endsWith("ask-not-open");

        this.rig.expect(201, "POST", asks, this.author, Map.of("from", "stage-0", "to", "stage-1", "reason",
                "Example added."));
        final JsonNode again = this.proposal(this.reader);
        assertThat(again.path("asks")).hasSize(1);
        assertThat(again.path("declined")).isEmpty();
    }
}
