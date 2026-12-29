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

import de.splatgames.aether.proposals.server.testing.ApiDescriptions;
import de.splatgames.aether.proposals.server.testing.ServerClient;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks the addresses every installation answers on: the health check for Compose and the problem documents of the
 * API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ServerAddressesTest {

    /**
     * The port of the started server.
     */
    @LocalServerPort
    private int port;

    /**
     * The warm-up that builds the description of the API; awaited so the request is served from the cache.
     */
    @Autowired
    private ApiDescriptionWarmup warmup;

    @Test
    @DisplayName("the health check answers UP and nothing else, since the database is there")
    void healthIsUp() throws IOException {
        final HttpResponse<String> response = new ServerClient(this.port).get("/actuator/health", "application/json");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    @DisplayName("an unknown API address answers 404 as a problem document")
    void unknownApiAddressIsProblem() throws IOException {
        final HttpResponse<String> response = new ServerClient(this.port).get("/api/v1/nothing-here",
                "application/json");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body()).contains("\"status\":404", "\"title\":\"Not Found\"");
    }

    @Test
    @DisplayName("the management endpoints other than health are closed")
    void otherManagementEndpointsAreClosed() throws IOException {
        final HttpResponse<String> response = new ServerClient(this.port).get("/actuator/env", "application/json");

        assertThat(response.statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("the description of the API is public")
    void openApiIsPublic() throws IOException {
        ApiDescriptions.awaitBuilt(this.warmup);

        final HttpResponse<String> response = new ServerClient(this.port).get("/api/openapi", "application/json");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).startsWith("{\"openapi\":\"3.");
    }
}
