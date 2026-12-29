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

package de.splatgames.aether.proposals.server.platform.mail;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.platform.mail.delivery.MailEnqueued;
import de.splatgames.aether.proposals.server.platform.mail.delivery.SmtpConnection;
import de.splatgames.aether.proposals.server.platform.mail.digest.MailDigests;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.SmtpDouble;
import java.time.Duration;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks the background delivery: it sends what waits when it starts and what comes while it runs, does the rounds'
 * housekeeping, and does nothing without a mail server or after it stopped.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class OutboxRunnerTest {

    /**
     * The database of the shared server.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Transactions on that database.
     */
    @Autowired
    private TransactionOperations transactions;

    /**
     * The outbox, mail server and clock of each test.
     */
    private MailRig rig;

    /**
     * The runner under test, stopped after each test.
     */
    private OutboxRunner runner;

    /**
     * The runner of the shared server, woken by the commits of new mails.
     */
    @Autowired
    private OutboxRunner serverRunner;

    /**
     * Publishes events in the shared server.
     */
    @Autowired
    private ApplicationEventPublisher events;

    @BeforeEach
    void build() {
        this.rig = new MailRig(this.jdbc, this.transactions);
        this.rig.clear();
        this.runner = this.runner(new SmtpConnection(this.rig.smtp.sender(1_000), MailRig.FROM));
    }

    @AfterEach
    void close() {
        this.runner.stop();
        this.rig.close();
    }

    @Test
    @DisplayName("on start it sends what waited, and while running a new mail goes out on the wake-up")
    void sends() {
        final UUID waiting = this.put("ada@example.org");
        this.runner.start();
        assertThat(this.rig.smtp.next().to()).isEqualTo("ada@example.org");

        final UUID fresh = this.put("bob@example.org");
        final long woken = System.nanoTime();
        this.runner.wake();
        assertThat(this.rig.smtp.next().to()).isEqualTo("bob@example.org");
        assertThat(Duration.ofNanos(System.nanoTime() - woken)).as("well before the next round")
                .isLessThan(this.rig.settings.poll().dividedBy(5));

        this.runner.stop();
        assertThat(this.rig.column(waiting, "status")).isEqualTo("SENT");
        assertThat(this.rig.column(fresh, "status")).isEqualTo("SENT");
        assertThat(this.rig.smtp.received()).hasSize(2);
    }

    @Test
    @DisplayName("a round marks expired mails failed, deletes old finished ones and writes due digests")
    void housekeeping() {
        this.rig.smtp.mood(SmtpDouble.Mood.BUSY);
        final UUID old = this.put("old@example.org");
        this.rig.delivery().deliverDue();
        this.rig.preferences.choose("ada@example.org", DeliveryMode.DIGEST);
        this.rig.outbox.enqueue(Mail.builder("ada@example.org", "sample").value("name", "A")
                .category(MailCategory.NOTIFICATION).lifetime(Duration.ofDays(3)).build());
        this.rig.clock.advance(Duration.ofDays(1));

        this.runner.round();

        assertThat(this.rig.column(old, "status")).isEqualTo("FAILED");
        assertThat(this.rig.count("template = 'digest'")).isEqualTo(1);
        this.rig.clock.advance(Duration.ofDays(30).plusSeconds(1));
        this.runner.round();
        assertThat(this.rig.count("id = '" + old + "'")).isZero();
    }

    @Test
    @DisplayName("without a mail server, and after stop, a wake-up sends nothing")
    void idle() {
        final OutboxRunner without = this.runner(new SmtpConnection(null, ""));
        without.start();
        assertThat(without.isRunning()).isTrue();
        final UUID id = this.put("ada@example.org");
        without.wake();
        without.stop();
        assertThat(without.isRunning()).isFalse();
        assertThat(this.rig.column(id, "tries")).isEqualTo("0");

        this.runner.start();
        this.runner.stop();
        final UUID late = this.put("bob@example.org");
        this.runner.wake();

        assertThat(this.rig.column(late, "tries")).isEqualTo("0");
    }

    @Test
    @DisplayName("the server's runner is woken right after the commit of a new mail, and not before it")
    void wokenAfterCommit() {
        final int before = this.serverRunner.wakeUps();

        this.transactions.executeWithoutResult(status -> {
            this.events.publishEvent(new MailEnqueued());
            assertThat(this.serverRunner.wakeUps()).as("inside the transaction").isEqualTo(before);
        });

        assertThat(this.serverRunner.wakeUps()).as("right after the commit").isEqualTo(before + 1);
        this.transactions.executeWithoutResult(status -> {
            this.events.publishEvent(new MailEnqueued());
            status.setRollbackOnly();
        });
        assertThat(this.serverRunner.wakeUps()).as("a rolled-back mail wakes nobody").isEqualTo(before + 1);
    }

    @Test
    @DisplayName("without a mail server the rounds still run: expiry, clean-up and digests")
    void housekeepingWithoutMailServer() {
        final OutboxRunner without = this.runner(new SmtpConnection(null, ""));
        final UUID old = this.put("old@example.org");
        this.rig.clock.advance(Duration.ofHours(2));

        without.start();
        try {
            assertThat(without.scheduled()).isTrue();
            without.round();
        } finally {
            without.stop();
        }

        assertThat(without.scheduled()).isFalse();
        assertThat(this.rig.column(old, "status")).isEqualTo("FAILED");
        assertThat(this.rig.column(old, "last_error")).isEqualTo("expired: never tried");
    }

    @Test
    @DisplayName("a step of a round that fails does not keep the others from running, nor the senders from waking")
    void failingStep() {
        final MailDigests broken = new MailDigests(JdbcClient.create(new DriverManagerDataSource("jdbc:none:")),
                this.rig.store, this.rig.texts, this.transactions, event -> { });
        final OutboxRunner runner = new OutboxRunner(new SmtpConnection(this.rig.smtp.sender(1_000), MailRig.FROM),
                this.rig.store, this.rig.texts, this.rig.settings, broken, this.rig.clock);
        final UUID old = this.put("old@example.org");
        this.rig.clock.advance(Duration.ofHours(2));
        final int before = runner.wakeUps();

        runner.round();

        assertThat(this.rig.column(old, "status")).isEqualTo("FAILED");
        assertThat(runner.wakeUps()).isEqualTo(before + this.rig.settings.workers());
    }

    @Test
    @DisplayName("stop returns only once no try is on its way any more")
    void stopWaitsForTheWorkers() {
        this.rig.smtp.mood(SmtpDouble.Mood.SILENT);
        final UUID id = this.put("ada@example.org");
        this.runner.start();
        this.runner.wake();

        this.runner.stop();

        assertThat(this.runner.idle()).isTrue();
        assertThat(this.runner.scheduled()).isFalse();
        assertThat(this.rig.column(id, "status")).isEqualTo("PENDING");
    }

    /**
     * Makes a runner on the rig.
     *
     * @param smtp the mail server
     * @return the runner, not started
     */
    @NotNull
    private OutboxRunner runner(@NotNull final SmtpConnection smtp) {
        return new OutboxRunner(smtp, this.rig.store, this.rig.texts, this.rig.settings, this.rig.digests,
                this.rig.clock);
    }

    /**
     * Enqueues a plain sample mail.
     *
     * @param to the recipient
     * @return its id
     */
    @NotNull
    private UUID put(@NotNull final String to) {
        return this.rig.outbox.enqueue(Mail.builder(to, "sample-plain").build()).id();
    }
}
