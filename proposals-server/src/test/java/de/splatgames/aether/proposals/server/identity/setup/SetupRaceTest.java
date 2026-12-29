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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountSessions;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMailer;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import org.flywaydb.core.Flyway;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
 * Checks that two first-run setups at the same moment make exactly one administrator, and that a setup stores its
 * choices together with the administrator or not at all.
 *
 * <p>The shared server is set up long before, so this test builds the setup by hand on a database of its own, with
 * the same migrations, and without a second application context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SetupRaceTest {

    /**
     * How many races run, each on an empty instance.
     */
    private static final int ROUNDS = 5;

    /**
     * The database of this test.
     */
    private static TestPostgres database;

    /**
     * Reads and writes the database of this test.
     */
    private static JdbcClient jdbc;

    /**
     * Runs a setup in a transaction of its own, as the controller does.
     */
    private static TransactionTemplate transactions;

    /**
     * The setup under test, with {@link #TOKEN}.
     */
    private static Setup setup;

    /**
     * The setup token.
     */
    private static final String TOKEN = "a-race-token";

    /**
     * The throttle of the setup, cleared before each setup so that the many setups of this test are never held back.
     */
    private static final SignInThrottle THROTTLE = new SignInThrottle(Clock.systemUTC());

    /**
     * The mailer the setup sees; a test switches it off to stand for an instance without mail.
     */
    private static final RecordingConfirmationMailer MAILER = new RecordingConfirmationMailer();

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
        final AccountRows rows = new AccountRows(jdbc);
        final InstanceSettings settings = new InstanceSettings(jdbc, clock, "");
        final SecurityEvents events = new SecurityEvents(jdbc, clock, manager);
        final Accounts accounts = new Accounts(rows, FastPasswordHashing.encoder(), events, settings,
                new AccountSessions(jdbc), new SignInThrottle(clock), clock);
        final RegistrationSettings registration = new RegistrationSettings(settings,
                new StaticListableBeanFactory(Map.of("mailer", MAILER)).getBeanProvider(ConfirmationMailer.class),
                events);
        setup = new Setup(rows, accounts, settings, events, THROTTLE, registration, clock, TOKEN);
    }

    @AfterAll
    static void stopDatabase() {
        database.close();
    }

    @BeforeEach
    void freshInstance() {
        jdbc.sql("DELETE FROM account").update();
        jdbc.sql("DELETE FROM instance_setting WHERE name IN (:names)")
                .param("names", List.of(InstanceName.SETTING, RegistrationSettings.MODE,
                        InstanceSettings.PUBLIC_ADDRESS)).update();
    }

    @Test
    @DisplayName("of two setups at the same moment, exactly one makes the administrator, the other is told it is done")
    void oneAdministrator() {
        for (int round = 0; round < ROUNDS; round++) {
            jdbc.sql("DELETE FROM account").update();
            final List<String> results = race(List.of(
                    new Setup.Request("first" + round, null, null, ApiClient.PASSWORD, null, null),
                    new Setup.Request("second" + round, null, null, ApiClient.PASSWORD, null, null)));

            assertThat(results).as("round %s", round).containsExactly("created", "done");
            assertThat(administrators()).as("round %s", round).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("of two racing setups with different choices, the winner's name and mode are stored, never a mix")
    void winnerChooses() {
        for (int round = 0; round < ROUNDS; round++) {
            freshInstance();
            final List<String> results = race(List.of(
                    new Setup.Request("alpha" + round, null, null, ApiClient.PASSWORD, null, null, "Alpha",
                            RegistrationMode.OPEN),
                    new Setup.Request("beta" + round, null, null, ApiClient.PASSWORD, null, null, "Beta",
                            RegistrationMode.INVITATION)));

            assertThat(results).as("round %s", round).containsExactly("created", "done");
            final String winner = jdbc.sql("SELECT username FROM account").query(String.class).single();
            final boolean alpha = winner.startsWith("alpha");
            assertThat(setting(InstanceName.SETTING)).as("round %s", round).isEqualTo(alpha ? "Alpha" : "Beta");
            assertThat(setting(RegistrationSettings.MODE)).as("round %s", round)
                    .isEqualTo(alpha ? "OPEN" : "INVITATION");
        }
    }

    /**
     * Puts the mailer back after a test that switched it off.
     */
    @AfterEach
    void mailBack() {
        MAILER.reset();
    }

    @Test
    @DisplayName("without mail a setup that opens registration to anyone is refused and stores nothing; "
            + "invitations still work")
    void openNeedsMail() {
        MAILER.available(false);

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> run(new Setup.Request("ada", null,
                null, ApiClient.PASSWORD, null, null, "Lovelace Labs", RegistrationMode.OPEN))))
                .isInstanceOfSatisfying(ApiException.class, refused -> assertThat(refused.type())
                        .isEqualTo(ProblemType.MAIL_UNAVAILABLE));
        assertThat(administrators()).isZero();
        assertThat(setting(InstanceName.SETTING)).isNull();
        assertThat(setting(RegistrationSettings.MODE)).isNull();
        assertThat(setup.required()).isTrue();

        transactions.executeWithoutResult(status -> run(new Setup.Request("ada", null, null,
                ApiClient.PASSWORD, null, null, "Lovelace Labs", RegistrationMode.INVITATION)));
        assertThat(setting(RegistrationSettings.MODE)).isEqualTo("INVITATION");
    }

    @Test
    @DisplayName("a setup stores the instance's name and registration mode with the administrator")
    void storesChoices() {
        transactions.executeWithoutResult(status -> run(new Setup.Request("ada", "Ada", null,
                ApiClient.PASSWORD, null, null, "  Lovelace Labs  ", RegistrationMode.INVITATION)));

        assertThat(administrators()).isEqualTo(1);
        assertThat(setting(InstanceName.SETTING)).isEqualTo("Lovelace Labs");
        assertThat(setting(RegistrationSettings.MODE)).isEqualTo("INVITATION");
        assertThat(setup.required()).isFalse();
    }

    @Test
    @DisplayName("a setup stores the public address the browser sent, normalized, and counts as the first sign-in")
    void storesAddressAndFirstSignIn() {
        transactions.executeWithoutResult(status -> run(new Setup.Request("ada", "Ada", null,
                ApiClient.PASSWORD, " HTTP://Proposals.Example.org:8443/ ", null, null, null)));

        assertThat(setting(InstanceSettings.PUBLIC_ADDRESS)).isEqualTo("http://proposals.example.org:8443");
        assertThat(jdbc.sql("SELECT last_sign_in_at IS NOT NULL FROM account WHERE username = 'ada'")
                .query(Boolean.class).single()).as("setup signs the administrator in").isTrue();
    }

    @Test
    @DisplayName("a setup with a broken public address stores nothing, so the instance still waits for its setup")
    void brokenAddressStoresNothing() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> run(new Setup.Request("ada",
                "Ada", null, ApiClient.PASSWORD, "ftp://example.org", null, "Lab", null))))
                .isInstanceOf(ApiException.class);

        assertThat(administrators()).isZero();
        assertThat(setting(InstanceSettings.PUBLIC_ADDRESS)).isNull();
        assertThat(setting(InstanceName.SETTING)).isNull();
        assertThat(setup.required()).isTrue();
    }

    @Test
    @DisplayName("a setup without choices leaves the instance unnamed and closed")
    void defaultsWithoutChoices() {
        transactions.executeWithoutResult(status -> run(new Setup.Request("ada", null, null,
                ApiClient.PASSWORD, null, null, "   ", null)));

        assertThat(administrators()).isEqualTo(1);
        assertThat(setting(InstanceName.SETTING)).isNull();
        assertThat(setting(RegistrationSettings.MODE)).isNull();
    }

    @Test
    @DisplayName("a broken instance name or password stores nothing and the instance still waits for its setup")
    void brokenValueStoresNothing() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> run(new Setup.Request("ada", null,
                null, ApiClient.PASSWORD, null, null, "x".repeat(InstanceName.MAX_LENGTH + 1),
                RegistrationMode.OPEN)))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> run(new Setup.Request("ada", null,
                null, "short", null, null, "Fine", RegistrationMode.OPEN))))
                .isInstanceOf(ApiException.class);

        assertThat(administrators()).isZero();
        assertThat(setting(InstanceName.SETTING)).isNull();
        assertThat(setting(RegistrationSettings.MODE)).isNull();
        assertThat(setup.required()).isTrue();
    }

    @Test
    @DisplayName("once set up, a second setup is refused and changes neither the name nor the mode")
    void locksAfterUse() {
        transactions.executeWithoutResult(status -> run(new Setup.Request("ada", null, null,
                ApiClient.PASSWORD, null, null, "First", RegistrationMode.CLOSED)));

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> run(new Setup.Request("mallory",
                null, null, ApiClient.PASSWORD, null, null, "Taken", RegistrationMode.OPEN))))
                .isInstanceOfSatisfying(ApiException.class,
                        exception -> assertThat(exception.type()).isEqualTo(ProblemType.SETUP_DONE));
        assertThat(administrators()).isEqualTo(1);
        assertThat(setting(InstanceName.SETTING)).isEqualTo("First");
        assertThat(setting(RegistrationSettings.MODE)).isEqualTo("CLOSED");
    }

    /**
     * Runs a setup with the right token, outside of any throttle wait.
     *
     * @param request the setup, its token ignored
     * @return the administrator
     */
    @NotNull
    private static Account run(@NotNull final Setup.Request request) {
        THROTTLE.clear();
        return setup.run(new Setup.Request(request.username(), request.displayName(), request.email(),
                request.password(), request.publicAddress(), TOKEN, request.instanceName(),
                request.registrationMode()), null);
    }

    /**
     * Runs the setups at the same moment, each in a transaction of its own.
     *
     * @param requests the setups
     * @return per setup {@code created}, {@code done} or the unexpected message, sorted
     */
    @NotNull
    private static List<String> race(@NotNull final List<Setup.Request> requests) {
        final CyclicBarrier start = new CyclicBarrier(requests.size());
        final List<CompletableFuture<String>> outcomes = new ArrayList<>();
        for (final Setup.Request request : requests) {
            outcomes.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                try {
                    transactions.executeWithoutResult(status -> run(request));
                    return "created";
                } catch (final ApiException exception) {
                    return exception.type() == ProblemType.SETUP_DONE ? "done" : exception.getMessage();
                }
            }));
        }
        return outcomes.stream().map(CompletableFuture::join).sorted().toList();
    }

    /**
     * Counts the administrators.
     *
     * @return their number
     */
    private static int administrators() {
        return jdbc.sql("SELECT count(*) FROM account WHERE instance_role = 'ADMINISTRATOR'").query(Integer.class)
                .single();
    }

    /**
     * Reads a stored setting.
     *
     * @param name the setting's name
     * @return its value, or {@code null} if none is stored
     */
    @Nullable
    private static String setting(@NotNull final String name) {
        return jdbc.sql("SELECT setting_value FROM instance_setting WHERE name = :name").param("name", name)
                .query(String.class).optional().orElse(null);
    }

    /**
     * Waits at the barrier.
     *
     * @param barrier the barrier
     */
    private static void await(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        } catch (final BrokenBarrierException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
