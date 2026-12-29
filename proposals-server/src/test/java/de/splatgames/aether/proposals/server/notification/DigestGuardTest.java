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

package de.splatgames.aether.proposals.server.notification;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.notification.delivery.NotificationWorker;
import de.splatgames.aether.proposals.server.notification.mail.DailyDigests;
import de.splatgames.aether.proposals.server.platform.mail.MailGuard;
import de.splatgames.aether.proposals.server.platform.mail.delivery.ClaimedMail;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxDelivery;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.SmtpDouble;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks that the send-time check of a daily digest drops only the entries its reader may no longer see and sends
 * the rest, and cancels the digest only when nothing is left.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DigestGuardTest {

    /**
     * The day the digests are sent for.
     */
    private static final LocalDate DAY = LocalDate.of(2030, 2, 3);

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * Reads accounts.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Runs work in transactions.
     */
    @Autowired
    private TransactionOperations transactions;

    /**
     * Writes notifications.
     */
    @Autowired
    private NotificationWorker worker;

    /**
     * The check of notification mails at send time.
     */
    @Autowired
    private MailGuard guard;

    /**
     * The server's clock.
     */
    @Autowired
    private MutableClock clock;

    /**
     * Writes the digests.
     */
    @Autowired
    private DailyDigests digests;

    /**
     * The notification rig.
     */
    private NotificationRig rig;

    /**
     * The mail rig, for a delivery to an SMTP double.
     */
    private MailRig mail;

    /**
     * Creates the rigs and empties the outbox.
     */
    @BeforeEach
    void rig() {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
        this.mail = new MailRig(this.database, this.transactions);
        this.mail.clear();
    }

    /**
     * Closes the mail rig.
     */
    @AfterEach
    void close() {
        this.mail.close();
    }

    @Test
    @DisplayName("a digest whose reader lost one project since it was written is sent without that project's entries")
    void dropsOnlyTheLostEntries() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String open = this.rig.project(owner, "public");
        final String closed = this.rig.project(owner, "private");
        this.rig.expect(200, "PUT", "/api/v1/projects/" + closed + "/deciders", owner,
                Map.of("deciders", List.of(reader)));
        this.daily(reader, open, closed);
        this.rig.topic(open, owner, "Visible roadmap");
        this.rig.topic(closed, owner, "Secret budget");
        this.rig.topic(closed, owner, "Secret hiring");
        this.digests.send(DAY);
        this.rig.expect(200, "PUT", "/api/v1/projects/" + closed + "/deciders", owner, Map.of("deciders", List.of()));

        this.deliverAll();

        assertThat(this.status(reader)).isEqualTo("SENT");
        final List<SmtpDouble.Letter> letters = this.letters(reader);
        assertThat(letters).hasSize(1);
        final String text = letters.getFirst().plain();
        assertThat(text).contains("Visible roadmap").doesNotContain("Secret budget").doesNotContain("Secret hiring");
        assertThat(letters.getFirst().subject()).as("the count follows what is left").contains("1 unread");
    }

    @Test
    @DisplayName("a digest whose reader lost every project since it was written is canceled")
    void cancelsWhenNothingIsLeft() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String closed = this.rig.project(owner, "private");
        this.rig.expect(200, "PUT", "/api/v1/projects/" + closed + "/deciders", owner,
                Map.of("deciders", List.of(reader)));
        this.daily(reader, closed);
        this.rig.topic(closed, owner, "Secret budget");
        this.digests.send(DAY);
        this.rig.expect(200, "PUT", "/api/v1/projects/" + closed + "/deciders", owner, Map.of("deciders", List.of()));

        this.deliverAll();

        assertThat(this.status(reader)).isEqualTo("CANCELLED");
        assertThat(this.letters(reader)).isEmpty();
    }

    @Test
    @DisplayName("a digest whose reader turned mails off since it was written is canceled as a whole")
    void cancelsWhenMailsWereTurnedOff() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String open = this.rig.project(owner, "public");
        this.daily(reader, open);
        this.rig.topic(open, owner, "Visible roadmap");
        this.digests.send(DAY);
        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", reader, Map.of("email", "off",
                "importantImmediately", false, "language", "en"));

        this.deliverAll();

        assertThat(this.status(reader)).isEqualTo("CANCELLED");
        assertThat(this.letters(reader)).isEmpty();
    }

    /**
     * Makes a person a daily reader who watches projects.
     *
     * @param reader   the person
     * @param projects the project keys
     * @throws IOException if a request fails
     */
    private void daily(@NotNull final UUID reader, @NotNull final String... projects) throws IOException {
        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", reader, Map.of("email", "daily",
                "importantImmediately", false, "language", "en"));
        for (final String project : projects) {
            this.rig.watch(reader, project, "project", 0, "all");
        }
    }

    /**
     * Returns the status of a person's digest in the outbox.
     *
     * @param person the person
     * @return the status
     */
    @NotNull
    private String status(@NotNull final UUID person) {
        return this.database.sql("SELECT status FROM mail_outbox WHERE recipient = ? AND template = ?")
                .params(this.rig.email(person), "notification.digest").query(String.class).single();
    }

    /**
     * Returns the letters the SMTP double got for a person.
     *
     * @param person the person
     * @return the letters
     */
    @NotNull
    private List<SmtpDouble.Letter> letters(@NotNull final UUID person) {
        final String address = this.rig.email(person);
        return this.mail.smtp.received().stream().filter(letter -> letter.to().equalsIgnoreCase(address)).toList();
    }

    /**
     * Delivers every waiting mail through the guard to the SMTP double.
     */
    private void deliverAll() {
        final OutboxDelivery delivery = this.mail.delivery(this.mail.smtp.sender(1_000), this.guard);
        final Instant later = this.clock.instant().plus(Duration.ofDays(1));
        Optional<ClaimedMail> next = this.mail.store.claim(later, this.mail.settings.lease());
        while (next.isPresent()) {
            delivery.deliver(next.get());
            next = this.mail.store.claim(later, this.mail.settings.lease());
        }
    }
}
