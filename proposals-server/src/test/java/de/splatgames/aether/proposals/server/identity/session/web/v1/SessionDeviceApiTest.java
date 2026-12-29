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

package de.splatgames.aether.proposals.server.identity.session.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Tests that the session list names the browser of each session and ends one other session on its own, without
 * handing out anything that would take a session over, and without touching another account's sessions.
 */
@ServerTest
class SessionDeviceApiTest {

    /** A desktop browser. */
    private static final String FIREFOX = "Mozilla/5.0 (X11; Linux x86_64; rv:146.0) Gecko/20100101 Firefox/146.0";

    /** A phone browser. */
    private static final String PHONE = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like "
            + "Gecko) Chrome/143.0.0.0 Mobile Safari/537.36";

    /** The port of the running server. */
    @LocalServerPort
    private int port;

    /** The accounts, to make members. */
    @Autowired
    private Accounts accounts;

    /** The database, to look at the stored sessions. */
    @Autowired
    private JdbcClient jdbc;

    /** Sets the instance up before the tests make their members. */
    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
    }

    @Test
    @DisplayName("each listed session carries the browser it was signed in with, and a handle that is no session id")
    void namesTheBrowser() {
        final String max = TestAccounts.member(this.accounts);
        final ApiClient laptop = new ApiClient(this.port).header("User-Agent", FIREFOX).signIn(max);
        new ApiClient(this.port).header("User-Agent", PHONE).signIn(max);

        final List<JsonNode> sessions = this.sessions(laptop);

        assertThat(sessions).hasSize(2);
        assertThat(sessions).extracting(session -> session.get("userAgent").stringValue())
                .containsExactlyInAnyOrder(FIREFOX, PHONE);
        assertThat(sessions.stream().filter(session -> session.get("current").booleanValue()).toList())
                .singleElement().satisfies(session -> assertThat(session.get("userAgent").stringValue())
                        .isEqualTo(FIREFOX));
        final List<String> secrets = this.jdbc.sql("SELECT session_id FROM spring_session WHERE principal_name = ?")
                .param(max).query(String.class).list();
        final List<String> primaries = this.jdbc.sql("SELECT primary_id FROM spring_session WHERE principal_name = ?")
                .param(max).query(String.class).list();
        for (final JsonNode session : sessions) {
            final String id = session.get("id").stringValue();
            assertThat(id).isNotBlank();
            assertThat(secrets).noneMatch(secret -> secret.equals(id) || id.contains(secret));
            assertThat(primaries).noneMatch(primary -> primary.equals(id) || id.contains(primary));
        }
    }

    @Test
    @DisplayName("a very long or missing user agent is kept short or left out, never refused")
    void oddUserAgents() {
        final String max = TestAccounts.member(this.accounts);
        final ApiClient odd = new ApiClient(this.port).header("User-Agent", "x".repeat(5000)).signIn(max);

        final JsonNode session = this.sessions(odd).getFirst();

        assertThat(session.get("userAgent").stringValue()).hasSizeLessThanOrEqualTo(512);
    }

    @Test
    @DisplayName("signing out one other session ends exactly that one; the others and this browser stay signed in")
    void endsOne() {
        final String max = TestAccounts.member(this.accounts);
        final ApiClient laptop = new ApiClient(this.port).header("User-Agent", FIREFOX).signIn(max);
        final ApiClient phone = new ApiClient(this.port).header("User-Agent", PHONE).signIn(max);
        final ApiClient third = new ApiClient(this.port).header("User-Agent", "Other/1.0").signIn(max);
        final String phoneId = this.sessions(laptop).stream()
                .filter(session -> session.get("userAgent").stringValue().equals(PHONE)).findFirst().orElseThrow()
                .get("id").stringValue();

        final Answer ended = laptop.delete("/api/v1/session/list/" + phoneId);

        assertThat(ended.status()).as(ended.body()).isEqualTo(204);
        assertThat(phone.get("/api/v1/account").status()).isEqualTo(401);
        assertThat(third.get("/api/v1/account").status()).isEqualTo(200);
        assertThat(laptop.get("/api/v1/account").status()).isEqualTo(200);
        assertThat(this.sessions(laptop)).hasSize(2);
        assertThat(laptop.delete("/api/v1/session/list/" + phoneId).status()).isEqualTo(404);
        assertThat(this.jdbc.sql("SELECT count(*) FROM security_event e JOIN account a ON a.id = e.subject_id "
                        + "WHERE a.username = ? AND e.kind = 'SESSIONS_ENDED'")
                .param(max).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("this browser's own session and another account's session are not ended by that call")
    void notOwnNotForeign() {
        final String max = TestAccounts.member(this.accounts);
        final String lea = TestAccounts.member(this.accounts);
        final ApiClient laptop = new ApiClient(this.port).signIn(max);
        final ApiClient leas = new ApiClient(this.port).signIn(lea);
        final String own = this.sessions(laptop).getFirst().get("id").stringValue();
        final String foreign = this.sessions(leas).getFirst().get("id").stringValue();

        assertThat(laptop.delete("/api/v1/session/list/" + own).status()).isEqualTo(409);
        assertThat(laptop.delete("/api/v1/session/list/" + foreign).status()).isEqualTo(404);
        assertThat(laptop.delete("/api/v1/session/list/not-a-handle").status()).isEqualTo(404);

        assertThat(laptop.get("/api/v1/account").status()).isEqualTo(200);
        assertThat(leas.get("/api/v1/account").status()).isEqualTo(200);
        assertThat(new ApiClient(this.port).delete("/api/v1/session/list/" + foreign).status()).isIn(401, 403);
        assertThat(leas.get("/api/v1/account").status()).isEqualTo(200);
    }

    /**
     * Lists the sessions the browser sees.
     *
     * @param browser the signed-in browser
     * @return the listed sessions
     */
    @NotNull
    private List<JsonNode> sessions(@NotNull final ApiClient browser) {
        final Answer answer = browser.get("/api/v1/session/list");
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        final List<JsonNode> sessions = new ArrayList<>();
        answer.tree().get("sessions").forEach(sessions::add);
        return sessions;
    }
}
