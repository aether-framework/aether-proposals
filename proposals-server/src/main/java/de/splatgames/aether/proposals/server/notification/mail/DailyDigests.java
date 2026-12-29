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

package de.splatgames.aether.proposals.server.notification.mail;

import de.splatgames.aether.proposals.server.notification.Readers;
import de.splatgames.aether.proposals.server.notification.inbox.Inbox;
import de.splatgames.aether.proposals.server.notification.inbox.InboxEntry;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.mail.Enqueued;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the daily digests: one mail a day per person who chose them, with the entries still unread.
 *
 * <h2>Once a day</h2>
 * Each person's digest is written in one transaction that first claims the day in the table
 * {@code notification_digest}, then takes the waiting entries and writes the mail into the outbox. The claim, the
 * mail and the cleared marks commit together or not at all: after a crash before the commit, the next run sends the
 * digest; after the commit, no run sends a second one that day, and two runs at once wait for each other on the claim.
 * Entries that arrive after the day's digest wait for the next day.
 *
 * <h2>Switching and failures</h2>
 * Who switches from the digest to mails at once gets what was waiting as one digest on the next run, at any hour;
 * who turns mails off loses only the mail, never the inbox entries. A digest that fails {@value #MAX_FAILURES} times in
 * a row is given up with one log line; its entries stay in the inbox.
 *
 * <h2>Read access</h2>
 * Entries of projects the person can no longer read are left out at the time the digest is written, and a digest
 * without entries is not sent.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DailyDigests {

    /**
     * How many failures in a row end the tries of a person's digest.
     */
    static final int MAX_FAILURES = 5;

    /**
     * The log, for a person's digest that failed.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(DailyDigests.class);

    /**
     * The inbox.
     */
    @NotNull
    private final Inbox inbox;

    /**
     * The settings.
     */
    @NotNull
    private final SettingsStore settings;

    /**
     * The mail writer.
     */
    @NotNull
    private final NotificationMails mails;

    /**
     * The read access.
     */
    @NotNull
    private final Readers readers;

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Runs each person's digest in a transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the digests.
     *
     * @param inbox        the inbox
     * @param settings     the settings
     * @param mails        the mail writer
     * @param readers      the read access
     * @param database     the database
     * @param transactions the transaction manager
     * @param clock        the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public DailyDigests(@NotNull final Inbox inbox, @NotNull final SettingsStore settings,
                        @NotNull final NotificationMails mails, @NotNull final Readers readers,
                        @NotNull final JdbcClient database, @NotNull final PlatformTransactionManager transactions,
                        @NotNull final Clock clock) {
        this.inbox = Objects.requireNonNull(inbox, "inbox");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.mails = Objects.requireNonNull(mails, "mails");
        this.readers = Objects.requireNonNull(readers, "readers");
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Sends the digests of a day to everybody with entries waiting who has not had that day's digest yet, and the
     * left-over entries of everybody who switched to mails at once.
     *
     * <p>Called in a transaction, every digest joins it; called outside one, every digest has its own.
     *
     * @param day the day
     * @return how many digests were written
     * @throws NullPointerException if {@code day} is {@code null}
     */
    public int send(@NotNull final LocalDate day) {
        return this.run(Objects.requireNonNull(day, "day"));
    }

    /**
     * Sends the left-over entries of everybody who switched from the daily digest to mails at once, without waiting
     * for the hour of the digests, so switching never loses what was waiting.
     *
     * @return how many digests were written
     */
    public int sendSwitched() {
        return this.run(null);
    }

    /**
     * Sends digests to everybody with entries waiting.
     *
     * @param day the day of the daily digests, or {@code null} to send only to those who switched to mails at once
     * @return how many digests were written
     */
    private int run(@Nullable final LocalDate day) {
        int sent = 0;
        for (final PersonId person : this.inbox.waitingForDigest()) {
            try {
                if (Boolean.TRUE.equals(this.transactions.execute(status -> this.sendOne(person, day)))) {
                    sent++;
                }
            } catch (final RuntimeException exception) {
                this.failed(person, exception);
            }
        }
        return sent;
    }

    /**
     * Counts a failed digest; after {@value #MAX_FAILURES} failures in a row the waiting entries leave the digest, so
     * it stops being tried, and the log says so once.
     *
     * @param person    the person
     * @param exception the failure
     */
    private void failed(@NotNull final PersonId person, @NotNull final RuntimeException exception) {
        try {
            this.transactions.executeWithoutResult(status -> {
                final int failures = this.database.sql("INSERT INTO notification_digest_failure (person_id, attempts, "
                                + "failed_at) VALUES (?, 1, ?) ON CONFLICT (person_id) DO UPDATE SET "
                                + "attempts = notification_digest_failure.attempts + 1, failed_at = EXCLUDED.failed_at "
                                + "RETURNING attempts")
                        .params(person.value(), Timestamp.from(this.clock.instant()))
                        .query(Integer.class).single();
                if (failures >= MAX_FAILURES) {
                    LOGGER.warn("The notification digest of {} failed {} times in a row; its entries stay in the inbox "
                            + "and leave the digest", person, failures, exception);
                    this.database.sql("UPDATE notification_entry SET digest_pending = false WHERE person_id = ? "
                            + "AND digest_pending").param(person.value()).update();
                    this.database.sql("DELETE FROM notification_digest_failure WHERE person_id = ?")
                            .param(person.value()).update();
                } else {
                    LOGGER.debug("The notification digest of {} failed; it is tried again on the next run", person,
                            exception);
                }
            });
        } catch (final RuntimeException failure) {
            LOGGER.warn("Counting a failed notification digest failed too", failure);
        }
    }

    /**
     * Sends one person's digest.
     *
     * @param person the person
     * @param day    the day of the daily digests, or {@code null} to send only if the person switched to mails at once
     * @return {@code true} if a digest was written
     */
    private boolean sendOne(@NotNull final PersonId person, @Nullable final LocalDate day) {
        final NotificationSettings chosen = this.settings.of(person);
        if (chosen.email() == EmailMode.OFF) {
            this.inbox.takeDigest(person, this.readers.check());
            return false;
        }
        if (chosen.email() == EmailMode.IMMEDIATE) {
            return this.write(person, chosen, null);
        }
        if (day == null) {
            return false;
        }
        final int claimed = this.database.sql("INSERT INTO notification_digest (person_id, day, mail_id, entries, "
                        + "created_at) VALUES (?, ?, ?, 1, ?) ON CONFLICT DO NOTHING")
                .params(person.value(), Date.valueOf(day), UUID.randomUUID(), Timestamp.from(this.clock.instant()))
                .update();
        return claimed != 0 && this.write(person, chosen, day);
    }

    /**
     * Takes the waiting entries and writes the digest.
     *
     * @param person the person
     * @param chosen what they chose
     * @param day    the claimed day, or {@code null} for left-over entries
     * @return {@code true} if a digest was written
     */
    private boolean write(@NotNull final PersonId person, @NotNull final NotificationSettings chosen,
                          @Nullable final LocalDate day) {
        final List<InboxEntry> entries = this.inbox.takeDigest(person, this.readers.check());
        final Optional<Enqueued> mail = entries.isEmpty() ? Optional.empty()
                : this.mails.digest(person, chosen, entries);
        this.database.sql("DELETE FROM notification_digest_failure WHERE person_id = ?").param(person.value())
                .update();
        if (day == null) {
            return mail.isPresent();
        }
        if (mail.isEmpty()) {
            this.database.sql("DELETE FROM notification_digest WHERE person_id = ? AND day = ?")
                    .params(person.value(), Date.valueOf(day)).update();
            return false;
        }
        this.database.sql("UPDATE notification_digest SET mail_id = ?, entries = ? WHERE person_id = ? AND day = ?")
                .params(mail.get().id(), entries.size(), person.value(), Date.valueOf(day)).update();
        return true;
    }
}
