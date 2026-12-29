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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.platform.mail.Mail;
import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import de.splatgames.aether.proposals.server.platform.mail.MailSettings;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxDelivery.Outcome;
import de.splatgames.aether.proposals.server.testing.CrashingMailSender;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.SmtpDouble;
import de.splatgames.aether.proposals.server.testing.SmtpDouble.Letter;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks what becomes of a mail when the mail server behaves well, badly or not at all, when senders race, and when a
 * sender stops between the mail server's acceptance and the mark.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
@ExtendWith(OutputCaptureExtension.class)
class OutboxDeliveryTest {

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
    @DisplayName("a mail arrives once with both parts and stable headers, and is marked sent without its values")
    void arrives() {
        final UUID id = this.put("ada@example.org");

        assertThat(this.rig.delivery().deliverDue()).isEqualTo(1);

        final Letter letter = this.rig.smtp.next();
        assertThat(letter.from()).isEqualTo("proposals@house.example");
        assertThat(letter.to()).isEqualTo("ada@example.org");
        assertThat(letter.header("From")).isEqualTo("Proposals <proposals@house.example>");
        assertThat(letter.header("Message-ID")).isEqualTo("<" + id + "@house.example>");
        assertThat(letter.header("Auto-Submitted")).isEqualTo("auto-generated");
        assertThat(letter.header("Content-Language")).isEqualTo("de");
        assertThat(letter.header("Content-Type")).startsWith("multipart/alternative");
        assertThat(letter.subject()).isEqualTo("Hallo Ada");
        assertThat(letter.plain()).contains("012345", "https://proposals.example.org/confirm");
        assertThat(letter.html()).contains("012345", "href=\"https://proposals.example.org/confirm\"");
        assertThat(this.rig.column(id, "status")).isEqualTo("SENT");
        assertThat(this.rig.column(id, "contents")).isNull();
        assertThat(this.rig.column(id, "tries")).isEqualTo("1");
        assertThat(this.rig.column(id, "claim")).isNull();
        assertThat(this.rig.delivery().deliverDue()).isZero();
        assertThat(this.rig.smtp.received()).hasSize(1);
    }

    @Test
    @DisplayName("a mail is written with its cause: a rollback leaves neither, a commit both")
    void sameTransaction() {
        this.jdbc.sql("CREATE TABLE IF NOT EXISTS mail_test_cause (id uuid PRIMARY KEY)").update();
        final UUID undone = UUID.randomUUID();
        assertThatThrownBy(() -> this.transactions.executeWithoutResult(status -> {
            this.jdbc.sql("INSERT INTO mail_test_cause VALUES (:id)").param("id", undone).update();
            this.put("eve@example.org");
            throw new IllegalStateException("the cause failed");
        })).isInstanceOf(IllegalStateException.class);
        final UUID kept = UUID.randomUUID();
        this.transactions.executeWithoutResult(status -> {
            this.jdbc.sql("INSERT INTO mail_test_cause VALUES (:id)").param("id", kept).update();
            this.put("ada@example.org");
        });

        assertThat(this.rig.count("true")).isEqualTo(1);
        assertThat(this.jdbc.sql("SELECT count(*) FROM mail_test_cause WHERE id = :id").param("id", undone)
                .query(Integer.class).single()).isZero();
        this.rig.delivery().deliverDue();
        assertThat(this.rig.smtp.received()).extracting(Letter::to).containsExactly("ada@example.org");
    }

    @Test
    @DisplayName("with the mail server down, the mail waits 10 s, then 30 s, and is sent once it is back")
    void smtpDown() {
        final UUID id = this.put("ada@example.org");
        final Instant start = this.rig.clock.instant();
        final OutboxDelivery down = this.rig.delivery(this.closedPort());

        assertThat(down.deliverDue()).isEqualTo(1);
        assertThat(this.rig.column(id, "status")).isEqualTo("PENDING");
        assertThat(this.rig.column(id, "claim")).isNull();
        assertThat(this.nextTry(id)).isEqualTo(start.plusSeconds(10));
        assertThat(this.rig.column(id, "last_error")).isEqualTo("MailConnectException");
        assertThat(down.deliverDue()).as("not due before its time").isZero();

        this.rig.clock.advance(Duration.ofSeconds(10));
        assertThat(down.deliverDue()).isEqualTo(1);
        assertThat(this.nextTry(id)).isEqualTo(start.plusSeconds(10 + 30));

        this.rig.clock.advance(Duration.ofSeconds(30));
        assertThat(this.rig.delivery().deliverDue()).isEqualTo(1);
        assertThat(this.rig.column(id, "status")).isEqualTo("SENT");
        assertThat(this.rig.column(id, "tries")).isEqualTo("3");
        assertThat(this.rig.smtp.received()).hasSize(1);
    }

    @Test
    @DisplayName("after the last try a mail is marked failed and never tried again")
    void exhausted() {
        final UUID id = this.put("ada@example.org");
        final OutboxDelivery down = this.rig.delivery(this.closedPort());
        for (int round = 0; round < 4; round++) {
            assertThat(down.deliverDue()).isEqualTo(1);
            this.rig.clock.advance(Duration.ofMinutes(5));
        }

        assertThat(this.rig.column(id, "status")).isEqualTo("FAILED");
        assertThat(this.rig.column(id, "last_error")).isEqualTo("MailConnectException; gave up after 4 tries");
        assertThat(this.rig.column(id, "contents")).isNull();
        assertThat(down.deliverDue()).isZero();
        assertThat(this.rig.delivery().deliverDue()).isZero();
        assertThat(this.rig.smtp.received()).isEmpty();
    }

    @Test
    @DisplayName("a mail server that never answers costs one bounded try, and the mail waits for the next")
    void silentServerIsBounded() {
        final MailSettings tight = MailRig.settings(Duration.ofSeconds(2), Duration.ofMillis(300), 4);
        try (MailRig quick = new MailRig(this.jdbc, this.transactions, tight)) {
            quick.smtp.mood(SmtpDouble.Mood.SILENT);
            final UUID id = quick.outbox.enqueue(sample("ada@example.org").build()).id();
            final long started = System.nanoTime();

            // No client timeout: only the bound of the try ends it.
            assertThat(quick.delivery(quick.smtp.sender(0)).deliver(quick.store
                    .claim(quick.clock.instant(), tight.lease()).orElseThrow())).isEqualTo(Outcome.RETRY);

            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
            assertThat(quick.column(id, "last_error")).isEqualTo("timeout after PT0.3S");
            quick.smtp.mood(SmtpDouble.Mood.FRIENDLY);
            quick.clock.advance(Duration.ofSeconds(10));
            assertThat(quick.delivery().deliverDue()).isEqualTo(1);
            assertThat(quick.smtp.next().to()).isEqualTo("ada@example.org");
        }
    }

    @Test
    @DisplayName("a recipient refused for good fails at once, and the log names neither address nor value")
    void refusedForGood(@NotNull final CapturedOutput output) {
        this.rig.smtp.mood(SmtpDouble.Mood.KNOWS_NOBODY);
        final UUID id = this.put("nobody@example.org");

        assertThat(this.rig.delivery().deliverDue()).isEqualTo(1);
        this.rig.clock.advance(Duration.ofHours(1));
        this.rig.smtp.mood(SmtpDouble.Mood.FRIENDLY);
        assertThat(this.rig.delivery().deliverDue()).isZero();

        assertThat(this.rig.column(id, "status")).isEqualTo("FAILED");
        assertThat(this.rig.column(id, "tries")).isEqualTo("1");
        assertThat(this.rig.column(id, "last_error")).isEqualTo("SendFailedException 550");
        assertThat(output.getAll()).contains(id.toString()).doesNotContain("nobody@example.org", "012345");
    }

    @Test
    @DisplayName("content refused with 554 after DATA fails at once")
    void contentRefused() {
        this.rig.smtp.mood(SmtpDouble.Mood.REJECTS_CONTENT);
        final UUID id = this.put("ada@example.org");

        this.rig.delivery().deliverDue();

        assertThat(this.rig.column(id, "status")).isEqualTo("FAILED");
        assertThat(this.rig.column(id, "last_error")).endsWith(" 554");
    }

    @Test
    @DisplayName("in a batch with a busy and a refused recipient, the others are sent and each failure kept apart")
    void partialBatch() {
        final List<UUID> ids = new ArrayList<>();
        for (final String to : List.of("a@example.org", "later@example.org", "b@example.org", "gone@example.org",
                "c@example.org")) {
            ids.add(this.put(to));
        }
        this.rig.smtp.refuse("later@example.org", 451);
        this.rig.smtp.refuse("gone@example.org", 550);

        assertThat(this.rig.delivery().deliverDue()).isEqualTo(5);

        assertThat(this.rig.smtp.received()).extracting(Letter::to)
                .containsExactlyInAnyOrder("a@example.org", "b@example.org", "c@example.org");
        assertThat(this.rig.column(ids.get(1), "status")).isEqualTo("PENDING");
        assertThat(this.rig.column(ids.get(1), "last_error")).isEqualTo("SendFailedException 451");
        assertThat(this.rig.column(ids.get(3), "status")).isEqualTo("FAILED");
        assertThat(this.rig.count("status = 'SENT'")).isEqualTo(3);
    }

    @Test
    @DisplayName("a mail whose lifetime ends while the server is busy is marked failed and never sent")
    void expires() {
        this.rig.smtp.mood(SmtpDouble.Mood.BUSY);
        final UUID id = this.rig.outbox.enqueue(sample("ada@example.org").lifetime(Duration.ofSeconds(60)).build())
                .id();
        final OutboxDelivery delivery = this.rig.delivery();

        delivery.deliverDue();
        this.rig.clock.advance(Duration.ofSeconds(10));
        delivery.deliverDue();
        assertThat(this.rig.column(id, "status")).as("the second wait, 30 s, ends within the lifetime")
                .isEqualTo("PENDING");
        this.rig.clock.advance(Duration.ofSeconds(30));
        delivery.deliverDue();
        assertThat(this.rig.column(id, "status"))
                .as("the third wait, 90 s, would end after the lifetime").isEqualTo("FAILED");
        assertThat(this.rig.column(id, "last_error")).isEqualTo("expired: SendFailedException 451");

        final UUID other = this.rig.outbox.enqueue(sample("bob@example.org").lifetime(Duration.ofSeconds(60))
                .build()).id();
        this.rig.clock.advance(Duration.ofSeconds(61));
        this.rig.smtp.mood(SmtpDouble.Mood.FRIENDLY);
        assertThat(delivery.deliverDue()).as("an expired mail is not claimed").isZero();
        assertThat(this.rig.store.expire(this.rig.clock.instant())).isEqualTo(1);
        assertThat(this.rig.column(other, "last_error")).isEqualTo("expired: never tried");
        assertThat(this.rig.smtp.received()).isEmpty();
    }

    @Test
    @DisplayName("two senders racing over 40 mails send each exactly once")
    void racingSenders() throws Exception {
        final Set<String> expected = new TreeSet<>();
        for (int index = 0; index < 40; index++) {
            expected.add("p" + index + "@example.org");
            this.put("p" + index + "@example.org");
        }
        final OutboxDelivery first = this.rig.delivery();
        final OutboxDelivery second = this.rig.delivery();
        final CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            final Future<Integer> one = threads.submit(() -> {
                start.await();
                return first.deliverDue();
            });
            final Future<Integer> two = threads.submit(() -> {
                start.await();
                return second.deliverDue();
            });
            start.countDown();

            assertThat(one.get(20, TimeUnit.SECONDS) + two.get(20, TimeUnit.SECONDS)).isEqualTo(40);
        }

        final List<Letter> letters = this.rig.smtp.received();
        assertThat(letters).hasSize(40);
        assertThat(letters.stream().map(Letter::to).distinct().sorted().toList()).containsExactlyElementsOf(expected);
        assertThat(this.rig.count("status = 'SENT' AND tries = 1")).isEqualTo(40);
    }

    @Test
    @DisplayName("a sender that stops between acceptance and mark: the mail is sent again after the lease, same id")
    void crashBetweenSendAndMark() {
        final UUID id = this.put("ada@example.org");
        final OutboxDelivery crashing = this.rig.delivery(this.crashingAfterSend(new AtomicBoolean(true)));

        assertThatThrownBy(crashing::deliverDue).isInstanceOf(CrashingMailSender.SimulatedCrash.class);
        assertThat(this.rig.smtp.received()).hasSize(1);
        assertThat(this.rig.column(id, "status")).isEqualTo("PENDING");
        assertThat(this.rig.column(id, "claim")).isNotNull();

        final OutboxDelivery restarted = this.rig.delivery();
        this.rig.clock.advance(Duration.ofSeconds(4));
        assertThat(restarted.deliverDue()).as("the lease still holds").isZero();
        this.rig.clock.advance(Duration.ofSeconds(1));
        assertThat(restarted.deliverDue()).isEqualTo(1);

        final List<Letter> letters = this.rig.smtp.received();
        assertThat(letters).hasSize(2);
        assertThat(letters).extracting(letter -> letter.header("Message-ID"))
                .containsOnly("<" + id + "@house.example>");
        assertThat(this.rig.column(id, "status")).isEqualTo("SENT");
        assertThat(this.rig.column(id, "tries")).isEqualTo("2");
    }

    @Test
    @DisplayName("a connection lost after the data: the mail is tried again under the same Message-ID")
    void lostConnection() {
        this.rig.smtp.mood(SmtpDouble.Mood.BREAKING);
        final UUID id = this.put("ada@example.org");

        this.rig.delivery().deliverDue();
        assertThat(this.rig.column(id, "status")).isEqualTo("PENDING");
        this.rig.smtp.mood(SmtpDouble.Mood.FRIENDLY);
        this.rig.clock.advance(Duration.ofSeconds(10));
        this.rig.delivery().deliverDue();

        assertThat(this.rig.smtp.received()).extracting(letter -> letter.header("Message-ID"))
                .containsExactly("<" + id + "@house.example>", "<" + id + "@house.example>");
        assertThat(this.rig.column(id, "status")).isEqualTo("SENT");
    }

    @Test
    @DisplayName("a restart in the middle of a batch: the rest go at once, the mail in hand after the lease, none lost")
    void restartMidBatch() {
        for (int index = 0; index < 5; index++) {
            this.put("p" + index + "@example.org");
            this.rig.clock.advance(Duration.ofMillis(1));
        }
        final AtomicBoolean crash = new AtomicBoolean(false);
        final OutboxDelivery first = this.rig.delivery(this.crashingAfterSend(crash));
        final Instant now = this.rig.clock.instant();
        first.deliver(this.rig.store.claim(now, this.rig.settings.lease()).orElseThrow());
        first.deliver(this.rig.store.claim(now, this.rig.settings.lease()).orElseThrow());
        crash.set(true);
        assertThatThrownBy(first::deliverDue).isInstanceOf(CrashingMailSender.SimulatedCrash.class);
        first.close();

        final OutboxDelivery second = this.rig.delivery();
        assertThat(second.deliverDue()).isEqualTo(2);
        assertThat(this.rig.count("status = 'SENT'")).isEqualTo(4);
        this.rig.clock.advance(Duration.ofSeconds(5));
        assertThat(second.deliverDue()).isEqualTo(1);

        assertThat(this.rig.count("status = 'SENT'")).isEqualTo(5);
        final List<Letter> letters = this.rig.smtp.received();
        assertThat(letters).hasSize(6);
        assertThat(letters.stream().map(Letter::to).distinct()).hasSize(5);
        assertThat(letters.stream().map(letter -> letter.header("Message-ID")).distinct()).hasSize(5);
        assertThat(letters).filteredOn(letter -> letter.to().equals("p2@example.org")).hasSize(2);
    }

    @Test
    @DisplayName("a sender whose lease was taken over cannot mark the mail any more")
    void staleLease() {
        final UUID id = this.put("ada@example.org");
        final ClaimedMail stale = this.rig.store.claim(this.rig.clock.instant(), Duration.ofSeconds(5)).orElseThrow();
        this.rig.clock.advance(Duration.ofSeconds(5));
        final ClaimedMail fresh = this.rig.store.claim(this.rig.clock.instant(), Duration.ofSeconds(5)).orElseThrow();

        assertThat(fresh.id()).isEqualTo(id);
        assertThat(this.rig.store.markFailed(stale, this.rig.clock.instant(), "late")).isFalse();
        assertThat(this.rig.store.retry(stale, this.rig.clock.instant(), "late")).isFalse();
        assertThat(this.rig.store.markSent(stale, this.rig.clock.instant())).isFalse();
        assertThat(this.rig.column(id, "status")).isEqualTo("PENDING");
        assertThat(this.rig.delivery().deliver(fresh)).isEqualTo(Outcome.SENT);
        assertThat(this.rig.store.markSent(fresh, this.rig.clock.instant())).as("marked once only").isFalse();
    }

    @Test
    @DisplayName("a mail whose template went away is marked failed unsent")
    void templateGone() {
        final UUID id = UUID.randomUUID();
        final Instant now = this.rig.clock.instant();
        this.rig.store.insert(id, "ada@example.org", "en", "gone", MailCategory.TRANSACTIONAL, Map.of(), null, null,
                now, now.plusSeconds(60));

        this.rig.delivery().deliverDue();

        assertThat(this.rig.column(id, "status")).isEqualTo("FAILED");
        assertThat(this.rig.column(id, "last_error")).isEqualTo("cannot be written: IllegalArgumentException");
        assertThat(this.rig.smtp.received()).isEmpty();
    }

    @Test
    @DisplayName("transactional mails go before notifications that were due earlier")
    void transactionalFirst() {
        this.rig.outbox.enqueue(sample("note@example.org").category(MailCategory.NOTIFICATION).build());
        this.rig.clock.advance(Duration.ofSeconds(1));
        this.put("code@example.org");

        this.rig.delivery().deliverDue();

        assertThat(this.rig.smtp.received()).extracting(Letter::to)
                .containsExactly("code@example.org", "note@example.org");
    }

    @Test
    @DisplayName("thread, list and unsubscribe values become the headers mail programs use")
    void threadingHeaders() {
        this.rig.outbox.enqueue(sample("ada@example.org").thread("proposal-12").listId("project-xini")
                .value("unsubscribe", "https://proposals.example.org/unsubscribe/abc").build());

        this.rig.delivery().deliverDue();

        final Letter letter = this.rig.smtp.next();
        assertThat(letter.header("In-Reply-To")).isEqualTo("<proposal-12@house.example>");
        assertThat(letter.header("References")).isEqualTo("<proposal-12@house.example>");
        assertThat(letter.header("List-Id")).isEqualTo("<project-xini.house.example>");
        assertThat(letter.header("List-Unsubscribe")).isEqualTo("<https://proposals.example.org/unsubscribe/abc>");
        assertThat(letter.header("List-Unsubscribe-Post")).isEqualTo("List-Unsubscribe=One-Click");
    }

    /**
     * Enqueues the German sample mail.
     *
     * @param to the recipient
     * @return the id of the mail
     */
    @NotNull
    private UUID put(@NotNull final String to) {
        return this.rig.outbox.enqueue(sample(to).build()).id();
    }

    /**
     * Starts the German sample mail.
     *
     * @param to the recipient
     * @return the builder
     */
    @NotNull
    private static Mail.Builder sample(@NotNull final String to) {
        return Mail.builder(to, "sample").language("de").value("name", "Ada").value("code", "012345")
                .value("link", "https://proposals.example.org/confirm");
    }

    /**
     * Reads when a mail is due next.
     *
     * @param id the mail
     * @return its next try
     */
    @NotNull
    private Instant nextTry(@NotNull final UUID id) {
        return this.jdbc.sql("SELECT next_try_at FROM mail_outbox WHERE id = :id").param("id", id)
                .query(OffsetDateTime.class).single().toInstant();
    }

    /**
     * Makes a sender to a port nobody listens on.
     *
     * @return the sender
     */
    @NotNull
    private JavaMailSenderImpl closedPort() {
        final SmtpDouble gone = new SmtpDouble();
        final JavaMailSenderImpl sender = gone.sender(1_000);
        gone.close();
        return sender;
    }

    /**
     * Makes a sender that hands the mail to the double and then, while {@code crash} is set, throws as if the server
     * stopped right there.
     *
     * @param crash whether to throw after the send
     * @return the sender
     */
    @NotNull
    private JavaMailSenderImpl crashingAfterSend(@NotNull final AtomicBoolean crash) {
        return new CrashingMailSender(this.rig.smtp.sender(1_000), crash);
    }
}
