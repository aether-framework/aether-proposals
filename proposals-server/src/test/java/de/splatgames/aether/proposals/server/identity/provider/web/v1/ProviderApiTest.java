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

package de.splatgames.aether.proposals.server.identity.provider.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.provider.FakeProvider;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
import de.splatgames.aether.proposals.server.identity.secondfactor.Totp;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks signing in and connecting accounts through sign-in providers, against a provider on this machine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProviderApiTest {

    /**
     * The browser's side of the provider: follows nothing, keeps no cookies.
     */
    private static final HttpClient BROWSER = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10)).build();

    /**
     * The provider.
     */
    private static FakeProvider provider;

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private MutableClock clock;

    @Autowired
    private SignInThrottle throttle;

    @Autowired
    private RecordingConfirmationMailer mailer;

    @BeforeAll
    static void startProvider() throws IOException {
        provider = new FakeProvider();
    }

    @AfterAll
    static void stopProvider() {
        provider.close();
    }

    @BeforeEach
    void setUp() {
        this.throttle.clear();
    }

    @AfterEach
    void tearDown() {
        this.clock.reset();
        this.mode(RegistrationMode.CLOSED);
    }

    @Test
    @DisplayName("an administrator sets up providers from presets; the secret is sealed and never answered")
    void setsUp() {
        final ApiClient admin = ApiClient.administrator(this.port);
        final Answer presets = admin.get("/api/v1/providers/presets");
        assertThat(presets.status()).isEqualTo(200);
        assertThat(presets.body()).contains("GITLAB", "https://gitlab.com", "GITEA", "FORGEJO", "CODEBERG",
                "https://codeberg.org", "GITHUB", "GENERIC_OIDC");

        final String key = "p-" + TestAccounts.freshName();
        final Answer created = admin.post("/api/v1/providers", Map.of("key", key, "preset", "GENERIC_OIDC",
                "label", "Studio Keycloak", "issuer", provider.issuer(), "clientId", FakeProvider.CLIENT_ID,
                "clientSecret", FakeProvider.CLIENT_SECRET));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.tree().get("redirectUri").stringValue())
                .isEqualTo(ApiClient.origin(this.port) + "/api/v1/sign-in/providers/" + key + "/callback");
        assertThat(created.tree().get("hasClientSecret").booleanValue()).isTrue();
        assertThat(created.body()).doesNotContain(FakeProvider.CLIENT_SECRET);
        assertThat(admin.get("/api/v1/providers").body()).doesNotContain(FakeProvider.CLIENT_SECRET);
        assertThat(this.jdbc.sql("SELECT client_secret FROM sign_in_provider WHERE provider_key = ?").param(key)
                .query(String.class).single()).isNotBlank().doesNotContain(FakeProvider.CLIENT_SECRET);

        assertThat(admin.post("/api/v1/providers", Map.of("key", key, "issuer", provider.issuer(), "clientId",
                "x")).status()).as("the key is taken").isEqualTo(409);
        final Answer wrongIssuer = admin.post("/api/v1/providers", Map.of("key", key + "-2", "issuer",
                provider.issuer() + "/", "clientId", "x"));
        assertThat(wrongIssuer.status()).as("the issuer must be exactly the one the provider names").isEqualTo(422);
        assertThat(admin.post("/api/v1/providers", Map.of("key", key + "-3", "issuer", provider.base()
                + "/nothing", "clientId", "x")).status()).as("no discovery document").isEqualTo(422);
        assertThat(admin.post("/api/v1/providers", Map.of("key", key + "-4", "issuer", "http://example.org",
                "clientId", "x")).status()).as("http only to this machine").isEqualTo(422);
        assertThat(admin.post("/api/v1/providers", Map.of("key", key + "-5", "preset", "GITHUB", "clientId",
                "x")).status()).as("GitHub needs its secret").isEqualTo(422);
        assertThat(admin.post("/api/v1/providers", Map.of("key", "Not A Key", "issuer", provider.issuer(),
                "clientId", "x")).status()).isEqualTo(422);

        final ApiClient member = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        assertThat(member.get("/api/v1/providers").status()).isEqualTo(403);
        assertThat(member.post("/api/v1/providers", Map.of("key", key + "-6")).status()).isEqualTo(403);
        assertThat(new ApiClient(this.port).get("/api/v1/sign-in/providers").body()).contains(key)
                .doesNotContain(FakeProvider.CLIENT_ID);
    }

    @Test
    @DisplayName("an account connects a provider while signed in and then signs in with it")
    void connectsAndSignsIn() {
        final String key = this.oidc(Map.of());
        final String username = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port).signIn(username);
        provider.next(person("sub-" + username, null, false));
        assertThat(this.connect(browser, key)).isEqualTo(ApiClient.origin(this.port) + "/account?connected=" + key);
        final Answer identities = browser.get("/api/v1/account/identities");
        assertThat(identities.tree().get(0).get("provider").stringValue()).isEqualTo(key);

        final ApiClient other = new ApiClient(this.port);
        assertThat(this.signIn(other, key)).isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(other.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(username);
        assertThat(this.jdbc.sql("SELECT last_used_at IS NOT NULL FROM account_identity WHERE subject = ?")
                .param("sub-" + username).query(Boolean.class).single()).isTrue();
    }

    @Test
    @DisplayName("a provider account no account connected is refused while new accounts are not allowed")
    void unknownIsRefused() {
        final String key = this.oidc(Map.of());
        provider.next(person("stranger-" + TestAccounts.freshName(), null, false));
        final ApiClient browser = new ApiClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo(this.problem("/sign-in", key, "unknown"));
        assertThat(browser.get("/api/v1/session").status()).isEqualTo(401);
    }

    @Test
    @DisplayName("a verified address of an existing account never connects it, even where new accounts are allowed")
    void emailNeverLinks() {
        final String key = this.oidc(Map.of("allowNewAccounts", true));
        this.mode(RegistrationMode.OPEN);
        final String username = TestAccounts.member(this.accounts);
        final String email = username + "@example.org";
        final String subject = "same-address-" + username;
        provider.next(person(subject, email, true));
        final ApiClient browser = new ApiClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo(this.problem("/sign-in", key, "link-existing"));
        assertThat(browser.get("/api/v1/session").status()).isEqualTo(401);
        assertThat(this.identities(subject)).isZero();
        assertThat(this.jdbc.sql("SELECT count(*) FROM account WHERE email = ?").param(email).query(Integer.class)
                .single()).as("no second account with the address").isEqualTo(1);
    }

    @Test
    @DisplayName("a new account comes from a provider only if the provider allows it and registration is open")
    void newAccounts() {
        final String key = this.oidc(Map.of("allowNewAccounts", true));
        final String name = TestAccounts.freshName();
        final Map<String, Object> person = person("new-" + name, name + "@elsewhere.example", true);
        person.put("preferred_username", name);
        provider.next(person);
        assertThat(this.signIn(new ApiClient(this.port), key)).as("registration is closed")
                .isEqualTo(this.problem("/sign-in", key, "unknown"));
        this.mode(RegistrationMode.INVITATION);
        assertThat(this.signIn(new ApiClient(this.port), key)).as("by invitation only")
                .isEqualTo(this.problem("/sign-in", key, "unknown"));
        assertThat(this.jdbc.sql("SELECT count(*) FROM account WHERE username = ?").param(name).query(Integer.class)
                .single()).isZero();

        this.mode(RegistrationMode.OPEN);
        final ApiClient browser = new ApiClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(browser.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(name);
        assertThat(this.jdbc.sql("SELECT email FROM account WHERE username = ?").param(name).query(String.class)
                .single()).isEqualTo(name + "@elsewhere.example");
        assertThat(this.jdbc.sql("SELECT instance_role FROM account WHERE username = ?").param(name).query(String.class)
                .single()).isEqualTo("MEMBER");

        final String unverified = TestAccounts.freshName();
        final Map<String, Object> other = person("new-" + unverified, unverified + "@elsewhere.example", false);
        other.put("preferred_username", unverified);
        provider.next(other);
        assertThat(this.signIn(new ApiClient(this.port), key)).isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(this.jdbc.sql("SELECT email FROM account WHERE username = ?").param(unverified)
                .query(String.class).optional()).as("an unverified address is not taken").isEmpty();

        this.change(key, Map.of("allowNewAccounts", false));
        provider.next(person("new-again-" + TestAccounts.freshName(), null, false));
        assertThat(this.signIn(new ApiClient(this.port), key)).isEqualTo(this.problem("/sign-in", key, "unknown"));
    }

    @Test
    @DisplayName("concurrent first sign-ins of one provider account make exactly one account")
    void concurrentFirstSignIns() throws Exception {
        final String key = this.oidc(Map.of("allowNewAccounts", true));
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final Map<String, Object> person = person("race-" + name, name + "@elsewhere.example", true);
        person.put("preferred_username", name);
        provider.next(person);
        final int count = 5;
        final List<ApiClient> browsers = new ArrayList<>();
        final List<String> callbacks = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            final ApiClient browser = new ApiClient(this.port);
            browsers.add(browser);
            callbacks.add(this.atProvider(this.startSignIn(browser, key)));
        }
        final ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            final List<Future<String>> results = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                final int which = index;
                results.add(pool.submit(() -> this.back(browsers.get(which), callbacks.get(which))));
            }
            for (final Future<String> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS)).isEqualTo(ApiClient.origin(this.port) + "/");
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(this.identities("race-" + name)).isOne();
        assertThat(this.jdbc.sql("SELECT count(*) FROM account WHERE email = ?").param(name + "@elsewhere.example")
                .query(Integer.class).single()).isOne();
    }

    @Test
    @DisplayName("a connection cannot start or finish without the browser signed in as the account that started")
    void connectNeedsTheSignedInAccount() {
        final String key = this.oidc(Map.of());
        assertThat(new ApiClient(this.port).post("/api/v1/account/identities/" + key, null).status())
                .as("a browser that is not signed in cannot start").isEqualTo(401);

        final String username = TestAccounts.member(this.accounts);
        final String subject = "late-" + username;
        provider.next(person(subject, null, false));
        final ApiClient browser = new ApiClient(this.port).signIn(username);
        final String callback = this.atProvider(this.startConnect(browser, key));
        assertThat(browser.delete("/api/v1/session").status()).isEqualTo(204);
        assertThat(this.back(browser, callback)).as("signed out before the provider sent the browser back")
                .isEqualTo(this.problem("/sign-in", key, "expired"));
        assertThat(this.identities(subject)).isZero();

        final ApiClient again = new ApiClient(this.port).signIn(username);
        final String stolen = this.atProvider(this.startConnect(again, key));
        final ApiClient stranger = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));
        assertThat(this.back(stranger, stolen)).as("another browser with the callback address")
                .isEqualTo(this.problem("/sign-in", key, "expired"));
        assertThat(this.identities(subject)).isZero();
        assertThat(this.back(again, stolen)).isEqualTo(ApiClient.origin(this.port) + "/account?connected=" + key);
        assertThat(this.identities(subject)).isOne();
    }

    @Test
    @DisplayName("a provider account belongs to one account, and an account has one account per provider")
    void oneIdentityEach() {
        final String key = this.oidc(Map.of());
        final String first = TestAccounts.member(this.accounts);
        final String second = TestAccounts.member(this.accounts);
        provider.next(person("shared-" + first, null, false));
        final ApiClient firstBrowser = new ApiClient(this.port).signIn(first);
        assertThat(this.connect(firstBrowser, key)).endsWith("connected=" + key);
        assertThat(this.connect(new ApiClient(this.port).signIn(second), key))
                .isEqualTo(this.problem("/account", key, "taken"));
        assertThat(this.connect(firstBrowser, key)).as("connecting the same again changes nothing")
                .endsWith("connected=" + key);
        provider.next(person("another-" + first, null, false));
        assertThat(this.connect(firstBrowser, key)).isEqualTo(this.problem("/account", key, "already"));
    }

    @Test
    @DisplayName("a wrong state, nonce or issuer, a missing iss and a cancel are refused without signing in")
    void answersAreChecked() {
        final String key = this.oidc(Map.of());
        final String username = TestAccounts.member(this.accounts);
        provider.next(person("checked-" + username, null, false));
        assertThat(this.connect(new ApiClient(this.port).signIn(username), key)).endsWith("connected=" + key);

        final ApiClient browser = new ApiClient(this.port);
        final String callback = this.atProvider(this.startSignIn(browser, key));
        assertThat(this.back(browser, callback.replaceAll("state=[^&]*", "state=forged")))
                .isEqualTo(this.problem("/sign-in", key, "expired"));
        assertThat(this.back(browser, callback)).as("the kept request was used once")
                .isEqualTo(this.problem("/sign-in", key, "expired"));
        assertThat(browser.get("/api/v1/session").status()).isEqualTo(401);

        provider.wrongNonce();
        assertThat(this.signIn(new ApiClient(this.port), key)).isEqualTo(this.problem("/sign-in", key, "failed"));
        provider.wrongIssuer("https://elsewhere.example");
        assertThat(this.signIn(new ApiClient(this.port), key)).isEqualTo(this.problem("/sign-in", key, "failed"));
        provider.answerIssuer("https://elsewhere.example");
        assertThat(this.signIn(new ApiClient(this.port), key)).as("an answer naming another issuer (mix-up)")
                .isEqualTo(this.problem("/sign-in", key, "failed"));
        provider.sendIss(false);
        try {
            assertThat(this.signIn(new ApiClient(this.port), key)).as("a provider that always names itself")
                    .isEqualTo(this.problem("/sign-in", key, "failed"));
        } finally {
            provider.sendIss(true);
        }
        provider.error("access_denied");
        assertThat(this.signIn(new ApiClient(this.port), key)).isEqualTo(this.problem("/sign-in", key, "canceled"));
        assertThat(this.back(new ApiClient(this.port), ApiClient.origin(this.port) + "/api/v1/sign-in/providers/"
                + key + "/callback?code=x&state=y")).as("a browser that started nothing")
                .isEqualTo(this.problem("/sign-in", key, "expired"));

        final ApiClient fine = new ApiClient(this.port);
        assertThat(this.signIn(fine, key)).isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(fine.get("/api/v1/session").status()).isEqualTo(200);
    }

    @Test
    @DisplayName("GitHub signs in by its numeric id and gives the verified primary address to a new account")
    void github() {
        final ApiClient admin = ApiClient.administrator(this.port);
        final String key = "gh-" + TestAccounts.freshName();
        final Answer created = admin.post("/api/v1/providers", Map.of("key", key, "preset", "GITHUB", "issuer",
                provider.githubBase(), "clientId", FakeProvider.CLIENT_ID, "clientSecret",
                FakeProvider.CLIENT_SECRET, "allowNewAccounts", true));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.tree().get("type").stringValue()).isEqualTo("GITHUB");
        this.mode(RegistrationMode.OPEN);

        final String login = TestAccounts.freshName();
        final long id = System.nanoTime();
        provider.next(Map.of("id", id, "login", login, "name", "Octo " + login, FakeProvider.EMAILS, List.of(
                Map.of("email", login + "@other.example", "primary", false, "verified", true),
                Map.of("email", login + "@users.example", "primary", true, "verified", true))));
        final ApiClient browser = new ApiClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(browser.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(login);
        assertThat(this.jdbc.sql("SELECT email FROM account WHERE username = ?").param(login).query(String.class)
                .single()).isEqualTo(login + "@users.example");
        assertThat(this.identities(Long.toString(id))).isOne();

        final ApiClient again = new ApiClient(this.port);
        assertThat(this.signIn(again, key)).as("the same GitHub account signs in to the same account")
                .isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(again.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(login);

        final String unverified = TestAccounts.freshName();
        provider.next(Map.of("id", System.nanoTime(), "login", unverified, FakeProvider.EMAILS, List.of(
                Map.of("email", unverified + "@users.example", "primary", true, "verified", false))));
        assertThat(this.signIn(new ApiClient(this.port), key)).isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(this.jdbc.sql("SELECT email FROM account WHERE username = ?").param(unverified)
                .query(String.class).optional()).isEmpty();
    }

    @Test
    @DisplayName("an account with an authenticator app still gives its second step after a provider sign-in")
    void secondFactorAfterProvider() {
        final String key = this.oidc(Map.of());
        final String username = TestAccounts.member(this.accounts);
        final ApiClient owner = new ApiClient(this.port).signIn(username);
        final String secret = owner.post("/api/v1/account/second-factors/totp", null).tree().get("secret")
                .stringValue();
        assertThat(owner.put("/api/v1/account/second-factors/totp", Map.of("code", Totp.code(
                Totp.fromBase32(secret), Totp.step(this.clock.instant())))).status()).isEqualTo(200);
        provider.next(person("factor-" + username, null, false));
        assertThat(this.connect(owner, key)).endsWith("connected=" + key);

        final ApiClient browser = new ApiClient(this.port);
        assertThat(this.signIn(browser, key))
                .isEqualTo(ApiClient.origin(this.port) + "/sign-in?provider=" + key + "&step=second-factor");
        assertThat(browser.get("/api/v1/session").status()).as("the second step waits").isEqualTo(202);
        this.clock.advance(Duration.ofSeconds(Totp.STEP_SECONDS));
        assertThat(browser.post("/api/v1/session/totp", Map.of("code", Totp.code(Totp.fromBase32(secret),
                Totp.step(this.clock.instant())))).status()).isEqualTo(200);
        assertThat(browser.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(username);
    }

    @Test
    @DisplayName("the last way to sign in is never disconnected, and a provider is not deleted under it")
    void lastWayStays() {
        final String key = this.oidc(Map.of("allowNewAccounts", true));
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final Map<String, Object> person = person("only-" + name, null, false);
        person.put("preferred_username", name);
        provider.next(person);
        final ApiClient browser = new ApiClient(this.port);
        assertThat(this.signIn(browser, key)).isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(browser.delete("/api/v1/account/identities/" + key).problem())
                .isEqualTo("last-sign-in-method");
        final ApiClient admin = ApiClient.administrator(this.port);
        assertThat(admin.delete("/api/v1/providers/" + key).problem()).isEqualTo("last-sign-in-method");
        assertThat(this.identities("only-" + name)).isOne();

        final String withPassword = TestAccounts.member(this.accounts);
        final ApiClient owner = new ApiClient(this.port).signIn(withPassword);
        provider.next(person("second-" + withPassword, null, false));
        assertThat(this.connect(owner, key)).endsWith("connected=" + key);
        assertThat(owner.delete("/api/v1/account/identities/" + key).status()).isEqualTo(204);
        assertThat(this.identities("second-" + withPassword)).isZero();
        assertThat(owner.delete("/api/v1/account/identities/" + key).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("a turned-off provider is not offered, does not start and does not finish")
    void turnedOff() {
        final String key = this.oidc(Map.of());
        final String username = TestAccounts.member(this.accounts);
        provider.next(person("off-" + username, null, false));
        assertThat(this.connect(new ApiClient(this.port).signIn(username), key)).endsWith("connected=" + key);
        final ApiClient browser = new ApiClient(this.port);
        final String callback = this.atProvider(this.startSignIn(browser, key));
        this.change(key, Map.of("enabled", false));
        assertThat(this.back(browser, callback)).isEqualTo(this.problem("/sign-in", key, "provider-off"));
        assertThat(new ApiClient(this.port).get("/api/v1/sign-in/providers").body()).doesNotContain(key);
        assertThat(new ApiClient(this.port).post("/api/v1/sign-in/providers/" + key, null).status()).isEqualTo(409);
        assertThat(new ApiClient(this.port).post("/api/v1/sign-in/providers/nobody-" + key, null).status())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("a deleted provider takes its identities with it and leaves the accounts")
    void deletes() {
        final String key = this.oidc(Map.of());
        final String username = TestAccounts.member(this.accounts);
        provider.next(person("gone-" + username, null, false));
        assertThat(this.connect(new ApiClient(this.port).signIn(username), key)).endsWith("connected=" + key);
        assertThat(ApiClient.administrator(this.port).delete("/api/v1/providers/" + key).status()).isEqualTo(204);
        assertThat(this.identities("gone-" + username)).isZero();
        assertThat(new ApiClient(this.port).signIn(username, ApiClient.PASSWORD).status()).isEqualTo(200);
        assertThat(ApiClient.administrator(this.port).get("/api/v1/providers/" + key).status()).isEqualTo(404);
    }

    /**
     * Sets up an OpenID Connect provider at the fake provider.
     *
     * @param extra more values of the body
     * @return the provider's key
     */
    @NotNull
    private String oidc(@NotNull final Map<String, Object> extra) {
        final String key = "p-" + TestAccounts.freshName();
        final Map<String, Object> body = new HashMap<>(Map.of("key", key, "label", "Studio " + key, "issuer",
                provider.issuer(), "clientId", FakeProvider.CLIENT_ID, "clientSecret", FakeProvider.CLIENT_SECRET));
        body.putAll(extra);
        final Answer created = ApiClient.administrator(this.port).post("/api/v1/providers", body);
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return key;
    }

    /**
     * Changes a provider.
     *
     * @param key    the provider's key
     * @param change the values to change
     * @return the answer
     */
    @NotNull
    private Answer change(@NotNull final String key, @NotNull final Map<String, Object> change) {
        return ApiClient.administrator(this.port).patch("/api/v1/providers/" + key, change);
    }

    @Test
    @DisplayName("an invitation accepted through a provider makes the account with the invited address, once")
    void invitationThroughProvider() {
        final String key = this.oidc(Map.of());
        this.mode(RegistrationMode.INVITATION);
        final String email = TestAccounts.freshName() + "@example.org";
        final String token = this.invite(email);
        final String name = TestAccounts.freshName();
        final Map<String, Object> person = person("invited-" + name, name + "@elsewhere.example", true);
        person.put("preferred_username", name);
        provider.next(person);

        final ApiClient browser = new ApiClient(this.port);
        assertThat(this.back(browser, this.atProvider(this.startInvitation(browser, key, token))))
                .as("the provider's own setting for new accounts is off; the invitation stands for it")
                .isEqualTo(ApiClient.origin(this.port) + "/");

        assertThat(browser.get("/api/v1/session").tree().get("username").stringValue()).isEqualTo(name);
        assertThat(this.jdbc.sql("SELECT email FROM account WHERE username = ?").param(name).query(String.class)
                .single()).isEqualTo(email);
        assertThat(this.identities("invited-" + name)).isEqualTo(1);
        final ApiClient again = new ApiClient(this.port);
        again.get("/api/v1/registration");
        final Answer second = again.post("/api/v1/sign-in/providers/" + key + "/invitation", Map.of("token", token));
        assertThat(second.status()).isEqualTo(410);
        assertThat(second.problem()).isEqualTo("link-used");
        final Answer byPassword = again.post("/api/v1/registration/invitation/acceptance", Map.of("token", token,
                "username", TestAccounts.freshName(), "password", ApiClient.PASSWORD));
        assertThat(byPassword.status()).isEqualTo(410);
        assertThat(this.accountsWith(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("an invitation into a project accepted through a provider joins it and lands there")
    void projectInvitationThroughProvider() {
        final String key = this.oidc(Map.of());
        final ApiClient admin = ApiClient.administrator(this.port);
        final String project = ProposalRig.uniqueKey("pv");
        assertThat(admin.post("/api/v1/projects", Map.of("key", project, "name", "Provider " + project, "visibility",
                "private", "numberPrefix", "P", "numberWidth", 2, "preset", "simple")).status()).isEqualTo(201);
        final String email = TestAccounts.freshName() + "@example.org";
        final Answer sent = admin.post("/api/v1/projects/" + project + "/invitations", Map.of("email", email, "role",
                "reader"));
        assertThat(sent.status()).as(sent.body()).isEqualTo(201);
        final String token = this.mailer.token(email);
        final String name = TestAccounts.freshName();
        final Map<String, Object> person = person("invited-" + name, name + "@elsewhere.example", true);
        person.put("preferred_username", name);
        provider.next(person);

        final ApiClient browser = new ApiClient(this.port);
        assertThat(this.back(browser, this.atProvider(this.startInvitation(browser, key, token))))
                .as("the new account lands in the project it was invited into")
                .isEqualTo(ApiClient.origin(this.port) + "/p/" + project);
        assertThat(browser.get("/api/v1/projects/" + project).status()).as("the private project opens").isEqualTo(200);
        assertThat(this.jdbc.sql("SELECT m.role FROM project_member m JOIN account a ON a.id = m.person_id "
                + "JOIN project p ON p.id = m.project_id WHERE a.username = ? AND p.key = ?").params(name, project)
                .query(String.class).single()).isEqualTo("reader");
    }

    @Test
    @DisplayName("an invitation used by a password while the provider flow runs makes no second account")
    void invitationUsedMeanwhile() {
        final String key = this.oidc(Map.of());
        this.mode(RegistrationMode.INVITATION);
        final String email = TestAccounts.freshName() + "@example.org";
        final String token = this.invite(email);
        final String subject = "late-" + TestAccounts.freshName();
        provider.next(person(subject, null, false));
        final ApiClient browser = new ApiClient(this.port);
        final String callback = this.atProvider(this.startInvitation(browser, key, token));

        final ApiClient other = new ApiClient(this.port);
        other.get("/api/v1/registration");
        assertThat(other.post("/api/v1/registration/invitation/acceptance", Map.of("token", token, "username",
                TestAccounts.freshName(), "password", ApiClient.PASSWORD)).status()).isEqualTo(201);

        assertThat(this.back(browser, callback)).isEqualTo(this.problem("/sign-in", key, "invitation"));
        assertThat(browser.get("/api/v1/account").status()).isEqualTo(401);
        assertThat(this.accountsWith(email)).isEqualTo(1);
        assertThat(this.identities(subject)).isZero();
    }

    @Test
    @DisplayName("of two provider flows started with one invitation, only the first to come back makes an account")
    void invitationThroughProviderTwice() {
        final String key = this.oidc(Map.of());
        this.mode(RegistrationMode.INVITATION);
        final String email = TestAccounts.freshName() + "@example.org";
        final String token = this.invite(email);
        final String first = "twice-a-" + TestAccounts.freshName();
        final String second = "twice-b-" + TestAccounts.freshName();
        final ApiClient one = new ApiClient(this.port);
        final ApiClient two = new ApiClient(this.port);
        final String startOne = this.startInvitation(one, key, token);
        final String startTwo = this.startInvitation(two, key, token);
        provider.next(person(first, null, false));
        final String callbackOne = this.atProvider(startOne);
        provider.next(person(second, null, false));
        final String callbackTwo = this.atProvider(startTwo);

        assertThat(this.back(one, callbackOne)).isEqualTo(ApiClient.origin(this.port) + "/");
        assertThat(this.back(two, callbackTwo)).isEqualTo(this.problem("/sign-in", key, "invitation"));

        assertThat(this.accountsWith(email)).isEqualTo(1);
        assertThat(this.identities(first)).isEqualTo(1);
        assertThat(this.identities(second)).isZero();
    }

    @Test
    @DisplayName("a provider account connected already cannot accept an invitation, which stays open")
    void invitationWithConnectedProviderAccount() {
        final String key = this.oidc(Map.of());
        final String username = TestAccounts.member(this.accounts);
        final String subject = "known-" + username;
        provider.next(person(subject, null, false));
        assertThat(this.connect(new ApiClient(this.port).signIn(username), key)).endsWith("connected=" + key);
        this.mode(RegistrationMode.INVITATION);
        final String email = TestAccounts.freshName() + "@example.org";
        final String token = this.invite(email);

        final ApiClient browser = new ApiClient(this.port);
        provider.next(person(subject, null, false));
        assertThat(this.back(browser, this.atProvider(this.startInvitation(browser, key, token))))
                .isEqualTo(this.problem("/sign-in", key, "taken"));

        assertThat(this.accountsWith(email)).isZero();
        final ApiClient later = new ApiClient(this.port);
        later.get("/api/v1/registration");
        assertThat(later.post("/api/v1/registration/invitation/acceptance", Map.of("token", token, "username",
                TestAccounts.freshName(), "password", ApiClient.PASSWORD)).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("an invitation still starts a provider flow while registration is closed")
    void invitationThroughProviderClosed() {
        final String key = this.oidc(Map.of());
        this.mode(RegistrationMode.INVITATION);
        final String token = this.invite(TestAccounts.freshName() + "@example.org");
        this.mode(RegistrationMode.CLOSED);

        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        final Answer started = browser.post("/api/v1/sign-in/providers/" + key + "/invitation", Map.of("token",
                token));

        assertThat(started.status()).as(started.body()).isEqualTo(200);
        assertThat(started.tree().get("location").stringValue()).isNotBlank();
    }

    /**
     * Invites an address.
     *
     * @param email the address
     * @return the token of the invitation link
     */
    @NotNull
    private String invite(@NotNull final String email) {
        final Answer sent = ApiClient.administrator(this.port).post("/api/v1/invitations", Map.of("email", email));
        assertThat(sent.status()).as(sent.body()).isEqualTo(201);
        return this.mailer.token(email);
    }

    /**
     * Starts accepting an invitation through a provider.
     *
     * @param browser the browser
     * @param key     the provider's key
     * @param token   the invitation's token
     * @return the provider's address
     */
    @NotNull
    private String startInvitation(@NotNull final ApiClient browser,
                                   @NotNull final String key,
                                   @NotNull final String token) {
        browser.get("/api/v1/registration");
        final Answer start = browser.post("/api/v1/sign-in/providers/" + key + "/invitation", Map.of("token", token));
        assertThat(start.status()).as(start.body()).isEqualTo(200);
        return start.tree().get("location").stringValue();
    }

    /**
     * Counts the accounts with an address.
     *
     * @param email the address
     * @return the number
     */
    private int accountsWith(@NotNull final String email) {
        return this.jdbc.sql("SELECT count(*) FROM account WHERE email = ?").param(email).query(Integer.class)
                .single();
    }

    /**
     * Sets the registration mode.
     *
     * @param mode the mode
     */
    private void mode(@NotNull final RegistrationMode mode) {
        final Answer changed = ApiClient.administrator(this.port).patch("/api/v1/instance-settings",
                Map.of("registrationMode", mode.name()));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
    }

    /**
     * Counts the identities with a subject.
     *
     * @param subject the subject
     * @return the number
     */
    private int identities(@NotNull final String subject) {
        return this.jdbc.sql("SELECT count(*) FROM account_identity WHERE subject = ?").param(subject)
                .query(Integer.class).single();
    }

    /**
     * Runs a whole sign-in.
     *
     * @param browser the browser
     * @param key     the provider's key
     * @return where the server sent the browser at the end
     */
    @NotNull
    private String signIn(@NotNull final ApiClient browser, @NotNull final String key) {
        return this.back(browser, this.atProvider(this.startSignIn(browser, key)));
    }

    /**
     * Runs a whole connection.
     *
     * @param browser the signed-in browser
     * @param key     the provider's key
     * @return where the server sent the browser at the end
     */
    @NotNull
    private String connect(@NotNull final ApiClient browser, @NotNull final String key) {
        return this.back(browser, this.atProvider(this.startConnect(browser, key)));
    }

    /**
     * Starts a sign-in.
     *
     * @param browser the browser
     * @param key     the provider's key
     * @return the provider's address
     */
    @NotNull
    private String startSignIn(@NotNull final ApiClient browser, @NotNull final String key) {
        final Answer start = browser.post("/api/v1/sign-in/providers/" + key, null);
        assertThat(start.status()).as(start.body()).isEqualTo(200);
        return start.tree().get("location").stringValue();
    }

    /**
     * Starts a connection.
     *
     * @param browser the signed-in browser
     * @param key     the provider's key
     * @return the provider's address
     */
    @NotNull
    private String startConnect(@NotNull final ApiClient browser, @NotNull final String key) {
        final Answer start = browser.post("/api/v1/account/identities/" + key, null);
        assertThat(start.status()).as(start.body()).isEqualTo(200);
        return start.tree().get("location").stringValue();
    }

    /**
     * Visits the provider's address, as the browser does.
     *
     * @param toProvider the provider's address
     * @return the callback address the provider sends the browser to
     */
    @NotNull
    private String atProvider(@NotNull final String toProvider) {
        assertThat(toProvider).startsWith(provider.base());
        try {
            final HttpResponse<String> answer = BROWSER.send(HttpRequest.newBuilder(URI.create(toProvider))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(answer.statusCode()).as(answer.body()).isEqualTo(302);
            return answer.headers().firstValue("Location").orElseThrow();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Follows the provider's redirect back to the server.
     *
     * @param browser  the browser
     * @param callback the callback address
     * @return where the server sends the browser
     */
    @NotNull
    private String back(@NotNull final ApiClient browser, @NotNull final String callback) {
        assertThat(callback).startsWith(ApiClient.origin(this.port) + "/api/v1/sign-in/providers/");
        final Answer back = browser.get(FakeProvider.pathOf(callback));
        assertThat(back.status()).as(back.body()).isEqualTo(302);
        return back.location();
    }

    /**
     * Returns the address of a page with a refusal.
     *
     * @param page   the page
     * @param key    the provider's key
     * @param reason the reason's code
     * @return the address
     */
    @NotNull
    private String problem(@NotNull final String page, @NotNull final String key, @NotNull final String reason) {
        return ApiClient.origin(this.port) + page + "?provider=" + key + "&problem=" + reason;
    }

    /**
     * Makes the claims of a person.
     *
     * @param subject  the subject
     * @param email    the address, or {@code null}
     * @param verified whether the address is verified
     * @return the claims, changeable
     */
    @NotNull
    private static Map<String, Object> person(@NotNull final String subject,
                                              @Nullable final String email,
                                              final boolean verified) {
        final Map<String, Object> claims = new HashMap<>(Map.of("sub", subject, "name", "Person " + subject));
        if (email != null) {
            claims.put("email", email);
            claims.put("email_verified", verified);
        }
        return claims;
    }
}
