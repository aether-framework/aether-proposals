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


package de.splatgames.aether.proposals.server.proposal.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks that every request naming a version a proposal does not have answers with the {@code version-not-found}
 * problem, so a client can tell a missing version from a missing proposal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class MissingVersionTest {

    /**
     * The owner of the project and author of the proposal.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * The client.
     */
    private ApiClient api;

    /**
     * The key of the test's project.
     */
    private String key;

    /**
     * Creates a project with one proposal that has one published version.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void proposal() throws IOException {
        this.api = new ApiClient(this.port);
        this.key = ProposalRig.uniqueKey("ver");
        this.expect(201, "POST", "/api/v1/projects", Map.of("key", this.key, "name", "Versions", "visibility", "public",
                "numberPrefix", "V", "numberWidth", 2, "preset", "simple"));
        this.expect(201, "POST", this.proposal(""), Map.of("title", "One"));
        this.expect(200, "PUT", this.proposal("/1/draft"), Map.of("draftVersion", 1, "templateVersion", 1, "title",
                "One", "fields", Map.of(), "sections", Map.of("summary", "S", "motivation", "M", "design", "D")));
        this.expect(201, "POST", this.proposal("/1/revisions"), Map.of("draftVersion", 2, "message", ""));
    }

    @Test
    @DisplayName("reading, comparing or taking a position on a version that does not exist is version-not-found")
    void missingVersion() throws IOException {
        for (final String path : new String[] {"/1/revisions/2", "/1/revisions/0", "/1/revisions/2/positions",
            "/1/diff?from=1&to=2"}) {
            final Reply missing = this.api.send("GET", this.proposal(path), null, null);
            assertThat(missing.status()).as(path).isEqualTo(404);
            assertThat(missing.problem()).as(path).isEqualTo("version-not-found");
            assertThat(missing.body().path("detail").asString()).as(path).contains("has no version");
        }
        final Reply position = this.api.send("PUT", this.proposal("/1/revisions/5/positions/mine"), OWNER,
                Map.of("stance", "support"));
        assertThat(position.status()).isEqualTo(404);
        assertThat(position.problem()).isEqualTo("version-not-found");
        final Reply noProposal = this.api.send("GET", this.proposal("/9/revisions/1"), null, null);
        assertThat(noProposal.status()).isEqualTo(404);
        assertThat(noProposal.problem()).as("a missing proposal is not a missing version")
                .isNotEqualTo("version-not-found");
    }

    /**
     * Returns the path below the test project's proposals.
     *
     * @param rest the rest of the path
     * @return the path
     */
    @NotNull
    private String proposal(@NotNull final String rest) {
        return "/api/v1/projects/" + this.key + "/proposals" + rest;
    }

    /**
     * Sends a request as the owner and expects a status.
     *
     * @param status the expected status
     * @param method the method
     * @param path   the path
     * @param body   the body
     * @throws IOException if the request fails
     */
    private void expect(final int status, @NotNull final String method, @NotNull final String path,
                        @NotNull final Object body) throws IOException {
        final Reply reply = this.api.send(method, path, OWNER, body);
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(status);
    }
}
