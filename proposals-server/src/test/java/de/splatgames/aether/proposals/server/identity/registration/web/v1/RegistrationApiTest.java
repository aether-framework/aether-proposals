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

package de.splatgames.aether.proposals.server.identity.registration.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRules;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.NewAccount;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.identity.registration.LinkTokens;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
import de.splatgames.aether.proposals.server.identity.registration.Registrations;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Checks self-registration with e-mail confirmation: the modes, single-use and expiring links, replaced
 * registrations, addresses that have an account, taken usernames, concurrent registrations and a mailer that fails.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class RegistrationApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private SignInThrottle throttle;

    @Autowired
    private RecordingConfirmationMailer mailer;

    @Autowired
    private JdbcClient jdbc;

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
    @DisplayName("while registration is closed or by invitation, a registration is refused and nothing is stored")
    void closed() {
        for (final RegistrationMode mode : List.of(RegistrationMode.CLOSED, RegistrationMode.INVITATION)) {
            this.mode(mode);
            final String name = TestAccounts.freshName();

            final Answer refused = this.register(new ApiClient(this.port), name, name + "@example.org");

            assertThat(refused.status()).isEqualTo(403);
            assertThat(refused.problem()).isEqualTo("registration-closed");
            assertThat(this.mailer.to(name + "@example.org")).isEmpty();
            assertThat(this.registrations(name + "@example.org")).isZero();
        }
        final Answer status = new ApiClient(this.port).get("/api/v1/registration");
        assertThat(status.tree().get("mode").stringValue()).isEqualTo("INVITATION");
        assertThat(status.tree().get("mailAvailable").booleanValue()).isTrue();
    }

    @Test
    @DisplayName("without mail an administrator cannot open registration to anyone, and nothing of that change is "
            + "stored; an open mode stored before stays when other settings are saved")
    void openNeedsMail() {
        final ApiClient administrator = ApiClient.administrator(this.port);
        final String name = administrator.get("/api/v1/instance-settings").tree().get("name").asString("");
        try {
            this.mailer.available(false);
            final Answer refused = administrator.patch("/api/v1/instance-settings", Map.of("name", "Changed too",
                    "registrationMode", "OPEN"));
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.problem()).isEqualTo("mail-unavailable");
            final JsonNode after = administrator.get("/api/v1/instance-settings").tree();
            assertThat(after.get("registrationMode").stringValue()).isEqualTo("CLOSED");
            assertThat(after.get("name").asString("")).isEqualTo(name);
            assertThat(after.get("mailAvailable").booleanValue()).isFalse();
            this.mode(RegistrationMode.INVITATION);

            this.mailer.available(true);
            this.mode(RegistrationMode.OPEN);
            this.mailer.available(false);
            final Answer kept = administrator.patch("/api/v1/instance-settings", Map.of("registrationMode", "OPEN",
                    "name", name));
            assertThat(kept.status()).as(kept.body()).isEqualTo(200);
            assertThat(kept.tree().get("registrationMode").stringValue()).isEqualTo("OPEN");
        } finally {
            this.mailer.reset();
        }
    }

    @Test
    @DisplayName("the status tells anybody the rules a registration is checked against, the same the server enforces")
    void statusTellsTheRules() {
        final Answer status = new ApiClient(this.port).get("/api/v1/registration");

        assertThat(status.status()).isEqualTo(200);
        final JsonNode rules = status.tree().get("rules");
        assertThat(rules.get("usernameMinLength").intValue()).isEqualTo(AccountRules.MIN_USERNAME);
        assertThat(rules.get("usernameMaxLength").intValue()).isEqualTo(AccountRules.MAX_USERNAME);
        assertThat(rules.get("passwordMinLength").intValue()).isEqualTo(AccountRules.MIN_PASSWORD);
        assertThat(rules.get("passwordMaxLength").intValue()).isEqualTo(AccountRules.MAX_PASSWORD);
        final String shortest = "a".repeat(AccountRules.MIN_PASSWORD - 1);
        final String name = TestAccounts.freshName();
        this.mode(RegistrationMode.OPEN);
        final Answer refused = new ApiClient(this.port).post("/api/v1/registration",
                Map.of("email", name + "@example.org", "username", name, "password", shortest));
        assertThat(refused.status()).isEqualTo(422);
    }

    @Test
    @DisplayName("the account exists only after the link is opened, which signs the browser in; the link works once")
    void confirm() {
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final String email = name + "@example.org";

        assertThat(this.register(new ApiClient(this.port), name, email.toUpperCase(Locale.ROOT)).status())
                .isEqualTo(202);
        final ConfirmationMail mail = this.mailer.last(email).orElseThrow();
        assertThat(mail.kind()).isEqualTo(ConfirmationMail.Kind.CONFIRM_REGISTRATION);
        assertThat(mail.link().toString()).startsWith(ApiClient.origin(this.port) + Registrations.CONFIRM_PATH + "#");
        assertThat(this.accountsWith(email)).isZero();
        assertThat(new ApiClient(this.port).signIn(name, ApiClient.PASSWORD).status()).isEqualTo(401);

        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        final Answer confirmed = browser.post("/api/v1/registration/confirmation", Map.of("token",
                this.mailer.token(email), "password", ApiClient.PASSWORD));
        assertThat(confirmed.status()).as(confirmed.body()).isEqualTo(201);
        assertThat(confirmed.tree().get("email").stringValue()).isEqualTo(email);
        assertThat(browser.get("/api/v1/account").tree().get("username").stringValue()).isEqualTo(name);

        final Answer again = new ApiClient(this.port).post("/api/v1/registration/confirmation", Map.of("token",
                this.mailer.token(email), "password", ApiClient.PASSWORD));
        assertThat(again.status()).isEqualTo(410);
        assertThat(again.problem()).isEqualTo("link-used");
        assertThat(this.accountsWith(email)).isEqualTo(1);
        assertThat(new ApiClient(this.port).signIn(name, ApiClient.PASSWORD).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a link expires after a day and then creates nothing")
    void expires() {
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final String email = name + "@example.org";
        assertThat(this.register(new ApiClient(this.port), name, email).status()).isEqualTo(202);

        this.clock.advance(Registrations.LIFETIME.plus(Duration.ofMinutes(1)));
        final Answer late = this.confirm(this.mailer.token(email), null);

        assertThat(late.status()).isEqualTo(410);
        assertThat(late.problem()).isEqualTo("link-expired");
        assertThat(this.accountsWith(email)).isZero();
    }

    @Test
    @DisplayName("a newer registration for the address replaces the older one, whose link stops working")
    void newerReplacesOlder() {
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final String email = name + "@example.org";
        assertThat(this.register(new ApiClient(this.port), name, email).status()).isEqualTo(202);
        final String older = this.mailer.token(email);
        assertThat(this.register(new ApiClient(this.port), name + "x", email).status()).isEqualTo(202);
        final String newer = this.mailer.token(email);

        final Answer old = this.confirm(older, null);
        assertThat(old.status()).isEqualTo(404);
        assertThat(old.problem()).isEqualTo("link-unknown");

        final Answer confirmed = this.confirm(newer, null);
        assertThat(confirmed.status()).isEqualTo(201);
        assertThat(confirmed.tree().get("username").stringValue()).isEqualTo(name + "x");
        assertThat(this.registrations(email)).isZero();
    }

    @Test
    @DisplayName("an address with an account gets the same answer, a mail saying so instead of a link, and no row")
    void existingAddress() {
        this.mode(RegistrationMode.OPEN);
        final String member = TestAccounts.member(this.accounts);
        final String email = member + "@example.org";

        final Answer answer = this.register(new ApiClient(this.port), TestAccounts.freshName(), email);

        assertThat(answer.status()).isEqualTo(202);
        final ConfirmationMail mail = this.mailer.last(email).orElseThrow();
        assertThat(mail.kind()).isEqualTo(ConfirmationMail.Kind.ACCOUNT_EXISTS);
        assertThat(mail.link().getFragment()).isNull();
        assertThat(this.registrations(email)).isZero();
        assertThat(this.accountsWith(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("an existing address and an unknown one get the same answer for a taken username")
    void takenUsernameDoesNotTellTheAddress() {
        this.mode(RegistrationMode.OPEN);
        final String member = TestAccounts.member(this.accounts);
        final String taken = TestAccounts.member(this.accounts);

        final Answer existing = this.register(new ApiClient(this.port), taken, member + "@example.org");
        final Answer unknown = this.register(new ApiClient(this.port), taken, TestAccounts.freshName()
                + "@example.org");

        assertThat(existing.status()).isEqualTo(unknown.status()).isEqualTo(409);
        assertThat(existing.body()).isEqualTo(unknown.body());
        assertThat(this.mailer.to(member + "@example.org")).isEmpty();
    }

    @Test
    @DisplayName("a confirmation link alone signs nobody in: another browser without the password gets nothing")
    void linkAloneIsNoSignIn() {
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final String email = name + "@example.org";
        assertThat(this.register(new ApiClient(this.port), name, email).status()).isEqualTo(202);
        final String token = this.mailer.token(email);

        final ApiClient other = new ApiClient(this.port);
        other.get("/api/v1/registration");
        final Answer withoutPassword = other.post("/api/v1/registration/confirmation", Map.of("token", token));
        final Answer wrongPassword = other.post("/api/v1/registration/confirmation", Map.of("token", token,
                "password", "not the chosen password"));

        assertThat(withoutPassword.status()).isEqualTo(403);
        assertThat(withoutPassword.problem()).isEqualTo("wrong-password");
        assertThat(wrongPassword.problem()).isEqualTo("wrong-password");
        assertThat(other.get("/api/v1/account").status()).isEqualTo(401);
        assertThat(this.accountsWith(email)).isZero();
        assertThat(this.confirm(token, null).status()).as("the link still works with the password").isEqualTo(201);
    }

    @Test
    @DisplayName("a username taken before the confirmation is refused, and the link then works with another one")
    void usernameTakenMeanwhile() {
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final String email = name + "@example.org";
        assertThat(this.register(new ApiClient(this.port), name, email).status()).isEqualTo(202);
        this.accounts.create(new NewAccount(name, name, null, ApiClient.PASSWORD, null, InstanceRole.MEMBER, "test"));

        final Answer taken = this.confirm(this.mailer.token(email), null);
        assertThat(taken.status()).isEqualTo(409);
        assertThat(taken.problem()).isEqualTo("username-taken");
        assertThat(this.accountsWith(email)).isZero();

        final Answer other = this.confirm(this.mailer.token(email), name + "-2");
        assertThat(other.status()).as(other.body()).isEqualTo(201);
        assertThat(other.tree().get("username").stringValue()).isEqualTo(name + "-2");
    }

    @Test
    @DisplayName("concurrent registrations for one address leave one link, and its concurrent use makes one account")
    void concurrentRegistrations() throws Exception {
        this.mode(RegistrationMode.OPEN);
        final String email = TestAccounts.freshName() + "@example.org";
        final List<Callable<Integer>> registrations = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            final String name = TestAccounts.freshName();
            registrations.add(() -> this.register(new ApiClient(this.port), name, email).status());
        }
        assertThat(this.all(registrations)).containsOnly(202);
        assertThat(this.registrations(email)).isEqualTo(1);
        assertThat(this.mailer.to(email)).hasSize(6);

        final String stored = this.jdbc.sql("SELECT token_hash FROM registration WHERE email = ? AND used_at IS NULL")
                .param(email).query(String.class).single();
        final List<String> held = this.mailer.tokens(email).stream()
                .filter(sent -> LinkTokens.hash(sent).equals(stored)).distinct().toList();
        assertThat(held).as("exactly one of the mailed links is the one the server holds").hasSize(1);
        final String token = held.getFirst();
        final List<Callable<Integer>> confirmations = List.of(() -> this.confirm(token, null).status(),
                () -> this.confirm(token, null).status(), () -> this.confirm(token, null).status());
        final List<Integer> statuses = this.all(confirmations);

        assertThat(statuses).containsOnlyOnce(201);
        assertThat(statuses).filteredOn(status -> status != 201).containsOnly(410);
        assertThat(this.accountsWith(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("a mail that cannot be stored rolls the registration back, so a second try works")
    void failingMailer() {
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final String email = name + "@example.org";

        this.mailer.failNext();
        assertThat(this.register(new ApiClient(this.port), name, email).status()).isEqualTo(500);
        assertThat(this.registrations(email)).isZero();
        assertThat(this.mailer.to(email)).isEmpty();

        assertThat(this.register(new ApiClient(this.port), name, email).status()).isEqualTo(202);
        assertThat(this.confirm(this.mailer.token(email), null).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("a registration closed after the mail is refused at the confirmation and creates nothing")
    void closedMeanwhile() {
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final String email = name + "@example.org";
        assertThat(this.register(new ApiClient(this.port), name, email).status()).isEqualTo(202);
        this.mode(RegistrationMode.CLOSED);

        final Answer refused = this.confirm(this.mailer.token(email), null);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(this.accountsWith(email)).isZero();
        assertThat(this.registrations(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("a password that breaks the rules is refused with its field and rule before anything is stored or "
            + "mailed")
    void rules() {
        this.mode(RegistrationMode.OPEN);
        final String name = TestAccounts.freshName();
        final String email = name + "@example.org";

        final Answer weak = new ApiClient(this.port).post("/api/v1/registration", Map.of("email", email,
                "username", name, "password", "short"));
        assertThat(weak.status()).isEqualTo(422);
        assertThat(weak.tree().path("field").asString()).as(weak.body()).isEqualTo("password");
        assertThat(weak.tree().path("rule").asString()).isEqualTo("password-too-short");
        assertThat(weak.tree().path("min").asInt()).isEqualTo(AccountRules.MIN_PASSWORD);
        assertThat(this.mailer.to(email)).isEmpty();
        assertThat(this.registrations(email)).isZero();
    }

    /**
     * Sets the registration mode as an administrator.
     *
     * @param mode the mode
     */
    private void mode(@NotNull final RegistrationMode mode) {
        final Answer changed = ApiClient.administrator(this.port).patch("/api/v1/instance-settings",
                Map.of("registrationMode", mode.name()));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
    }

    /**
     * Sends a registration.
     *
     * @param browser  the browser
     * @param username the username
     * @param email    the address
     * @return the answer
     */
    @NotNull
    private Answer register(@NotNull final ApiClient browser, @NotNull final String username,
                            @NotNull final String email) {
        browser.get("/api/v1/registration");
        return browser.post("/api/v1/registration", Map.of("email", email, "username", username, "password",
                ApiClient.PASSWORD));
    }

    /**
     * Opens a confirmation link in a new browser.
     *
     * @param token    the token
     * @param username another username, or {@code null}
     * @return the answer
     */
    @NotNull
    private Answer confirm(@NotNull final String token, @Nullable final String username) {
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        return browser.post("/api/v1/registration/confirmation", ApiClient.body("token", token, "username",
                username, "password", ApiClient.PASSWORD));
    }

    /**
     * Runs calls at the same time and returns their results.
     *
     * @param calls the calls
     * @return the results, in the order of the calls
     * @throws Exception if a call failed
     */
    @NotNull
    private List<Integer> all(@NotNull final List<Callable<Integer>> calls) throws Exception {
        final List<Integer> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(calls.size())) {
            for (final Future<Integer> result : pool.invokeAll(calls)) {
                results.add(result.get());
            }
        }
        return results;
    }

    /**
     * Counts the unused registrations of an address.
     *
     * @param email the address
     * @return the number
     */
    private int registrations(@NotNull final String email) {
        return this.jdbc.sql("SELECT count(*) FROM registration WHERE email = ? AND used_at IS NULL").param(email)
                .query(Integer.class).single();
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
}
