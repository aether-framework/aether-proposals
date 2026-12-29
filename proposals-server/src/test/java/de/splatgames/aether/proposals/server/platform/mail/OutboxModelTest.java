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

import de.splatgames.aether.proposals.server.platform.mail.delivery.ClaimedMail;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxDelivery;
import de.splatgames.aether.proposals.server.testing.CrashingMailSender;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.SmtpDouble.Letter;
import de.splatgames.aether.proposals.server.testing.SmtpDouble;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Drives the outbox through seeded random sequences of enqueues, rollbacks, mail server moods (refusals, delays,
 * silence, refusals of the server's own setup), two senders one after the other and at the same time, crashes between
 * send and mark, and time, and checks after every step that no mail is lost, invented or sent more often than a crash
 * explains, and that a mail is failed only for a reason the server gave: a refusal for good, every try refused for
 * now, or its lifetime.
 *
 * <p>A failure names the seed and the step; {@code -Dproposals.mail.seeds=N} runs more seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class OutboxModelTest {

    /**
     * The steps of one sequence.
     */
    private static final int STEPS = 60;

    /**
     * The code in every mail, which must never stand readable in the database.
     */
    @NotNull
    private static final String SECRET = "4711-0815";

    /**
     * The moods a sequence may set for a while. The server's silence is left out here, since it costs a timeout per
     * try; a step of its own sends one mail into it with a short timeout.
     */
    @NotNull
    private static final List<SmtpDouble.Mood> MOODS = List.of(SmtpDouble.Mood.FRIENDLY, SmtpDouble.Mood.BUSY,
            SmtpDouble.Mood.KNOWS_NOBODY, SmtpDouble.Mood.REJECTS_CONTENT, SmtpDouble.Mood.BREAKING,
            SmtpDouble.Mood.REFUSES_SENDER, SmtpDouble.Mood.WANTS_SIGN_IN, SmtpDouble.Mood.DENIES_RELAY);

    /**
     * The moods that refuse the one recipient or the content for good.
     */
    @NotNull
    private static final Set<SmtpDouble.Mood> FOR_GOOD = EnumSet.of(SmtpDouble.Mood.KNOWS_NOBODY,
            SmtpDouble.Mood.REJECTS_CONTENT);

    /**
     * The moods that refuse the server's own setup, which pauses the sending instead of counting a try.
     */
    @NotNull
    private static final Set<SmtpDouble.Mood> PAUSING = EnumSet.of(SmtpDouble.Mood.REFUSES_SENDER,
            SmtpDouble.Mood.WANTS_SIGN_IN, SmtpDouble.Mood.DENIES_RELAY);

    /**
     * The client timeout of the sender that meets the silent server, short so the step stays cheap.
     */
    private static final int SILENT_TIMEOUT_MILLIS = 60;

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
     * The outbox, mail server and clock of each sequence.
     */
    private MailRig rig;

    @BeforeEach
    void build() {
        this.rig = new MailRig(this.jdbc, this.transactions);
    }

    @AfterEach
    void close() {
        this.rig.close();
    }

    @Test
    @DisplayName("seeded: no mail is lost or invented, and a mail is confirmed twice only after a crash")
    void invariants() {
        final int seeds = Integer.getInteger("proposals.mail.seeds", 8);
        for (long seed = 1; seed <= seeds; seed++) {
            this.rig.clear();
            this.run(seed);
        }
    }

    /**
     * Runs one sequence.
     *
     * @param seed the seed
     */
    private void run(final long seed) {
        final Random random = new Random(seed);
        final Oracle oracle = new Oracle();
        final OutboxDelivery first = this.rig.delivery();
        final OutboxDelivery second = this.rig.delivery();
        final OutboxDelivery crashing = this.rig.delivery(new CrashingMailSender(this.rig.smtp.sender(1_000),
                new AtomicBoolean(true)));
        final OutboxDelivery impatient = this.rig.delivery(this.rig.smtp.sender(SILENT_TIMEOUT_MILLIS));
        final int silentStep = random.nextInt(STEPS);
        int counter = 0;
        try (ExecutorService pair = Executors.newFixedThreadPool(2)) {
            for (int step = 0; step < STEPS; step++) {
                final String where = "seed " + seed + ", step " + step;
                final int action = step == silentStep ? -1 : random.nextInt(12);
                switch (action) {
                    case -1 -> this.delivered(where, oracle, SmtpDouble.Mood.SILENT, () -> {
                        this.rig.smtp.mood(SmtpDouble.Mood.SILENT);
                        try {
                            this.rig.store.claim(this.rig.clock.instant(), this.rig.settings.lease())
                                    .ifPresent(impatient::deliver);
                        } finally {
                            this.rig.smtp.mood(oracle.mood);
                        }
                    });
                    case 0, 1, 2 -> {
                        final String to = "m" + counter++ + "@example.org";
                        oracle.committed.put(to, this.rig.outbox.enqueue(mail(to)).id());
                    }
                    case 3 -> {
                        final String to = "undone" + counter++ + "@example.org";
                        this.transactions.executeWithoutResult(status -> {
                            this.rig.outbox.enqueue(mail(to));
                            status.setRollbackOnly();
                        });
                    }
                    case 4 -> {
                        oracle.mood = random.nextInt(4) == 0
                                ? MOODS.get(random.nextInt(MOODS.size())) : SmtpDouble.Mood.FRIENDLY;
                        this.rig.smtp.mood(oracle.mood);
                    }
                    case 5 -> this.delivered(where, oracle, oracle.mood, first::deliverDue);
                    case 6 -> this.delivered(where, oracle, oracle.mood, second::deliverDue);
                    case 7 -> this.delivered(where, oracle, oracle.mood, () -> {
                        final Optional<ClaimedMail> claimed = this.rig.store.claim(this.rig.clock.instant(),
                                this.rig.settings.lease());
                        claimed.ifPresent(mail -> {
                            try {
                                crashing.deliver(mail);
                            } catch (final CrashingMailSender.SimulatedCrash crash) {
                                oracle.crashes.merge(mail.id(), 1, Integer::sum);
                            }
                        });
                    });
                    case 8 -> this.delivered(where, oracle, oracle.mood, () -> together(pair, first, second));
                    case 9 -> this.rig.clock.advance(Duration.ofSeconds(1 + random.nextInt(40)));
                    default -> this.rig.store.expire(this.rig.clock.instant());
                }
                this.check(where, oracle);
            }
        }
        // Liveness: with a friendly server and time, every mail ends sent or failed.
        oracle.mood = SmtpDouble.Mood.FRIENDLY;
        this.rig.smtp.mood(oracle.mood);
        for (int round = 0; round < 60 && this.rig.count("status = 'PENDING'") > 0; round++) {
            this.rig.clock.advance(Duration.ofMinutes(5));
            this.delivered("seed " + seed + ", end", oracle, oracle.mood, first::deliverDue);
            this.rig.store.expire(this.rig.clock.instant());
        }
        this.check("seed " + seed + ", end", oracle);
        assertThat(this.rig.count("status = 'PENDING'")).as("seed " + seed + ": a mail never finished").isZero();
    }

    /**
     * Runs both senders at the same time and waits for both.
     *
     * @param pair   the two threads
     * @param first  one sender
     * @param second the other
     */
    private static void together(@NotNull final ExecutorService pair, @NotNull final OutboxDelivery first,
                                 @NotNull final OutboxDelivery second) {
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<Integer>> runs = List.of(
                pair.submit(() -> {
                    start.await();
                    return first.deliverDue();
                }),
                pair.submit(() -> {
                    start.await();
                    return second.deliverDue();
                }));
        start.countDown();
        for (final Future<Integer> run : runs) {
            try {
                run.get(20, TimeUnit.SECONDS);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            } catch (final ExecutionException | TimeoutException exception) {
                throw new IllegalStateException(exception);
            }
        }
    }

    /**
     * Runs a step that sends, and tells the oracle what the server did to each mail tried in it.
     *
     * @param where  seed and step, for the message
     * @param oracle what the server did to each mail so far
     * @param mood   the mood of the server during the step
     * @param step   the step
     */
    private void delivered(@NotNull final String where, @NotNull final Oracle oracle,
                           @NotNull final SmtpDouble.Mood mood, @NotNull final Runnable step) {
        final Map<UUID, Integer> before = this.tries();
        step.run();
        final Map<UUID, Integer> after = this.tries();
        for (final Row row : this.rows()) {
            final int tried = after.getOrDefault(row.id(), 0) - before.getOrDefault(row.id(), 0);
            if (PAUSING.contains(mood)) {
                assertThat(tried).as(where + ": a refusal of the server's own setup counted a try of " + row)
                        .isLessThanOrEqualTo(0);
            }
            if (tried <= 0) {
                continue;
            }
            if (FOR_GOOD.contains(mood) && "FAILED".equals(row.status()) && !expired(row)) {
                oracle.refused.add(row.id());
            } else {
                oracle.temporary.merge(row.id(), tried, Integer::sum);
            }
        }
    }

    /**
     * Checks the invariants.
     *
     * @param where  seed and step, for the message
     * @param oracle what the server did to each mail so far
     */
    private void check(@NotNull final String where, @NotNull final Oracle oracle) {
        final List<Row> rows = this.rows();
        assertThat(rows).as(where + ": exactly the committed mails are stored").hasSize(oracle.committed.size());
        final Map<UUID, Integer> confirmed = new HashMap<>();
        for (final Letter letter : this.rig.smtp.received()) {
            assertThat(oracle.committed).as(where + ": only committed mails reach the server")
                    .containsKey(letter.to());
            final UUID id = oracle.committed.get(letter.to());
            assertThat(letter.header("Message-ID")).as(where).isEqualTo("<" + id + "@house.example>");
            if (letter.answered()) {
                confirmed.merge(id, 1, Integer::sum);
            }
        }
        final Instant now = this.rig.clock.instant();
        for (final Row row : rows) {
            assertThat(oracle.committed.get(row.recipient())).as(where).isEqualTo(row.id());
            final int times = confirmed.getOrDefault(row.id(), 0);
            assertThat(times).as(where + ": " + row + " confirmed more often than crashes explain")
                    .isLessThanOrEqualTo(1 + oracle.crashes.getOrDefault(row.id(), 0));
            assertThat(row.tries()).as(where + ": " + row).isLessThanOrEqualTo(this.rig.settings.maxTries());
            switch (row.status()) {
                case "SENT" -> {
                    assertThat(times).as(where + ": " + row + " marked sent without arriving").isPositive();
                    assertThat(row.contents()).as(where + ": values kept after sending").isNull();
                }
                case "FAILED" -> {
                    assertThat(row.lastError()).as(where + ": " + row).isNotNull();
                    assertThat(row.contents()).as(where + ": values kept after failing").isNull();
                    final int temporary = oracle.temporary.getOrDefault(row.id(), 0);
                    final boolean refused = oracle.refused.contains(row.id());
                    final boolean exhausted = temporary >= this.rig.settings.maxTries();
                    final boolean outlived = expired(row) && (!row.expiresAt().isAfter(now) || temporary > 0);
                    assertThat(refused || exhausted || outlived)
                            .as(where + ": " + row + " failed without a refusal for good, " + temporary
                                    + " tries refused for now, and within its lifetime")
                            .isTrue();
                }
                default -> assertThat(row.contents()).as(where + ": waiting values readable in the database")
                        .isNotNull().doesNotContain(SECRET).doesNotContain("\"name\"");
            }
        }
    }

    /**
     * Tells whether a row was failed for its lifetime.
     *
     * @param row the row
     * @return {@code true} if its last error says it expired
     */
    private static boolean expired(@NotNull final Row row) {
        return row.lastError() != null && row.lastError().startsWith("expired");
    }

    /**
     * Reads the tries of every row.
     *
     * @return the tries by id
     */
    @NotNull
    private Map<UUID, Integer> tries() {
        final Map<UUID, Integer> tries = new HashMap<>();
        for (final Row row : this.rows()) {
            tries.put(row.id(), row.tries());
        }
        return tries;
    }

    /**
     * Reads every outbox row.
     *
     * @return the rows
     */
    @NotNull
    private List<Row> rows() {
        return this.jdbc.sql("""
                        SELECT id, recipient, status, tries, contents, last_error, expires_at FROM mail_outbox""")
                .query((row, number) -> new Row(row.getObject("id", UUID.class), row.getString("recipient"),
                        row.getString("status"), row.getInt("tries"), latin(row.getBytes("contents")),
                        row.getString("last_error"), row.getObject("expires_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    /**
     * Reads stored bytes as Latin-1 text, one character per byte, so any readable text among them can be searched.
     *
     * @param bytes the bytes, {@code null} for none
     * @return the text, {@code null} for none
     */
    @Nullable
    private static String latin(@Nullable final byte @Nullable [] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.ISO_8859_1);
    }

    /**
     * Makes the mail of a recipient.
     *
     * @param to the recipient
     * @return the mail
     */
    @NotNull
    private static Mail mail(@NotNull final String to) {
        return Mail.builder(to, "sample").value("name", "N").value("code", SECRET).build();
    }

    /**
     * One outbox row as the invariants see it.
     *
     * @param id        the id
     * @param recipient the recipient
     * @param status    the status
     * @param tries     the tries
     * @param contents  the encrypted values as Latin-1 text, so every byte is one character; {@code null} once
     *                  deleted
     * @param lastError the last error, {@code null} for none
     * @param expiresAt the end of its lifetime
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@NotNull UUID id, @NotNull String recipient, @NotNull String status, int tries,
                       @Nullable String contents, @Nullable String lastError, @NotNull Instant expiresAt) {
    }

    /**
     * What the model knows of one sequence: the committed mails, and what the server did to each.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Oracle {

        /**
         * The committed mails by recipient.
         */
        @NotNull
        private final Map<String, UUID> committed = new HashMap<>();

        /**
         * How often each mail was in a crash between send and mark.
         */
        @NotNull
        private final Map<UUID, Integer> crashes = new HashMap<>();

        /**
         * The mails the server refused for good.
         */
        @NotNull
        private final Set<UUID> refused = new HashSet<>();

        /**
         * How many tries of each mail ended without a refusal for good: refused for now, broken, silent or crashed.
         */
        @NotNull
        private final Map<UUID, Integer> temporary = new HashMap<>();

        /**
         * The mood the server is in between steps.
         */
        @NotNull
        private SmtpDouble.Mood mood = SmtpDouble.Mood.FRIENDLY;

        /**
         * Creates an empty model.
         */
        Oracle() {
        }
    }
}
