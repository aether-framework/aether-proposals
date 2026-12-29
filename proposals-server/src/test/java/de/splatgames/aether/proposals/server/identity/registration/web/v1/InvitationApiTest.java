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

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.identity.registration.Invitations;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks invitations: sending, looking at and accepting them, single use, withdrawal, replacement, expiry and the
 * registration modes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class InvitationApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private RecordingConfirmationMailer mailer;

    @Autowired
    private JdbcClient jdbc;

    @AfterEach
    void tearDown() {
        this.clock.reset();
        this.mode(RegistrationMode.CLOSED);
    }

    @Test
    @DisplayName("an invited person sees the address, makes the account with it and is signed in; the link works once")
    void accept() {
        this.mode(RegistrationMode.INVITATION);
        final String email = TestAccounts.freshName() + "@example.org";

        final Answer sent = ApiClient.administrator(this.port).post("/api/v1/invitations", Map.of("email", email));
        assertThat(sent.status()).as(sent.body()).isEqualTo(201);
        assertThat(sent.tree().get("mailed").booleanValue()).isTrue();
        final ConfirmationMail mail = this.mailer.last(email).orElseThrow();
        assertThat(mail.kind()).isEqualTo(ConfirmationMail.Kind.INVITATION);
        assertThat(sent.tree().get("link").isNull()).as("a mailed link is not shown").isTrue();
        assertThat(mail.link().toString()).startsWith(ApiClient.origin(this.port) + Invitations.ACCEPT_PATH + "#");
        final String token = mail.link().getFragment();

        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        assertThat(browser.post("/api/v1/registration/invitation", Map.of("token", token)).tree().get("email")
                .stringValue()).isEqualTo(email);
        final String name = TestAccounts.freshName();
        final Answer accepted = browser.post("/api/v1/registration/invitation/acceptance", Map.of("token", token,
                "username", name, "password", ApiClient.PASSWORD));
        assertThat(accepted.status()).as(accepted.body()).isEqualTo(201);
        assertThat(browser.get("/api/v1/account").tree().get("email").stringValue()).isEqualTo(email);

        final Answer again = this.accept(token, TestAccounts.freshName());
        assertThat(again.status()).isEqualTo(410);
        assertThat(again.problem()).isEqualTo("link-used");
        assertThat(this.accountsWith(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("of two acceptances of one invitation at the same moment, exactly one makes an account")
    void acceptedTwiceAtOnce() {
        this.mode(RegistrationMode.INVITATION);
        final String email = TestAccounts.freshName() + "@example.org";
        final String token = this.token(ApiClient.administrator(this.port).post("/api/v1/invitations",
                Map.of("email", email)));
        final CyclicBarrier start = new CyclicBarrier(2);
        final List<CompletableFuture<Answer>> answers = new ArrayList<>();
        for (int attempt = 0; attempt < 2; attempt++) {
            final String username = TestAccounts.freshName();
            answers.add(CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (final InterruptedException | BrokenBarrierException exception) {
                    throw new IllegalStateException(exception);
                }
                return this.accept(token, username);
            }));
        }

        final List<Integer> statuses = answers.stream().map(answer -> answer.join().status()).sorted().toList();

        assertThat(statuses).containsExactly(201, 410);
        assertThat(this.accountsWith(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("without a mail server the administrator gets the invitation link to pass on")
    void linkWithoutMail() {
        this.mode(RegistrationMode.INVITATION);
        this.mailer.available(false);
        final String email = TestAccounts.freshName() + "@example.org";
        try {
            final Answer sent = ApiClient.administrator(this.port).post("/api/v1/invitations", Map.of("email",
                    email));

            assertThat(sent.status()).as(sent.body()).isEqualTo(201);
            assertThat(sent.tree().get("mailed").booleanValue()).isFalse();
            final String token = URI.create(sent.tree().get("link").stringValue()).getFragment();
            assertThat(this.accept(token, TestAccounts.freshName()).status()).isEqualTo(201);
        } finally {
            this.mailer.reset();
        }
    }

    @Test
    @DisplayName("a withdrawn invitation and one replaced by a newer one stop working")
    void withdrawnAndReplaced() {
        this.mode(RegistrationMode.INVITATION);
        final ApiClient admin = ApiClient.administrator(this.port);
        final String email = TestAccounts.freshName() + "@example.org";
        final Answer first = admin.post("/api/v1/invitations", Map.of("email", email));
        final String older = this.token(first);
        final Answer second = admin.post("/api/v1/invitations", Map.of("email", email));
        final String newer = this.token(second);

        assertThat(this.accept(older, TestAccounts.freshName()).status()).isEqualTo(410);
        assertThat(admin.get("/api/v1/invitations").body()).doesNotContain(first.tree().get("invitation").get("id")
                .stringValue()).contains(second.tree().get("invitation").get("id").stringValue());

        assertThat(admin.delete("/api/v1/invitations/" + second.tree().get("invitation").get("id").stringValue())
                .status()).isEqualTo(204);
        final Answer withdrawn = this.accept(newer, TestAccounts.freshName());
        assertThat(withdrawn.status()).isEqualTo(410);
        assertThat(withdrawn.problem()).isEqualTo("link-expired");
        assertThat(this.accountsWith(email)).isZero();
    }

    @Test
    @DisplayName("an invitation expires after a week")
    void expires() {
        this.mode(RegistrationMode.INVITATION);
        final String email = TestAccounts.freshName() + "@example.org";
        final String token = this.token(ApiClient.administrator(this.port).post("/api/v1/invitations",
                Map.of("email", email)));

        this.clock.advance(Invitations.LIFETIME.plus(Duration.ofMinutes(1)));

        assertThat(this.accept(token, TestAccounts.freshName()).problem()).isEqualTo("link-expired");
        assertThat(this.accountsWith(email)).isZero();
    }

    @Test
    @DisplayName("a refused acceptance with a taken username leaves the invitation open")
    void takenUsernameKeepsInvitation() {
        this.mode(RegistrationMode.INVITATION);
        final String email = TestAccounts.freshName() + "@example.org";
        final String token = this.token(ApiClient.administrator(this.port).post("/api/v1/invitations",
                Map.of("email", email)));

        final Answer taken = this.accept(token, TestAccounts.member(this.accounts));
        assertThat(taken.status()).isEqualTo(409);
        assertThat(taken.problem()).isEqualTo("username-taken");

        assertThat(this.accept(token, TestAccounts.freshName()).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("while registration is closed, an administrator's invitation is still the way in: sent and accepted")
    void closed() {
        this.mode(RegistrationMode.INVITATION);
        final ApiClient admin = ApiClient.administrator(this.port);
        final String earlier = TestAccounts.freshName() + "@example.org";
        final String earlierToken = this.token(admin.post("/api/v1/invitations", Map.of("email", earlier)));
        this.mode(RegistrationMode.CLOSED);

        final String email = TestAccounts.freshName() + "@example.org";
        final Answer sent = ApiClient.administrator(this.port).post("/api/v1/invitations", Map.of("email", email));
        assertThat(sent.status()).as(sent.body()).isEqualTo(201);
        assertThat(this.accept(this.token(sent), TestAccounts.freshName()).status()).isEqualTo(201);
        assertThat(this.accept(earlierToken, TestAccounts.freshName()).status()).isEqualTo(201);
        assertThat(this.accountsWith(email)).isEqualTo(1);
        assertThat(this.accountsWith(earlier)).isEqualTo(1);

        final ApiClient visitor = new ApiClient(this.port);
        visitor.get("/api/v1/registration");
        final Answer selfRegistration = visitor.post("/api/v1/registration", Map.of("email",
                TestAccounts.freshName() + "@example.org", "username", TestAccounts.freshName(), "password",
                ApiClient.PASSWORD));
        assertThat(selfRegistration.status()).as("closed still refuses registering without an invitation")
                .isEqualTo(403);
        assertThat(selfRegistration.problem()).isEqualTo("registration-closed");
    }

    @Test
    @DisplayName("only administrators invite, and an address with an account is not invited")
    void whoAndWhom() {
        this.mode(RegistrationMode.INVITATION);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port).signIn(member);

        assertThat(browser.post("/api/v1/invitations", Map.of("email", "someone@example.org")).status())
                .isEqualTo(403);
        assertThat(browser.get("/api/v1/invitations").status()).isEqualTo(403);
        final Answer taken = ApiClient.administrator(this.port).post("/api/v1/invitations",
                Map.of("email", member + "@example.org"));
        assertThat(taken.status()).isEqualTo(409);
        assertThat(taken.problem()).isEqualTo("email-taken");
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
     * Returns the token of a sent invitation's link.
     *
     * @param sent the answer to the invitation
     * @return the token
     */
    @NotNull
    private String token(@NotNull final Answer sent) {
        assertThat(sent.status()).as(sent.body()).isEqualTo(201);
        return this.mailer.token(sent.tree().get("invitation").get("email").stringValue());
    }

    /**
     * Accepts an invitation in a new browser.
     *
     * @param token    the token
     * @param username the username
     * @return the answer
     */
    @NotNull
    private Answer accept(@NotNull final String token, @NotNull final String username) {
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        return browser.post("/api/v1/registration/invitation/acceptance", Map.of("token", token, "username",
                username, "password", ApiClient.PASSWORD));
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
