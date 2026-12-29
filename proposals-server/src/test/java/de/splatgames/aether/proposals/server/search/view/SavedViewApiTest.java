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


package de.splatgames.aether.proposals.server.search.view;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks the refusals of saved views: who may keep views, what a name and a search may be, the limit, and that
 * concurrent saves of one person neither lose a view nor give a number twice.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SavedViewApiTest {

    /**
     * The owner of the project.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Talks to the server.
     */
    private ApiClient api;

    /**
     * The views path of the test's project.
     */
    private String base;

    /**
     * Creates a public project for the test.
     *
     * @throws IOException if the request fails
     */
    @BeforeEach
    void project() throws IOException {
        this.api = new ApiClient(this.port);
        this.base = "/api/v1/projects/" + this.createProject("public") + "/views";
    }

    @Test
    @DisplayName("a name is 1 to 60 characters without control characters; the search one the project knows")
    void validation() throws IOException {
        assertThat(this.create("  ", "").status()).isEqualTo(422);
        assertThat(this.create("x".repeat(61), "").status()).isEqualTo(422);
        assertThat(this.create("Tab\tname", "").status()).isEqualTo(422);
        assertThat(this.create("Long", "x".repeat(501)).status()).isEqualTo(422);
        assertThat(this.api.send("POST", this.base, OWNER, Map.of("name", "No query")).status()).isEqualTo(400);
        final Reply unknown = this.create("Unknown", "status:open");
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(unknown.body().path("key").asString()).isEqualTo("status");
        assertThat(this.create("x".repeat(60), "is:review").status()).isEqualTo(201);
        assertThat(this.api.send("GET", this.base, OWNER, null).body().size()).as("refusals write nothing")
                .isEqualTo(1);
        assertThat(this.api.send("PATCH", this.base + "/1", OWNER, Map.of("name", "No version")).status())
                .isEqualTo(400);
        assertThat(this.api.send("PUT", this.base + "/order", OWNER, Map.of("numbers", List.of(1, 1))).status())
                .isEqualTo(422);
    }

    @Test
    @DisplayName("signed-out readers have no views, and a private project's views are as hidden as the project")
    void access() throws IOException {
        assertThat(this.api.send("GET", this.base, null, null).status()).isEqualTo(401);
        assertThat(this.api.send("POST", this.base, null, Map.of("name", "A", "query", "")).status())
                .isEqualTo(401);
        final String hidden = "/api/v1/projects/" + this.createProject("private") + "/views";
        assertThat(this.api.send("GET", hidden, UUID.randomUUID(), null).status()).isEqualTo(404);
        assertThat(this.api.send("POST", hidden, UUID.randomUUID(), Map.of("name", "A", "query", "")).status())
                .isEqualTo(404);
        assertThat(this.api.send("POST", hidden, OWNER, Map.of("name", "A", "query", "")).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("a person keeps at most 30 views, and a deleted view's number is never given again")
    void limitAndNumbers() throws IOException {
        for (int index = 1; index <= SavedViews.MAX_VIEWS; index++) {
            assertThat(this.create("View " + index, "").status()).isEqualTo(201);
        }
        final Reply over = this.create("One more", "");
        assertThat(over.status()).isEqualTo(409);
        assertThat(over.problem()).isEqualTo("view-limit-reached");
        assertThat(this.api.send("DELETE", this.base + "/30", OWNER, null).status()).isEqualTo(204);
        final Reply again = this.create("One more", "");
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.body().path("number").asInt()).isEqualTo(31);
        assertThat(this.api.send("GET", this.base + "/30", OWNER, null).status()).isIn(404, 405);
    }

    @Test
    @DisplayName("concurrent saves of one person keep every view, give each its own number and one name once")
    void concurrentSaves() throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            final List<Callable<Reply>> distinct = new ArrayList<>();
            final List<Callable<Reply>> same = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                final String name = "Parallel " + index;
                distinct.add(() -> this.create(name, ""));
                same.add(() -> this.create("Same", "is:review"));
            }
            final Set<Integer> numbers = new HashSet<>();
            for (final Future<Reply> future : pool.invokeAll(distinct)) {
                assertThat(future.get().status()).isEqualTo(201);
                numbers.add(future.get().body().path("number").asInt());
            }
            assertThat(numbers).hasSize(8);
            int created = 0;
            for (final Future<Reply> future : pool.invokeAll(same)) {
                final Reply reply = future.get();
                if (reply.status() == 201) {
                    created++;
                } else {
                    assertThat(reply.problem()).isEqualTo("view-name-taken");
                }
            }
            assertThat(created).isEqualTo(1);
            assertThat(this.api.send("GET", this.base, OWNER, null).body().size()).isEqualTo(9);
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * Saves a view.
     *
     * @param name  the name
     * @param query the search
     * @return the response
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply create(@NotNull final String name, @NotNull final String query) throws IOException {
        return this.api.send("POST", this.base, OWNER, Map.of("name", name, "query", query));
    }

    /**
     * Creates a project.
     *
     * @param visibility public or private
     * @return the key
     * @throws IOException if the request fails
     */
    @NotNull
    private String createProject(@NotNull final String visibility) throws IOException {
        final String key = ProposalRig.uniqueKey("views");
        final Reply reply = this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key", key, "name", "Views",
                "visibility", visibility, "numberPrefix", "VW", "numberWidth", 3, "preset", "simple"));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(201);
        return key;
    }
}
