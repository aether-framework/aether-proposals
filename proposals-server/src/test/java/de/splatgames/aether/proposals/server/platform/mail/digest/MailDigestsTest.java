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

package de.splatgames.aether.proposals.server.platform.mail.digest;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.platform.mail.DeliveryMode;
import de.splatgames.aether.proposals.server.platform.mail.Enqueued;
import de.splatgames.aether.proposals.server.platform.mail.Mail;
import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.SmtpDouble.Letter;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks that notifications of recipients who chose a digest wait, and become exactly one digest mail each.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
@ExtendWith(OutputCaptureExtension.class)
class MailDigestsTest {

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

    @Test
    @DisplayName("notifications wait until the oldest is a day old, then go out as one German digest, oldest first")
    void foldsWhenDue() {
        this.rig.preferences.choose("Ada@Example.org", DeliveryMode.DIGEST);
        final Enqueued first = this.notice("ada@example.org", "Eins", "en");
        this.rig.clock.advance(Duration.ofHours(1));
        this.notice("ADA@example.org", "Zwei <b>", "de");

        assertThat(first.mode()).isEqualTo(DeliveryMode.DIGEST);
        assertThat(this.rig.count("true")).isZero();
        this.rig.clock.advance(Duration.ofHours(22));
        assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isZero();
        this.rig.clock.advance(Duration.ofHours(1));
        assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isEqualTo(1);
        assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isZero();

        assertThat(this.rig.delivery().deliverDue()).isEqualTo(1);
        final Letter letter = this.rig.smtp.next();
        assertThat(letter.to()).isEqualTo("ADA@example.org");
        assertThat(letter.subject()).isEqualTo("Deine Zusammenfassung von Aether Proposals");
        assertThat(letter.plain()).contains("- Hallo Eins\n- Hallo Zwei <b>\n");
        assertThat(letter.html()).contains("Hallo Zwei &lt;b&gt;");
        assertThat(this.jdbc.sql(
                "SELECT count(*) FROM mail_digest_item WHERE digest_id IS NULL OR contents IS NOT NULL")
                .query(Integer.class).single()).isZero();
        assertThat(this.rig.wakeUps.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("transactional mails and recipients without a digest are not held")
    void notHeld() {
        this.rig.preferences.choose("ada@example.org", DeliveryMode.DIGEST);

        assertThat(this.rig.outbox.enqueue(Mail.builder("ada@example.org", "sample").value("name", "A").build())
                .mode()).isEqualTo(DeliveryMode.IMMEDIATE);
        assertThat(this.notice("bob@example.org", "B", "en").mode()).isEqualTo(DeliveryMode.IMMEDIATE);
        this.rig.preferences.choose("ada@example.org", DeliveryMode.IMMEDIATE);
        assertThat(this.notice("ada@example.org", "C", "en").mode()).isEqualTo(DeliveryMode.IMMEDIATE);
        assertThat(this.rig.count("true")).isEqualTo(3);
        assertThat(this.rig.preferences.mode("carol@example.org")).isEqualTo(DeliveryMode.IMMEDIATE);
    }

    @Test
    @DisplayName("a notification held in a transaction that rolls back leaves no item")
    void rollback() {
        this.rig.preferences.choose("ada@example.org", DeliveryMode.DIGEST);
        this.transactions.executeWithoutResult(status -> {
            this.notice("ada@example.org", "Gone", "en");
            status.setRollbackOnly();
        });

        assertThat(this.jdbc.sql("SELECT count(*) FROM mail_digest_item").query(Integer.class).single()).isZero();
    }

    @Test
    @DisplayName("two servers folding at once put every item into exactly one digest")
    void racingFolds() throws Exception {
        for (int person = 0; person < 6; person++) {
            this.rig.preferences.choose("p" + person + "@example.org", DeliveryMode.DIGEST);
            for (int note = 0; note < 4; note++) {
                this.notice("p" + person + "@example.org", "n" + note, "en");
            }
        }
        this.rig.clock.advance(Duration.ofDays(1));
        final CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            final List<Future<Integer>> folds = List.of(
                    threads.submit(() -> {
                        start.await();
                        return this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1));
                    }),
                    threads.submit(() -> {
                        start.await();
                        return this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1));
                    }));
            start.countDown();

            assertThat(folds.get(0).get(20, TimeUnit.SECONDS) + folds.get(1).get(20, TimeUnit.SECONDS))
                    .isEqualTo(6);
        }

        assertThat(this.rig.count("template = 'digest'")).isEqualTo(6);
        assertThat(this.jdbc.sql("SELECT count(*) FROM mail_digest_item WHERE digest_id IS NULL")
                .query(Integer.class).single()).isZero();
        assertThat(this.jdbc.sql("""
                SELECT count(*) FROM mail_digest_item i JOIN mail_outbox o ON o.id = i.digest_id
                WHERE lower(o.recipient) = i.recipient_key""").query(Integer.class).single()).isEqualTo(24);
    }

    @Test
    @DisplayName("a server folding while another is at a recipient's digest leaves that recipient to it")
    void foldingBesideAnother() throws Exception {
        this.hold("ada@example.org", "first", this.rig.clock.instant().plus(Duration.ofDays(3)));
        this.rig.clock.advance(Duration.ofDays(1));
        final CountDownLatch writing = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        // Announces the mail from inside its transaction, so the first server stays in the middle of its fold.
        final MailDigests slow = new MailDigests(this.jdbc, this.rig.store, this.rig.texts, this.transactions,
                event -> {
                    writing.countDown();
                    await(finish);
                });
        try (ExecutorService threads = Executors.newSingleThreadExecutor()) {
            final Future<Integer> first = threads.submit(
                    () -> slow.foldDue(this.rig.clock.instant(), Duration.ofDays(1)));
            await(writing);
            try {
                this.hold("ada@example.org", "second", this.rig.clock.instant().plus(Duration.ofDays(3)));

                assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isZero();
            } finally {
                finish.countDown();
            }
            assertThat(first.get(20, TimeUnit.SECONDS)).isEqualTo(1);
        }

        assertThat(this.rig.count("template = 'digest'")).isEqualTo(1);
        assertThat(this.jdbc.sql("SELECT count(*) FROM mail_digest_item WHERE digest_id IS NULL")
                .query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("a recipient another server has just folded gets no second digest for what arrived since")
    void foldedMeanwhile() {
        this.hold("ada@example.org", "first", this.rig.clock.instant().plus(Duration.ofDays(3)));
        this.rig.clock.advance(Duration.ofDays(1));
        // The other server folds after this one has listed who is due and before it takes the recipient.
        final TransactionOperations overtaken = new Preceded(() -> {
            assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isEqualTo(1);
            this.hold("ada@example.org", "second", this.rig.clock.instant().plus(Duration.ofDays(3)));
        }, this.transactions);
        final MailDigests late = new MailDigests(this.jdbc, this.rig.store, this.rig.texts, overtaken, event -> {
        });

        assertThat(late.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isZero();

        assertThat(this.rig.count("template = 'digest'")).isEqualTo(1);
    }

    @Test
    @DisplayName("an item whose template went away is listed by its template name")
    void goneTemplate() {
        this.rig.digests.hold("ada@example.org", "en", "gone", Map.of(), this.rig.clock.instant(),
                this.rig.clock.instant().plus(Duration.ofDays(3)));
        this.rig.clock.advance(Duration.ofDays(1));

        this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1));
        this.rig.delivery().deliverDue();

        assertThat(this.rig.smtp.next().plain()).contains("- gone\n");
    }

    @Test
    @DisplayName("an item keeps the lifetime of its mail: once it is over the item is left out and deleted, and the "
            + "digest lives as long as its longest-lived item")
    void lifetimes() {
        final Instant start = this.rig.clock.instant();
        final UUID shortLived = this.hold("ada@example.org", "short", start.plus(Duration.ofHours(2)));
        final UUID kept = this.hold("ada@example.org", "kept", start.plus(Duration.ofDays(2)));
        this.hold("ada@example.org", "longest", start.plus(Duration.ofDays(3)));
        this.hold("bob@example.org", "gone too", start.plus(Duration.ofHours(1)));
        this.rig.clock.advance(Duration.ofDays(1));

        assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isEqualTo(1);

        assertThat(this.jdbc.sql("SELECT count(*) FROM mail_digest_item WHERE id = :id").param("id", shortLived)
                .query(Integer.class).single()).isZero();
        assertThat(this.jdbc.sql("SELECT count(*) FROM mail_digest_item WHERE recipient_key = 'bob@example.org'")
                .query(Integer.class).single()).isZero();
        final UUID digest = this.jdbc.sql("SELECT digest_id FROM mail_digest_item WHERE id = :id").param("id", kept)
                .query(UUID.class).single();
        assertThat(this.jdbc.sql("SELECT expires_at FROM mail_outbox WHERE id = :id").param("id", digest)
                .query(OffsetDateTime.class).single().toInstant()).isEqualTo(start.plus(Duration.ofDays(3)));
        this.rig.delivery().deliverDue();
        assertThat(this.rig.smtp.next().plain()).contains("kept").contains("longest").doesNotContain("short");
    }

    @Test
    @DisplayName("a recipient whose digest fails to write does not hold up the others, and is written next round")
    void oneFailureDoesNotStopTheOthers() {
        this.hold("ada@example.org", "for ada", this.rig.clock.instant().plus(Duration.ofDays(3)));
        this.hold("bob@example.org", "for bob", this.rig.clock.instant().plus(Duration.ofDays(3)));
        this.rig.clock.advance(Duration.ofDays(1));
        final FailingFirst failingFirst = new FailingFirst(this.transactions);
        final MailDigests digests = new MailDigests(this.jdbc, this.rig.store, this.rig.texts, failingFirst,
                event -> { });

        assertThat(digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isEqualTo(1);
        assertThat(failingFirst.calls.get()).isEqualTo(2);
        assertThat(this.rig.count("template = 'digest'")).isEqualTo(1);
        assertThat(digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isEqualTo(1);
        assertThat(this.rig.count("template = 'digest'")).isEqualTo(2);
    }

    @Test
    @DisplayName("an item that does not open with the keys is left out and keeps waiting untouched, logged once")
    void unreadableItemsWait(@NotNull final CapturedOutput output) {
        final Instant later = this.rig.clock.instant().plus(Duration.ofDays(3));
        final UUID unreadable = this.hold("ada@example.org", "secret", later);
        final UUID other = this.hold("bob@example.org", "other", later);
        final byte[] foreign = new byte[64];
        foreign[0] = 7;
        this.jdbc.sql("UPDATE mail_digest_item SET contents = :contents WHERE id IN (:ids)")
                .param("contents", foreign).param("ids", List.of(unreadable, other)).update();
        this.hold("ada@example.org", "readable", this.rig.clock.instant().plus(Duration.ofDays(3)));
        this.rig.clock.advance(Duration.ofDays(1));

        assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isEqualTo(1);
        assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isZero();

        for (final UUID id : List.of(unreadable, other)) {
            assertThat(this.jdbc.sql("SELECT digest_id IS NULL AND contents = :contents FROM mail_digest_item "
                    + "WHERE id = :id").param("contents", foreign).param("id", id).query(Boolean.class).single())
                    .isTrue();
        }
        this.rig.delivery().deliverDue();
        assertThat(this.rig.smtp.next().plain()).contains("readable").doesNotContain("secret");
        final String log = output.getAll();
        assertThat(log.split("Notifications waiting for a digest do not open", -1)).hasSize(2);
    }

    /**
     * Holds a sample notification for a digest.
     *
     * @param to        the recipient
     * @param name      the name in its subject
     * @param expiresAt the end of its lifetime
     * @return the id of the item
     */
    @NotNull
    private UUID hold(@NotNull final String to, @NotNull final String name, @NotNull final Instant expiresAt) {
        return this.rig.digests.hold(to, "en", "sample", Map.of("name", name), this.rig.clock.instant(), expiresAt);
    }

    /**
     * Waits for another thread, for at most twenty seconds.
     *
     * @param latch what it counts down
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Enqueues a sample notification.
     *
     * @param to       the recipient
     * @param name     the name in its subject
     * @param language its language
     * @return what the outbox did
     */
    @NotNull
    private Enqueued notice(@NotNull final String to, @NotNull final String name, @NotNull final String language) {
        return this.rig.outbox.enqueue(Mail.builder(to, "sample").language(language).value("name", name)
                .category(MailCategory.NOTIFICATION).lifetime(Duration.ofDays(3)).build());
    }

    /**
     * Lets something else happen before each transaction, then runs it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Preceded implements TransactionOperations {

        /**
         * What happens first.
         */
        @NotNull
        private final Runnable first;

        /**
         * Where the transaction then runs.
         */
        @NotNull
        private final TransactionOperations transactions;

        /**
         * Wraps transactions.
         *
         * @param first        what happens before each
         * @param transactions where each runs
         */
        private Preceded(@NotNull final Runnable first, @NotNull final TransactionOperations transactions) {
            this.first = first;
            this.transactions = transactions;
        }

        /**
         * Does what happens first, then runs the work in a transaction.
         *
         * @param action the work
         * @param <T>    what it returns
         * @return what it returned
         */
        @Override
        public <T> @Nullable T execute(@NotNull final TransactionCallback<T> action) {
            this.first.run();
            return this.transactions.execute(action);
        }
    }

    /**
     * Fails the first transaction, as a database that is away for a moment does, then runs each in the shared server.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingFirst implements TransactionOperations {

        /**
         * How many transactions were asked for.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Runs the transactions after the first.
         */
        @NotNull
        private final TransactionOperations real;

        /**
         * Creates the wrapper.
         *
         * @param real runs the transactions after the first
         */
        FailingFirst(@NotNull final TransactionOperations real) {
            this.real = real;
        }

        /**
         * Fails the first call, then runs the work in a real transaction.
         *
         * @param action the work
         * @param <T>    its result
         * @return its result
         * @throws CannotCreateTransactionException on the first call
         */
        @Override
        public <T> @Nullable T execute(@NotNull final TransactionCallback<T> action) {
            if (this.calls.getAndIncrement() == 0) {
                throw new CannotCreateTransactionException("the database is away for a moment");
            }
            return this.real.execute(action);
        }
    }
}
