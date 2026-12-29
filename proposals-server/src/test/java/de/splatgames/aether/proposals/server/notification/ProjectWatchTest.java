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
import tools.jackson.databind.JsonNode;

/**
 * Who watches a project without choosing to: the person who creates it and the people who become its members, so the
 * first proposal of a new project reaches them, while a level someone chose always stays.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProjectWatchTest {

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
     * Creates the rig.
     */
    @BeforeEach
    void rig() {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
    }

    @Test
    @DisplayName("the person who creates a project watches all of it and hears of a topic a member opens")
    void creatorWatches() throws IOException {
        final UUID owner = this.rig.person();
        final UUID member = this.rig.person();
        final String project = this.rig.project(owner, "private");
        this.join(project, owner, member, "member");

        final JsonNode watch = this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions/" + project
                + "/project/0", owner, null);
        assertThat(watch.path("level").asString()).isEqualTo("all");
        assertThat(watch.path("origin").asString()).isEqualTo("member");

        final int topic = this.rig.topic(project, member, "First");
        assertThat(this.reasons(owner, topic)).isEqualTo("activity");
    }

    @Test
    @DisplayName("a member hears of the first version its owner publishes while the proposal is in its first state")
    void memberHearsFirstVersion() throws IOException {
        final UUID owner = this.rig.person();
        final UUID member = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "private");
        this.join(project, owner, member, "member");
        this.join(project, owner, reader, "reader");

        final String base = "/api/v1/projects/" + project + "/proposals";
        final int number = this.rig.expect(201, "POST", base, owner, Map.of("title", "Includes")).path("proposal")
                .path("number").asInt();
        this.rig.expect(200, "PUT", base + "/" + number + "/draft", owner, Map.of("draftVersion", 1,
                "templateVersion", 1, "title", "Includes", "fields", Map.of(), "sections", Map.of("summary",
                        "About includes.", "motivation", "Because.", "design", "Like this.")));
        this.rig.expect(201, "POST", base + "/" + number + "/revisions", owner, Map.of("draftVersion", 2,
                "message", ""));

        final JsonNode entry = this.proposalEntry(member, number);
        assertThat(entry).as("the member's inbox: %s", this.rig.inbox(member)).isNotNull();
        assertThat(entry.path("reason").asString()).isEqualTo("version");
        assertThat(this.proposalEntry(reader, number)).as("a reader chose nothing and watches nothing").isNull();
        assertThat(this.proposalEntry(owner, number)).as("nobody hears of their own version").isNull();
    }

    @Test
    @DisplayName("a level the person chose for the project stays when they become a member, muting included")
    void choiceStays() throws IOException {
        final UUID owner = this.rig.person();
        final UUID member = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.watch(member, project, "project", 0, "none");
        this.join(project, owner, member, "member");

        final JsonNode watch = this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions/" + project
                + "/project/0", member, null);
        assertThat(watch.path("level").asString()).isEqualTo("none");
        assertThat(watch.path("origin").asString()).isEqualTo("chosen");
        final int topic = this.rig.topic(project, owner, "Quiet");
        assertThat(this.reasons(member, topic)).isNull();
    }

    @Test
    @DisplayName("a reader who becomes a member starts to watch the project")
    void readerPromoted() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "private");
        this.join(project, owner, reader, "reader");
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions/" + project + "/project/0", reader,
                null).path("level").isNull()).isTrue();

        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/members/" + reader, owner,
                Map.of("role", "member"));
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/subscriptions/" + project + "/project/0", reader,
                null).path("level").asString()).isEqualTo("all");
    }

    /**
     * Adds a person to a project.
     *
     * @param project the project key
     * @param owner   the owner, who adds them
     * @param person  the person
     * @param role    {@code member} or {@code reader}
     * @throws IOException if the request fails
     */
    private void join(@NotNull final String project, @NotNull final UUID owner, @NotNull final UUID person,
                      @NotNull final String role) throws IOException {
        this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/members", owner,
                Map.of("login", this.rig.username(person), "role", role));
    }

    /**
     * Returns the reason of a person's entry for a discussion.
     *
     * @param person     the person
     * @param discussion the discussion number
     * @return the reason, or {@code null} without an entry
     * @throws IOException if the request fails
     */
    @Nullable
    private String reasons(@NotNull final UUID person, final int discussion) throws IOException {
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("discussion").asInt() == discussion && entry.path("proposal").isNull()) {
                return entry.path("reason").asString();
            }
        }
        return null;
    }

    /**
     * Returns a person's entry for a proposal.
     *
     * @param person the person
     * @param number the proposal number
     * @return the entry, or {@code null} without one
     * @throws IOException if the request fails
     */
    @Nullable
    private JsonNode proposalEntry(@NotNull final UUID person, final int number) throws IOException {
        for (final JsonNode entry : this.rig.inbox(person)) {
            if (entry.path("proposal").asInt(-1) == number) {
                return entry;
            }
        }
        return null;
    }
}
