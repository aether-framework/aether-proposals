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
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ApiDescriptions;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks that the description of the API is built once the application is ready and that every request, whatever
 * language it asks for, is served that one description.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ApiDescriptionWarmupTest {

    /**
     * The port of the started server.
     */
    @LocalServerPort
    private int port;

    /**
     * The warm-up under test.
     */
    @Autowired
    private ApiDescriptionWarmup warmup;

    @Test
    @DisplayName("the warm-up ends on its own after the start, and a second start changes nothing")
    void builtAfterStart() {
        this.warmup.start();

        ApiDescriptions.awaitBuilt(this.warmup);

        assertThat(this.warmup.ready()).isCompleted();
    }

    @Test
    @DisplayName("requests in English, German and without a language get the same description")
    void oneDescription() throws IOException {
        ApiDescriptions.awaitBuilt(this.warmup);

        final Reply plain = new ApiClient(this.port).send("GET", "/api/openapi", null, null);
        final Reply german = new ApiClient(this.port).header("Accept-Language", "de-DE,de;q=0.9")
                .send("GET", "/api/openapi", null, null);
        final Reply english = new ApiClient(this.port).header("Accept-Language", "en-US")
                .send("GET", "/api/openapi", null, null);

        assertThat(plain.status()).isEqualTo(200);
        assertThat(plain.body().path("paths").size()).isPositive();
        assertThat(german.body()).isEqualTo(plain.body());
        assertThat(english.body()).isEqualTo(plain.body());
    }
}
