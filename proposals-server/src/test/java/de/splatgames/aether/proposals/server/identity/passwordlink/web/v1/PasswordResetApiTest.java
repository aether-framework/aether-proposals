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

package de.splatgames.aether.proposals.server.identity.passwordlink.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.passwordlink.PasswordLinkPurpose;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import de.splatgames.aether.proposals.server.testing.TestTotp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks the password reset by mail: single use, expiry, no account enumeration, throttling, and what a reset ends.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PasswordResetApiTest {

    /**
     * How long a test waits at most for the mail the reset sends after its answer.
     */
    @NotNull
    private static final Duration MAIL_WAIT = Duration.ofSeconds(5);

    /**
     * A new password that meets the rules.
     */
    @NotNull
    private static final String NEW_PASSWORD = "another horse battery";

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private RecordingConfirmationMailer mailer;

    @Autowired
    private SignInThrottle throttle;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        // Sets the instance up with its public address, which reset links are made from.
        ApiClient.administrator(this.port);
        this.mailer.reset();
        this.throttle.clear();
    }

    @AfterEach
    void tearDown() {
        this.mailer.reset();
        this.throttle.clear();
        this.clock.reset();
    }

    @Test
    @DisplayName("a used reset link is refused the second time, and the password stays the one set first")
    void reuse() {
        final String member = TestAccounts.member(this.accounts);
        final String token = this.resetLink(member);

        assertThat(this.confirm(token, NEW_PASSWORD).status()).isEqualTo(204);
        final Answer again = this.confirm(token, "a third horse battery");

        assertThat(again.status()).isEqualTo(410);
        assertThat(again.problem()).isEqualTo("link-used");
        assertThat(new ApiClient(this.port).signIn(member, NEW_PASSWORD).status()).isEqualTo(200);
        assertThat(new ApiClient(this.port).signIn(member, "a third horse battery").status()).isEqualTo(401);
    }

    @Test
    @DisplayName("of two resets with one link at the same moment, exactly one sets its password")
    void concurrentRedeem() throws Exception {
        final String member = TestAccounts.member(this.accounts);
        final String token = this.resetLink(member);
        final CyclicBarrier start = new CyclicBarrier(2);
        final List<CompletableFuture<Answer>> answers = new ArrayList<>();
        for (final String password : List.of("first horse battery", "second horse battery")) {
            answers.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return this.confirm(token, password);
            }));
        }

        final List<Integer> statuses = answers.stream().map(answer -> answer.join().status()).sorted().toList();

        assertThat(statuses).containsExactly(204, 410);
        final boolean first = new ApiClient(this.port).signIn(member, "first horse battery").status() == 200;
        final boolean second = new ApiClient(this.port).signIn(member, "second horse battery").status() == 200;
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("a reset link expires after an hour, and the old password keeps working")
    void expiry() {
        final String member = TestAccounts.member(this.accounts);
        final String token = this.resetLink(member);

        this.clock.advance(PasswordLinkPurpose.RESET.lifetime().plus(Duration.ofMinutes(1)));
        final Answer late = this.confirm(token, NEW_PASSWORD);

        assertThat(late.status()).isEqualTo(410);
        assertThat(late.problem()).isEqualTo("link-expired");
        assertThat(new ApiClient(this.port).signIn(member, ApiClient.PASSWORD).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a known and an unknown address get the same answer, which does not wait for the mail")
    void noEnumeration() {
        final String member = TestAccounts.member(this.accounts);
        final String unknown = TestAccounts.freshName() + "@example.org";
        final Duration slowMail = Duration.ofMillis(600);
        this.mailer.slow(slowMail);

        final long before = System.nanoTime();
        final Answer forUnknown = this.request(unknown);
        final Answer forKnown = this.request(member + "@example.org");
        final Duration took = Duration.ofNanos(System.nanoTime() - before);

        assertThat(forKnown.status()).isEqualTo(202);
        assertThat(forUnknown.status()).isEqualTo(forKnown.status());
        assertThat(forUnknown.body()).isEqualTo(forKnown.body());
        assertThat(took).as("both answers together, while one mail takes %s", slowMail).isLessThan(slowMail);
        assertThat(this.mailer.await(member + "@example.org", 1, MAIL_WAIT)).singleElement()
                .extracting(ConfirmationMail::kind).isEqualTo(ConfirmationMail.Kind.RESET_PASSWORD);
        assertThat(this.mailer.to(unknown)).isEmpty();
        assertThat(this.links(unknown)).isZero();
    }

    @Test
    @DisplayName("an address asked for again within the cool-down gets no second mail, and the first link still works")
    void coolDown() {
        final String member = TestAccounts.member(this.accounts);
        final String token = this.resetLink(member);

        assertThat(this.request(member + "@example.org").status()).isEqualTo(202);
        // The requests are handled one after another, so once a later one has mailed, the repeated one is done too.
        final String later = TestAccounts.member(this.accounts) + "@example.org";
        this.request(later);
        this.mailer.await(later, 1, MAIL_WAIT);

        assertThat(this.mailer.to(member + "@example.org")).hasSize(1);
        assertThat(this.confirm(token, NEW_PASSWORD).status()).isEqualTo(204);
    }

    @Test
    @DisplayName("too many requests from one client are throttled")
    void throttled() {
        Answer last = null;
        for (int attempt = 0; attempt <= SignInThrottle.FREE_REQUESTS; attempt++) {
            last = this.request(TestAccounts.freshName() + "@example.org");
        }

        assertThat(last).isNotNull();
        assertThat(last.status()).isEqualTo(429);
    }

    @Test
    @DisplayName("without a mail server the reset is refused before anything happens")
    void mailUnavailable() {
        final String member = TestAccounts.member(this.accounts);
        this.mailer.available(false);

        final Answer refused = this.request(member + "@example.org");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.problem()).isEqualTo("mail-unavailable");
        assertThat(this.links(member + "@example.org")).isZero();
    }

    @Test
    @DisplayName("a password the rules refuse leaves the link usable")
    void refusedPasswordKeepsLink() {
        final String member = TestAccounts.member(this.accounts);
        final String token = this.resetLink(member);

        assertThat(this.confirm(token, "short").status()).isEqualTo(422);

        assertThat(this.confirm(token, NEW_PASSWORD).status()).isEqualTo(204);
    }

    @Test
    @DisplayName("a reset signs every browser out and still asks for the second factor")
    void endsSessionsKeepsSecondFactor() {
        final String member = TestAccounts.member(this.accounts);
        final ApiClient signedIn = new ApiClient(this.port).signIn(member);
        TestTotp.enable(signedIn, this.clock);
        final String token = this.resetLink(member);

        assertThat(this.confirm(token, NEW_PASSWORD).status()).isEqualTo(204);

        assertThat(signedIn.get("/api/v1/account").status()).isEqualTo(401);
        assertThat(new ApiClient(this.port).signIn(member, NEW_PASSWORD).status()).isEqualTo(202);
    }

    /**
     * Asks for a reset and returns the token of the mailed link.
     *
     * @param username the account, whose address is {@code <username>@example.org}
     * @return the token
     */
    @NotNull
    private String resetLink(@NotNull final String username) {
        final String email = username + "@example.org";
        final Answer requested = this.request(email);
        assertThat(requested.status()).as(requested.body()).isEqualTo(202);
        this.mailer.await(email, 1, MAIL_WAIT);
        return this.mailer.token(email);
    }

    /**
     * Asks for a reset from a fresh browser.
     *
     * @param email the address
     * @return the answer
     */
    @NotNull
    private Answer request(@NotNull final String email) {
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/setup");
        return browser.post("/api/v1/password-reset", Map.of("email", email));
    }

    /**
     * Sets a password with a reset link from a fresh browser.
     *
     * @param token    the token
     * @param password the new password
     * @return the answer
     */
    @NotNull
    private Answer confirm(@NotNull final String token, @NotNull final String password) {
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/setup");
        return browser.post("/api/v1/password-reset/confirmation", Map.of("token", token, "password", password));
    }

    /**
     * Counts the reset links of the accounts with an address.
     *
     * @param email the address
     * @return how many links exist
     */
    private int links(@NotNull final String email) {
        return this.jdbc.sql("SELECT count(*) FROM password_link l JOIN account a ON a.id = l.account_id "
                + "WHERE a.email = ?").param(email).query(Integer.class).single();
    }

    /**
     * Waits at a barrier.
     *
     * @param barrier the barrier
     */
    private static void await(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await();
        } catch (final Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
