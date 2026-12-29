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

package de.splatgames.aether.proposals.server.identity.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountSessions;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMailer;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.FastPasswordHashing;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.TestPostgres;
import java.time.Clock;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.flywaydb.core.Flyway;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks the setup token: guesses are throttled, a set-up instance says so before any token is checked, and a server
 * without a configured token draws one, logs it and needs it.
 *
 * <p>The shared server has a configured setup token and is set up long before, so this test builds the setup by hand on
 * a database of its own, with the same migrations, and without a second application context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SetupTokenTest {

    /**
     * The token the setup under test needs.
     */
    private static final String TOKEN = "a-test-token";

    /**
     * The database of this test.
     */
    private static TestPostgres database;

    /**
     * The database's rows.
     */
    private static JdbcClient jdbc;

    /**
     * Runs a setup in a transaction, as the server does.
     */
    private static TransactionTemplate transactions;

    /**
     * The accounts, read.
     */
    private static AccountRows rows;

    /**
     * Creates the administrator.
     */
    private static Accounts accounts;

    /**
     * Holds the lock and stores the public address.
     */
    private static InstanceSettings settings;

    /**
     * The security log.
     */
    private static SecurityEvents events;

    /**
     * The setup under test, with {@link #TOKEN}.
     */
    private Setup setup;

    @BeforeAll
    static void startDatabase() {
        database = TestPostgres.start();
        final DriverManagerDataSource source = new DriverManagerDataSource(database.url(), TestPostgres.USER,
                database.password());
        Flyway.configure().dataSource(source).load().migrate();
        jdbc = JdbcClient.create(source);
        final DataSourceTransactionManager manager = new DataSourceTransactionManager(source);
        transactions = new TransactionTemplate(manager);
        final Clock clock = Clock.systemUTC();
        rows = new AccountRows(jdbc);
        settings = new InstanceSettings(jdbc, clock, "");
        events = new SecurityEvents(jdbc, clock, manager);
        accounts = new Accounts(rows, FastPasswordHashing.encoder(), events, settings, new AccountSessions(jdbc),
                new SignInThrottle(clock), clock);
    }

    @AfterAll
    static void stopDatabase() {
        database.close();
    }

    @BeforeEach
    void freshInstance() {
        jdbc.sql("DELETE FROM account").update();
        this.setup = new Setup(rows, accounts, settings, events, new SignInThrottle(Clock.systemUTC()),
                registration(), Clock.systemUTC(), TOKEN);
    }

    @Test
    @DisplayName("once the instance has an account, a setup is told so before its token is looked at")
    void doneBeforeTheToken() {
        assertThat(this.run(TOKEN, "first")).isNull();

        final ApiException refused = this.run("a wrong guess", "second");

        assertThat(refused).isNotNull();
        assertThat(refused.type()).isEqualTo(ProblemType.SETUP_DONE);
    }

    @Test
    @DisplayName("guesses of the token from one address are throttled; other addresses still get their turn")
    void guessesAreThrottled() {
        for (int attempt = 0; attempt < SignInThrottle.FREE_REQUESTS; attempt++) {
            final ApiException refused = this.run("guess " + attempt, "admin");
            assertThat(refused).isNotNull();
            assertThat(refused.status().value()).isEqualTo(403);
        }

        final ApiException held = this.run(TOKEN, "admin");

        assertThat(held).isNotNull();
        assertThat(held.status().value()).isEqualTo(429);
        assertThat(rows.any()).isFalse();
        assertThat(this.runFrom(TOKEN, "admin", "192.0.2.99")).isNull();
    }

    @Test
    @DisplayName("a server without a configured token draws one, logs it while it waits for its setup, and needs it")
    void drawsATokenWithoutOne() {
        final Setup drawn = new Setup(rows, accounts, settings, events, new SignInThrottle(Clock.systemUTC()),
                registration(), Clock.systemUTC(), "  ");
        assertThat(drawn.tokenRequired()).isTrue();
        assertThat(drawn.tokenDrawn()).isTrue();
        assertThat(this.setup.tokenDrawn()).isFalse();
        assertThat(this.setup.startWarning()).as("a configured token is never logged").isEmpty();
        final String line = drawn.startWarning().orElseThrow();
        final Matcher found = Pattern.compile("setup token: ([A-Za-z0-9_-]{32}) ").matcher(line);
        assertThat(found.find()).as(line).isTrue();
        final String token = found.group(1);
        assertThat(new Setup(rows, accounts, settings, events, new SignInThrottle(Clock.systemUTC()), registration(),
                Clock.systemUTC(), "").startWarning().orElseThrow()).as("each start draws its own")
                .doesNotContain(token);

        for (final String wrong : new String[] {"", "  ", TOKEN, token.substring(1)}) {
            final ApiException refused = catchThrowableOfType(ApiException.class, () -> transactions
                    .executeWithoutResult(status -> drawn.run(new Setup.Request("taker", null, null,
                            ApiClient.PASSWORD, null, wrong), "203.0.113.5")));
            assertThat(refused).as("token '%s'", wrong).isNotNull();
            assertThat(refused.status().value()).isEqualTo(403);
            assertThat(refused.getMessage()).contains("log");
        }
        assertThat(catchThrowableOfType(ApiException.class, () -> transactions.executeWithoutResult(status -> drawn
                .run(new Setup.Request("taker", null, null, ApiClient.PASSWORD, null, null), "127.0.0.1"))))
                .as("not even from the loopback address").isNotNull();
        assertThat(rows.any()).isFalse();

        assertThat(catchThrowableOfType(ApiException.class, () -> transactions.executeWithoutResult(status -> drawn
                .run(new Setup.Request("admin", null, null, ApiClient.PASSWORD, null, token), "203.0.113.6"))))
                .isNull();
        assertThat(drawn.startWarning()).as("set up already").isEmpty();
    }

    /**
     * Returns the registration settings of an instance that can send mail.
     *
     * @return the settings
     */
    @NotNull
    private static RegistrationSettings registration() {
        return new RegistrationSettings(settings, new StaticListableBeanFactory(Map.of("mailer",
                new RecordingConfirmationMailer())).getBeanProvider(ConfirmationMailer.class), events);
    }

    /**
     * Runs a setup from the address {@code 192.0.2.1}.
     *
     * @param token    the token sent
     * @param username the administrator's username
     * @return the refusal, or {@code null} if the setup worked
     */
    @Nullable
    private ApiException run(@NotNull final String token, @NotNull final String username) {
        return this.runFrom(token, username, "192.0.2.1");
    }

    /**
     * Runs a setup.
     *
     * @param token    the token sent
     * @param username the administrator's username
     * @param address  the client's address
     * @return the refusal, or {@code null} if the setup worked
     */
    @Nullable
    private ApiException runFrom(@NotNull final String token,
                                 @NotNull final String username,
                                 @NotNull final String address) {
        return catchThrowableOfType(ApiException.class, () -> transactions.executeWithoutResult(status -> this.setup
                .run(new Setup.Request(username, null, null, ApiClient.PASSWORD, null, token), address)));
    }
}
