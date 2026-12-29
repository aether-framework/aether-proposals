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

package de.splatgames.aether.proposals.server.identity.account;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks that the proposal process acts for the person a browser session is signed in as, and for nobody else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SessionCurrentActorTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private AccountRows rows;

    @Autowired
    private RecordingConfirmationMailer mailer;

    @AfterEach
    void tearDown() {
        this.mailer.reset();
    }

    @Test
    @DisplayName("a signed-in account writes to the proposal process as the person of its account id")
    void signedIn() throws IOException {
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port).signIn(member);

        final Reply created = this.createProject(browser);

        assertThat(created.status()).as(created.body().toString()).isEqualTo(201);
        assertThat(created.body().toString()).contains(this.rows.findByUsername(member).orElseThrow().id().toString());
    }

    @Test
    @DisplayName("nobody signed in, and an account that still has to set up a sign-in method, write as nobody")
    void nobody() throws IOException {
        assertThat(this.createProject(new ApiClient(this.port)).status()).isEqualTo(401);

        ApiClient.administrator(this.port);
        this.mailer.available(false);
        final String name = TestAccounts.freshName();
        final Answer made = ApiClient.administrator(this.port).post("/api/v1/accounts", Map.of("username", name,
                "displayName", name, "email", name + "@example.org", "role", "MEMBER"));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        final ApiClient unfinished = new ApiClient(this.port);
        unfinished.get("/api/v1/setup");
        assertThat(unfinished.post("/api/v1/sign-in/set-up-link", Map.of("token", URI.create(made.tree().get("link")
                .stringValue()).getFragment())).status()).isEqualTo(200);

        assertThat(this.createProject(unfinished).status()).isEqualTo(401);
    }

    /**
     * Creates a public project with the browser's session.
     *
     * @param browser the browser
     * @return the reply
     * @throws IOException if the request fails
     */
    @NotNull
    private Reply createProject(@NotNull final ApiClient browser) throws IOException {
        final String key = "s" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return browser.send("POST", "/api/v1/projects", null, Map.of("key", key, "name", "Session", "visibility",
                "public", "numberPrefix", "S", "numberWidth", 3, "preset", "reviewed"));
    }
}
