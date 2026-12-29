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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks what the outbox takes, what it refuses at once, and how the server wires it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class MailOutboxTest {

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
     * The outbox of the shared server.
     */
    @Autowired
    private MailOutbox serverOutbox;

    /**
     * The background delivery of the shared server.
     */
    @Autowired
    private OutboxRunner runner;

    /**
     * The settings bound from {@code application.properties}.
     */
    @Autowired
    private MailSettings settings;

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

    @Test
    @DisplayName("an unknown template, a missing subject value or a bad link is refused in the caller, nothing stored")
    void refusedAtOnce() {
        assertThatThrownBy(() -> this.rig.outbox.enqueue(Mail.builder("ada@example.org", "nothing-here").build()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> this.rig.outbox.enqueue(Mail.builder("ada@example.org", "sample").build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[name]");
        assertThatThrownBy(() -> this.rig.outbox.enqueue(Mail.builder("ada@example.org", "sample")
                .value("name", "Ada").value("link", "javascript:alert(1)").build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("'link'");
        assertThatThrownBy(() -> this.rig.outbox.enqueue(null)).isInstanceOf(NullPointerException.class);

        assertThat(this.rig.count("true")).isZero();
        assertThat(this.rig.wakeUps.get()).isZero();
    }

    @Test
    @DisplayName("a mail is stored due at once, in a language with texts, living as long as asked or configured")
    void stored() {
        final Instant now = this.rig.clock.instant();
        final Enqueued plain = this.rig.outbox.enqueue(Mail.builder("ada@example.org", "sample-plain")
                .language("fr-CA").build());
        final Enqueued shortLived = this.rig.outbox.enqueue(Mail.builder("bob@example.org", "sample-plain")
                .language("de-CH").lifetime(Duration.ofMinutes(5)).build());

        assertThat(plain.mode()).isEqualTo(DeliveryMode.IMMEDIATE);
        assertThat(this.rig.column(plain.id(), "language")).isEqualTo("en");
        assertThat(this.rig.column(shortLived.id(), "language")).isEqualTo("de");
        assertThat(this.rig.column(plain.id(), "status")).isEqualTo("PENDING");
        assertThat(this.rig.column(plain.id(), "category")).isEqualTo("TRANSACTIONAL");
        assertThat(this.time(plain.id(), "next_try_at")).isEqualTo(now);
        assertThat(this.time(plain.id(), "expires_at")).isEqualTo(now.plus(Duration.ofHours(1)));
        assertThat(this.time(shortLived.id(), "expires_at")).isEqualTo(now.plus(Duration.ofMinutes(5)));
        assertThat(this.rig.wakeUps.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("the server's outbox has no mail server in tests: it keeps mails and its delivery sends none")
    void serverWiring() {
        assertThat(this.serverOutbox.available()).isFalse();
        assertThat(this.runner.isRunning()).isTrue();
        assertThat(this.settings.lease()).isEqualTo(Duration.ofMinutes(2));
        assertThat(this.settings.maxTries()).isEqualTo(10);

        final UUID id = this.serverOutbox.enqueue(Mail.builder("ada@example.org", "sample-plain").build()).id();
        this.runner.wake();

        assertThat(this.rig.column(id, "status")).isEqualTo("PENDING");
        assertThat(this.rig.column(id, "tries")).isEqualTo("0");
    }

    /**
     * Reads a time column of a mail.
     *
     * @param id     the mail
     * @param column the column
     * @return its value
     */
    @NotNull
    private Instant time(@NotNull final UUID id, @NotNull final String column) {
        return this.jdbc.sql("SELECT " + column + " FROM mail_outbox WHERE id = :id").param("id", id)
                .query(OffsetDateTime.class).single().toInstant();
    }
}
