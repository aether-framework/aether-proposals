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
 * Tests that every decision reaches the inbox as an entry of its own, which names its outcome and quotes its reason:
 * two decisions in a row never fold into one entry, so the first one's reason is never lost.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DecisionNewsTest {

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
     * The owner of the project, who decides.
     */
    private UUID owner;

    /**
     * The author of the proposal.
     */
    private UUID writer;

    /**
     * A reader who follows only what is important.
     */
    private UUID follower;

    /**
     * The project.
     */
    private String project;

    /**
     * The proposal's number.
     */
    private int number;

    /**
     * Creates the people and a proposal of the writer in review, which the follower follows for what is important.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void staged() throws IOException {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
        this.owner = this.rig.person();
        this.writer = this.rig.person();
        this.follower = this.rig.person();
        this.project = this.rig.project(this.owner, "public");
        this.number = this.rig.review(this.project, this.writer, "Smooth pans");
        this.rig.watch(this.follower, this.project, "proposal", this.number, "important");
    }

    @Test
    @DisplayName("an accept and an implement a minute apart keep an entry each, with its outcome and its reason")
    void eachDecisionKeepsItsEntry() throws IOException {
        this.rig.accept(this.project, this.number, this.owner, "The benchmark shows a clear win.");
        this.rig.expect(201, "POST", "/api/v1/projects/" + this.project + "/proposals/" + this.number + "/decisions",
                this.owner, Map.of("from", "accepted", "to", "implemented", "revision", 1, "reason",
                        "Shipped in 0.5.0."));

        for (final UUID person : List.of(this.writer, this.follower)) {
            final List<JsonNode> decided = this.entries(person, "decision");
            assertThat(decided).as("one entry per decision").hasSize(2);
            final JsonNode implemented = decided.get(0);
            final JsonNode accepted = decided.get(1);
            assertThat(implemented.path("from").asString()).isEqualTo("Accepted");
            assertThat(implemented.path("to").asString()).isEqualTo("Implemented");
            assertThat(implemented.path("excerpt").asString()).isEqualTo("Shipped in 0.5.0.");
            assertThat(accepted.path("from").asString()).isEqualTo("Review");
            assertThat(accepted.path("to").asString()).isEqualTo("Accepted");
            assertThat(accepted.path("excerpt").asString()).isEqualTo("The benchmark shows a clear win.");
            for (final JsonNode entry : decided) {
                assertThat(entry.path("unread").asBoolean()).isTrue();
                assertThat(entry.path("lastActor").asString()).isEqualTo(this.owner.toString());
                assertThat(entry.path("posts").asInt()).as("a decision is told, not counted as a post").isZero();
                assertThat(entry.path("link").asString())
                        .startsWith("/p/" + this.project + "/" + this.number + "#post-");
            }
            assertThat(implemented.path("link").asString()).isNotEqualTo(accepted.path("link").asString());
            assertThat(this.rig.inbox(person)).as("the decision posts are not told again as plain posts")
                    .noneSatisfy(entry -> assertThat(entry.path("reason").asString()).isEqualTo("activity"));
            assertThat(this.rig.mails(this.rig.email(person), "notification.decision")).isEqualTo(2);
        }
        assertThat(this.entries(this.owner, "decision")).as("the decider is not told").isEmpty();
    }

    @Test
    @DisplayName("a new decision makes only its own entry unread: the one read before stays read")
    void newDecisionLeavesTheReadOne() throws IOException {
        this.rig.accept(this.project, this.number, this.owner, "The benchmark shows a clear win.");
        final JsonNode first = this.entries(this.writer, "decision").getFirst();
        this.rig.expect(200, "POST", "/api/v1/notifications/inbox/" + first.path("id").asString() + "/read",
                this.writer, null);

        this.rig.expect(201, "POST", "/api/v1/projects/" + this.project + "/proposals/" + this.number + "/decisions",
                this.owner, Map.of("from", "accepted", "to", "implemented", "revision", 1, "reason",
                        "Shipped in 0.5.0."));
        final List<JsonNode> decided = this.entries(this.writer, "decision");
        assertThat(decided).hasSize(2);
        assertThat(decided.get(0).path("to").asString()).isEqualTo("Implemented");
        assertThat(decided.get(0).path("unread").asBoolean()).as("the new decision is unread").isTrue();
        assertThat(decided.get(1).path("id").asString()).isEqualTo(first.path("id").asString());
        assertThat(decided.get(1).path("unread").asBoolean()).as("the read one stays read").isFalse();
    }

    /**
     * Returns a person's entries of one reason for the proposal, newest first.
     *
     * @param person the person
     * @param reason the reason
     * @return the entries
     * @throws IOException if the request fails
     */
    @NotNull
    private List<JsonNode> entries(@NotNull final UUID person, @NotNull final String reason) throws IOException {
        final List<JsonNode> found = new ArrayList<>();
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("reason").asString().equals(reason) && entry.path("project").asString()
                    .equals(this.project) && entry.path("proposal").asInt() == this.number) {
                found.add(entry);
            }
        }
        return found;
    }
}
