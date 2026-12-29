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

package de.splatgames.aether.proposals.server.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks that answering the browser application's routes with its page leaves the server's own paths alone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ClientRoutesTest {

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("an unknown API path is still not found, answered with a problem and not with the page")
    void unknownApiPath() {
        final ApiClient.Answer answer = new ApiClient(this.port).get("/api/v1/does-not-exist");

        assertThat(answer.status()).as(answer.body()).isEqualTo(404);
        assertThat(answer.contentType()).startsWith("application/problem+json");
        assertThat(answer.body()).doesNotContain("<html", "<div id=\"root\"");
    }

    @Test
    @DisplayName("an API endpoint keeps its own answer")
    void apiEndpoint() {
        final ApiClient.Answer answer = new ApiClient(this.port).get("/api/v1/projects");

        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        assertThat(answer.contentType()).startsWith("application/json");
    }

    @Test
    @DisplayName("a deep link is answered with the page if the server has it, else not found, and never fails")
    void deepLink() {
        final ApiClient.Answer answer = new ApiClient(this.port).get("/p/AP/12");

        assertThat(answer.status()).as(answer.body()).isIn(200, 404);
        if (answer.status() == 200) {
            assertThat(answer.contentType()).startsWith("text/html");
        }
    }
}
