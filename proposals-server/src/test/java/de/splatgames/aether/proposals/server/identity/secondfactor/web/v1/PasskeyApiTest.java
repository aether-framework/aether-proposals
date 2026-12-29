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

package de.splatgames.aether.proposals.server.identity.secondfactor.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.session.SignIn;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Checks passkeys end to end with an authenticator in plain Java.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PasskeyApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private SignInThrottle throttle;

    /**
     * Reads the session rows.
     */
    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        this.throttle.clear();
        ApiClient.administrator(this.port);
    }

    @AfterEach
    void tearDown() {
        this.clock.reset();
    }

    @Test
    @DisplayName("a passkey added on the account page signs in alone, without a username, once per options")
    void signsInAlone() {
        final String username = TestAccounts.member(this.accounts);
        final ApiClient owner = new ApiClient(this.port).signIn(username);
        final SoftwareAuthenticator phone = new SoftwareAuthenticator(ApiClient.origin(this.port));
        assertThat(this.add(owner, phone, "Phone").get("label").stringValue()).isEqualTo("Phone");

        final ApiClient stranger = new ApiClient(this.port);
        final JsonNode options = stranger.post("/api/v1/session/passkey/options", null).tree();
        assertThat(options.get("rpId").stringValue()).isEqualTo("localhost");
        assertThat(options.path("allowCredentials").size()).isZero();
        final Answer signedIn = stranger.post("/api/v1/session/passkey", phone.get(options));
        assertThat(signedIn.status()).as(signedIn.body()).isEqualTo(200);
        assertThat(stranger.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(username);

        assertThat(owner.patch("/api/v1/account/second-factors/passkeys/" + phone.id(), Map.of("label", "Pixel"))
                .tree().get("label").stringValue()).isEqualTo("Pixel");
        final ApiClient replay = new ApiClient(this.port);
        assertThat(replay.post("/api/v1/session/passkey", phone.get(options)).status())
                .as("an answer needs options of its own session").isEqualTo(409);
        assertThat(stranger.post("/api/v1/session/passkey", phone.get(options)).status())
                .as("options are used once").isEqualTo(409);
    }

    @Test
    @DisplayName("a session made only to start a passkey sign-in lives minutes, not hours, and gets the full lifetime "
            + "once someone signs in in it")
    void startsLeaveShortSessions() {
        final String username = TestAccounts.member(this.accounts);
        final SoftwareAuthenticator phone = new SoftwareAuthenticator(ApiClient.origin(this.port));
        this.add(new ApiClient(this.port).signIn(username), phone, "Phone");
        final ApiClient stranger = new ApiClient(this.port);
        final JsonNode options = stranger.post("/api/v1/session/passkey/options", null).tree();
        assertThat(this.idleSeconds(stranger)).isEqualTo(SignIn.STEP_LIFETIME.toSeconds());
        assertThat(stranger.post("/api/v1/session/passkey", phone.get(options)).status()).isEqualTo(200);
        assertThat(this.idleSeconds(stranger)).isEqualTo(Duration.ofHours(8).toSeconds());
        final ApiClient member = new ApiClient(this.port);
        assertThat(member.signIn(username, ApiClient.PASSWORD).status()).isEqualTo(202);
        assertThat(member.post("/api/v1/session/passkey/options", null).status()).isEqualTo(200);
        assertThat(this.idleSeconds(member)).as("a waiting sign-in's session keeps its lifetime")
                .isEqualTo(Duration.ofHours(8).toSeconds());
    }

    @Test
    @DisplayName("passkey sign-ins started from one address are rated, and the rate lets it start again later")
    void startsAreRated() {
        final ApiClient stranger = new ApiClient(this.port);
        for (int index = 0; index < SignIn.PASSKEY_STARTS.perAddress(); index++) {
            assertThat(stranger.post("/api/v1/session/passkey/options", null).status()).isEqualTo(200);
        }
        final Answer refused = stranger.post("/api/v1/session/passkey/options", null);
        assertThat(refused.status()).as(refused.body()).isEqualTo(429);
        this.clock.advance(SignIn.PASSKEY_STARTS.addressRefill());
        assertThat(stranger.post("/api/v1/session/passkey/options", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("with a passkey the password asks for it as the second step, and only the account's own one counts")
    void secondStep() {
        final String username = TestAccounts.member(this.accounts);
        final SoftwareAuthenticator own = new SoftwareAuthenticator(ApiClient.origin(this.port));
        this.add(new ApiClient(this.port).signIn(username), own, "Key");
        final String otherName = TestAccounts.member(this.accounts);
        final SoftwareAuthenticator other = new SoftwareAuthenticator(ApiClient.origin(this.port));
        this.add(new ApiClient(this.port).signIn(otherName), other, "Other");

        final ApiClient browser = new ApiClient(this.port);
        final Answer step = browser.signIn(username, ApiClient.PASSWORD);
        assertThat(step.status()).isEqualTo(202);
        assertThat(texts(step.tree().get("methods"))).containsExactly("passkey");

        final JsonNode wrongOptions = browser.post("/api/v1/session/passkey/options", null).tree();
        assertThat(wrongOptions.get("allowCredentials").get(0).get("id").stringValue()).isEqualTo(own.id());
        assertThat(browser.post("/api/v1/session/passkey", other.get(wrongOptions)).status()).isEqualTo(401);
        assertThat(browser.get("/api/v1/session").status()).as("still waiting").isEqualTo(202);
        final JsonNode options = browser.post("/api/v1/session/passkey/options", null).tree();
        final Answer done = browser.post("/api/v1/session/passkey", own.get(options));
        assertThat(done.status()).as(done.body()).isEqualTo(200);
        assertThat(browser.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(username);
    }

    @Test
    @DisplayName("removing a passkey needs a recent proof, which a passkey gives")
    void confirmsWithAPasskey() {
        final String username = TestAccounts.member(this.accounts);
        final ApiClient owner = new ApiClient(this.port).signIn(username);
        final SoftwareAuthenticator key = new SoftwareAuthenticator(ApiClient.origin(this.port));
        this.add(owner, key, "Key");

        this.clock.advance(Duration.ofMinutes(16));
        assertThat(owner.delete("/api/v1/account/second-factors/passkeys/" + key.id()).problem())
                .isEqualTo("confirmation-required");
        final JsonNode options = owner.post("/api/v1/session/confirmation/passkey/options", null).tree();
        assertThat(owner.post("/api/v1/session/confirmation/passkey", key.get(options)).status()).isEqualTo(200);
        assertThat(owner.delete("/api/v1/account/second-factors/passkeys/" + key.id()).status()).isEqualTo(204);
        assertThat(owner.get("/api/v1/account/second-factors").tree().get("passkeys")).isEmpty();
    }

    @Test
    @DisplayName("a passkey made for another origin is refused, and nothing is stored")
    void refusesAnotherOrigin() {
        final ApiClient owner = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        final SoftwareAuthenticator phishing = new SoftwareAuthenticator("http://proposals.example.net");
        final JsonNode options = owner.post("/api/v1/account/second-factors/passkeys/options", null).tree();
        final Answer refused = owner.post("/api/v1/account/second-factors/passkeys", Map.of("label", "Fake",
                "credential", phishing.create(options)));
        assertThat(refused.status()).isEqualTo(422);
        assertThat(owner.get("/api/v1/account/second-factors").tree().get("passkeys")).isEmpty();
    }

    /**
     * Adds a passkey on the account page.
     *
     * @param browser       a browser signed in as the account
     * @param authenticator the authenticator that makes it
     * @param label         the passkey's name
     * @return the stored passkey
     */
    @NotNull
    private JsonNode add(@NotNull final ApiClient browser,
                         @NotNull final SoftwareAuthenticator authenticator,
                         @NotNull final String label) {
        final JsonNode options = browser.post("/api/v1/account/second-factors/passkeys/options", null).tree();
        final Answer added = browser.post("/api/v1/account/second-factors/passkeys", Map.of("label", label,
                "credential", authenticator.create(options)));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added.tree();
    }

    /**
     * Returns how long the browser's session lives without a request, from its row.
     *
     * @param browser the browser
     * @return the seconds
     */
    private long idleSeconds(@NotNull final ApiClient browser) {
        final String cookie = Objects.requireNonNull(browser.cookie("SESSION"), "session cookie");
        final String id = new String(Base64.getDecoder().decode(cookie), StandardCharsets.UTF_8);
        return this.jdbc.sql("SELECT max_inactive_interval FROM spring_session WHERE session_id = ?").param(id)
                .query(Long.class).single();
    }

    /**
     * Returns the texts of a JSON array.
     *
     * @param array the array
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode array) {
        final List<String> texts = new ArrayList<>();
        array.values().forEach(value -> texts.add(value.stringValue()));
        return texts;
    }
}
