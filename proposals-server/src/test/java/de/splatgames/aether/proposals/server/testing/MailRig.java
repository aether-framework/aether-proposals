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

package de.splatgames.aether.proposals.server.testing;

import de.splatgames.aether.proposals.server.platform.mail.MailGuard;
import de.splatgames.aether.proposals.server.platform.mail.MailOutbox;
import de.splatgames.aether.proposals.server.platform.mail.MailPreferences;
import de.splatgames.aether.proposals.server.platform.mail.MailSettings;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxDelivery;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxStore;
import de.splatgames.aether.proposals.server.platform.mail.delivery.SmtpConnection;
import de.splatgames.aether.proposals.server.platform.mail.digest.MailDigests;
import de.splatgames.aether.proposals.server.platform.mail.template.MailTexts;
import de.splatgames.aether.proposals.server.platform.security.SecretKeys;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.support.TransactionOperations;

/**
 * The mail outbox of a test: the database of the shared server, an {@link SmtpDouble}, a {@link TestClock} and
 * outbox, digests and deliveries built on them, so a test drives every step itself instead of waiting for the
 * background.
 *
 * <p>The server's own background delivery runs only with a mail server, which the shared test server has not; it
 * never touches the rows of a test. {@link #clear()} empties the mail tables before each test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MailRig implements AutoCloseable {

    /**
     * The sender address of every test mail.
     */
    @NotNull
    public static final String FROM = "Proposals <proposals@house.example>";

    /**
     * The database.
     */
    @NotNull
    public final JdbcClient jdbc;

    /**
     * Runs work in a transaction.
     */
    @NotNull
    public final TransactionOperations transactions;

    /**
     * The time of every part of the rig.
     */
    @NotNull
    public final TestClock clock = new TestClock();

    /**
     * The mail server.
     */
    @NotNull
    public final SmtpDouble smtp = new SmtpDouble();

    /**
     * The settings: lease 5 s, try bound 2 s, 4 tries, first retry 10 s growing by 3, lifetime 1 h.
     */
    @NotNull
    public final MailSettings settings;

    /**
     * The table access.
     */
    @NotNull
    public final OutboxStore store;

    /**
     * The texts of the class path, test templates included.
     */
    @NotNull
    public final MailTexts texts;

    /**
     * The recipients' choices.
     */
    @NotNull
    public final MailPreferences preferences;

    /**
     * The digests.
     */
    @NotNull
    public final MailDigests digests;

    /**
     * The outbox under test.
     */
    @NotNull
    public final MailOutbox outbox;

    /**
     * How many wake-up events the outbox and the digests published.
     */
    @NotNull
    public final AtomicInteger wakeUps = new AtomicInteger();

    /**
     * The deliveries made, closed with the rig.
     */
    @NotNull
    private final List<OutboxDelivery> deliveries = new CopyOnWriteArrayList<>();

    /**
     * Builds the rig with the default settings.
     *
     * @param jdbc         the database of the shared server
     * @param transactions runs work in a transaction
     */
    public MailRig(@NotNull final JdbcClient jdbc, @NotNull final TransactionOperations transactions) {
        this(jdbc, transactions, settings(Duration.ofSeconds(5), Duration.ofSeconds(2), 4));
    }

    /**
     * Builds the rig.
     *
     * @param jdbc         the database of the shared server
     * @param transactions runs work in a transaction
     * @param settings     the outbox settings
     */
    public MailRig(@NotNull final JdbcClient jdbc, @NotNull final TransactionOperations transactions,
                   @NotNull final MailSettings settings) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.settings = settings;
        this.store = new OutboxStore(jdbc, new SecretKeys(TestSecretKey.VALUE));
        try {
            this.texts = new MailTexts("https://proposals.example.org");
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        this.preferences = new MailPreferences(jdbc, this.clock);
        this.digests = new MailDigests(jdbc, this.store, this.texts, transactions,
                event -> this.wakeUps.incrementAndGet());
        this.outbox = new MailOutbox(this.store, this.digests, this.preferences, this.texts, settings,
                new SmtpConnection(this.smtp.sender(1_000), FROM), event -> this.wakeUps.incrementAndGet(),
                this.clock);
    }

    /**
     * Makes settings with the given bounds and the rest as in the default rig.
     *
     * @param lease      the lease
     * @param tryTimeout the bound of one try
     * @param maxTries   the tries before a mail fails
     * @return the settings
     */
    @NotNull
    public static MailSettings settings(@NotNull final Duration lease, @NotNull final Duration tryTimeout,
                                        final int maxTries) {
        return new MailSettings(FROM, Duration.ofSeconds(15), lease, tryTimeout, maxTries, Duration.ofSeconds(10), 3,
                4, Duration.ofHours(1), Duration.ofDays(30), Duration.ofDays(1));
    }

    /**
     * Makes a delivery to the SMTP double with a client timeout of one second.
     *
     * @return the delivery
     */
    @NotNull
    public OutboxDelivery delivery() {
        return this.delivery(this.smtp.sender(1_000));
    }

    /**
     * Makes a delivery through a given mail sender.
     *
     * @param sender the sender
     * @return the delivery
     */
    @NotNull
    public OutboxDelivery delivery(@NotNull final JavaMailSender sender) {
        return this.delivery(sender, (mail, recipient) -> Optional.empty());
    }

    /**
     * Makes a delivery through a given mail sender that asks a guard before every mail.
     *
     * @param sender the sender
     * @param guard  the guard
     * @return the delivery
     */
    @NotNull
    public OutboxDelivery delivery(@NotNull final JavaMailSender sender, @NotNull final MailGuard guard) {
        final OutboxDelivery delivery = new OutboxDelivery(this.store, this.texts, new SmtpConnection(sender, FROM),
                this.settings, this.clock, guard);
        this.deliveries.add(delivery);
        return delivery;
    }

    /**
     * Empties the mail tables and resets the double.
     */
    public void clear() {
        this.jdbc.sql("DELETE FROM mail_digest_item").update();
        this.jdbc.sql("DELETE FROM mail_outbox").update();
        this.jdbc.sql("DELETE FROM mail_delivery_mode").update();
        this.smtp.reset();
    }

    /**
     * Counts outbox rows.
     *
     * @param where the condition, such as {@code status = 'SENT'}
     * @return the number of rows
     */
    public int count(@NotNull final String where) {
        return this.jdbc.sql("SELECT count(*) FROM mail_outbox WHERE " + where).query(Integer.class).single();
    }

    /**
     * Reads one column of one outbox row.
     *
     * @param id     the id of the mail
     * @param column the column
     * @return its value as text, {@code null} for SQL null
     */
    @Nullable
    public String column(@NotNull final UUID id, @NotNull final String column) {
        return this.jdbc.sql("SELECT " + column + "::text FROM mail_outbox WHERE id = :id").param("id", id)
                .query((row, number) -> row.getString(1)).list().getFirst();
    }

    /**
     * Closes the deliveries and the double.
     */
    @Override
    public void close() {
        for (final OutboxDelivery delivery : this.deliveries) {
            delivery.close();
        }
        this.smtp.close();
    }
}
