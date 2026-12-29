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

package de.splatgames.aether.proposals.server.platform.mail.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.platform.mail.Mail;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.SmtpDouble;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks that a refusal caused by this server's own configuration (sender, sign-in, relay) pauses the whole outbox
 * instead of failing every mail for good, and that a refusal of one recipient still fails only that mail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
@ExtendWith(OutputCaptureExtension.class)
class OutboxPauseTest {

    /**
     * The line logged once when sending pauses.
     */
    @NotNull
    private static final String PAUSED = "Mail sending is paused";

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

    @BeforeEach
    void build() {
        this.rig = new MailRig(this.jdbc, this.transactions);
        this.rig.clear();
    }

    @AfterEach
    void close() {
        this.rig.close();
    }

    @ParameterizedTest
    @EnumSource(value = SmtpDouble.Mood.class, names = {"REFUSES_SENDER", "WANTS_SIGN_IN", "DENIES_RELAY"})
    @DisplayName("a refusal of this server's own setup pauses all sending, keeps every mail waiting, and logs once")
    void ownSetupPauses(@NotNull final SmtpDouble.Mood mood, @NotNull final CapturedOutput output) {
        final UUID first = this.put("ada@example.org");
        final UUID second = this.put("bob@example.org");
        final Instant start = this.rig.clock.instant();
        this.rig.smtp.mood(mood);
        final OutboxDelivery delivery = this.rig.delivery();

        assertThat(delivery.deliverDue()).as("one try, then the pause stops the rest").isEqualTo(1);
        for (final UUID id : new UUID[] {first, second}) {
            assertThat(this.rig.column(id, "status")).isEqualTo("PENDING");
            assertThat(this.rig.column(id, "tries")).as("a paused try is not counted").isEqualTo("0");
            assertThat(this.rig.column(id, "claim")).isNull();
        }
        assertThat(delivery.pausedUntil()).isEqualTo(start.plusSeconds(10));
        assertThat(delivery.deliverDue()).as("nothing is taken while paused").isZero();
        assertThat(this.rig.smtp.connections()).isEqualTo(1);

        this.rig.clock.advance(Duration.ofSeconds(10));
        assertThat(delivery.deliverDue()).isEqualTo(1);
        assertThat(delivery.pausedUntil()).as("the next pause is longer").isEqualTo(start.plusSeconds(10 + 30));
        assertThat(output.getAll().split(PAUSED, -1)).as("the cause is logged once").hasSize(2);

        this.rig.smtp.mood(SmtpDouble.Mood.FRIENDLY);
        this.rig.clock.advance(Duration.ofSeconds(30));
        assertThat(delivery.deliverDue()).isEqualTo(2);
        assertThat(this.rig.column(first, "status")).isEqualTo("SENT");
        assertThat(this.rig.column(second, "status")).isEqualTo("SENT");
        assertThat(this.rig.column(first, "tries")).isEqualTo("1");
        assertThat(delivery.pausedUntil()).isNull();
    }

    @Test
    @DisplayName("a refusal of one recipient fails only that mail and pauses nothing")
    void oneRecipient() {
        this.rig.smtp.refuse("bob@example.org", 550);
        final UUID refused = this.put("bob@example.org");
        final UUID fine = this.put("ada@example.org");
        final OutboxDelivery delivery = this.rig.delivery();

        assertThat(delivery.deliverDue()).isEqualTo(2);

        assertThat(this.rig.column(refused, "status")).isEqualTo("FAILED");
        assertThat(this.rig.column(fine, "status")).isEqualTo("SENT");
        assertThat(delivery.pausedUntil()).isNull();
    }

    @Test
    @DisplayName("a mail that is paused past its lifetime expires like any other waiting mail")
    void pausedPastLifetime() {
        final UUID id = this.rig.outbox.enqueue(Mail.builder("ada@example.org", "sample").value("name", "A")
                .lifetime(Duration.ofMinutes(1)).build()).id();
        this.rig.smtp.mood(SmtpDouble.Mood.REFUSES_SENDER);
        final OutboxDelivery delivery = this.rig.delivery();
        for (int round = 0; round < 3; round++) {
            delivery.deliverDue();
            this.rig.clock.advance(Duration.ofSeconds(40));
        }

        this.rig.store.expire(this.rig.clock.instant());

        assertThat(this.rig.column(id, "status")).isEqualTo("FAILED");
        assertThat(this.rig.column(id, "last_error")).startsWith("expired: ");
        assertThat(this.jdbc.sql("SELECT next_try_at FROM mail_outbox WHERE id = :id").param("id", id)
                .query(OffsetDateTime.class).single().toInstant()).isBeforeOrEqualTo(this.rig.clock.instant());
    }

    /**
     * Enqueues a sample mail.
     *
     * @param to the recipient
     * @return its id
     */
    @NotNull
    private UUID put(@NotNull final String to) {
        return this.rig.outbox.enqueue(Mail.builder(to, "sample").value("name", "N").build()).id();
    }
}
