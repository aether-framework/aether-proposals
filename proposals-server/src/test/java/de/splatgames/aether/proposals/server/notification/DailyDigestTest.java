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
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The daily digest: one mail per person per day, whatever crashes, retries or runs side by side, and only of what the
 * person may still read.
 *
 * <p>The background runner may send a digest of the same person at any moment, so the tests count digests and mails
 * of the person on any day, never what one call returned.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DailyDigestTest {

    /**
     * The day the tests send digests for.
     */
    private static final LocalDate DAY = LocalDate.of(2030, 1, 15);

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * The account rows.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * The notification worker, drained after every change.
     */
    @Autowired
    private NotificationWorker worker;

    /**
     * The transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

    /**
     * The digests.
     */
    @Autowired
    private DailyDigests digests;

    /**
     * The rig.
     */
    private NotificationRig rig;

    /**
     * Creates the rig.
     */
    @BeforeEach
    void rig() {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
    }

    @Test
    @DisplayName("a digest rolled back by a crash is sent once on the retry, and never a second time that day")
    void crashAndRetry() throws IOException {
        final UUID reader = this.dailyReader("public", null);
        this.transactions.executeWithoutResult(status -> {
            this.digests.send(DAY);
            status.setRollbackOnly();
        });
        assertThat(this.digestRows(reader)).as("the crash left nothing").isZero();
        assertThat(this.rig.mails(this.rig.email(reader), "notification.digest")).isZero();
        assertThat(this.pending(reader)).as("the entries still wait").isEqualTo(2);

        this.digests.send(DAY);
        this.digests.send(DAY);
        assertThat(this.digestRows(reader)).isEqualTo(1);
        assertThat(this.rig.mails(this.rig.email(reader), "notification.digest")).isEqualTo(1);
        assertThat(this.rig.mails(this.rig.email(reader), "notification.post")).as("daily means no single mails")
                .isZero();
        assertThat(this.pending(reader)).isZero();
    }

    @Test
    @DisplayName("digest runs side by side send one mail")
    void concurrentRuns() throws Exception {
        final UUID reader = this.dailyReader("public", null);
        final ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            final CountDownLatch start = new CountDownLatch(1);
            final Callable<Integer> run = () -> {
                start.await();
                return this.digests.send(DAY);
            };
            final List<Future<Integer>> runs = List.of(pool.submit(run), pool.submit(run), pool.submit(run),
                    pool.submit(run));
            start.countDown();
            for (final Future<Integer> future : runs) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(this.digestRows(reader)).isEqualTo(1);
        assertThat(this.rig.mails(this.rig.email(reader), "notification.digest")).isEqualTo(1);
    }

    @Test
    @DisplayName("who lost read access before the digest gets no digest of that project")
    void lostAccessBeforeDigest() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.dailyReader("private", owner);
        final String project = this.database.sql("SELECT p.key FROM notification_subscription s JOIN project p "
                + "ON p.id = s.project_id WHERE s.person_id = ?").param(reader).query(String.class).single();
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders", List.of()));
        this.digests.send(DAY);
        assertThat(this.digestRows(reader)).isZero();
        assertThat(this.rig.mails(this.rig.email(reader), "notification.digest")).isZero();
    }

    @Test
    @DisplayName("a mention is mailed at once even with the daily digest, unless the person turned that off")
    void importantImmediately() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", reader, Map.of("email", "daily",
                "importantImmediately", true, "language", "en"));
        final int topic = this.rig.topic(project, owner, "Mentions");
        this.rig.post(project, topic, owner, "Hey @" + this.rig.username(reader) + " please");
        assertThat(this.rig.mails(this.rig.email(reader), "notification.mention")).isEqualTo(1);
        assertThat(this.pending(reader)).as("a mailed mention waits for no digest").isZero();

        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", reader, Map.of("email", "daily",
                "importantImmediately", false, "language", "en"));
        this.rig.post(project, topic, owner, "Again @" + this.rig.username(reader) + " please");
        assertThat(this.rig.mails(this.rig.email(reader), "notification.mention")).isEqualTo(1);
        assertThat(this.pending(reader)).isEqualTo(1);
    }

    @Test
    @DisplayName("a post mailed at once as a mention is not repeated in the digest")
    void mentionNotRepeated() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", reader, Map.of("email", "daily",
                "importantImmediately", true, "language", "en"));
        this.rig.watch(reader, project, "project", 0, "all");
        final int topic = this.rig.topic(project, owner, "Mixed");
        assertThat(this.pending(reader)).isEqualTo(1);
        this.rig.post(project, topic, owner, "Look @" + this.rig.username(reader));
        assertThat(this.rig.mails(this.rig.email(reader), "notification.mention")).isEqualTo(1);
        assertThat(this.pending(reader)).as("the mail covered the entry").isZero();
        this.digests.send(DAY);
        assertThat(this.rig.mails(this.rig.email(reader), "notification.digest")).isZero();
    }

    @Test
    @DisplayName("who switches from the daily digest to single mails gets what waited as one digest at once")
    void switchToImmediate() throws IOException {
        final UUID reader = this.dailyReader("public", null);
        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", reader, Map.of("email", "immediate",
                "importantImmediately", true, "language", "en"));
        this.digests.sendSwitched();
        assertThat(this.rig.mails(this.rig.email(reader), "notification.digest")).isEqualTo(1);
        assertThat(this.pending(reader)).isZero();
        this.digests.sendSwitched();
        assertThat(this.rig.mails(this.rig.email(reader), "notification.digest")).as("only once").isEqualTo(1);
    }

    @Test
    @DisplayName("a digest that keeps failing is given up after five tries and leaves nothing behind")
    void givesUp() throws IOException {
        final UUID reader = this.dailyReader("public", null);
        this.database.sql("CREATE FUNCTION digest_test_refuse() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "IF NEW.person_id = '" + reader + "' THEN RAISE EXCEPTION 'refused'; END IF; RETURN NEW; END $$")
                .update();
        try {
            this.database.sql("CREATE TRIGGER digest_test_refuse BEFORE INSERT ON notification_digest FOR EACH ROW "
                    + "EXECUTE FUNCTION digest_test_refuse()").update();
            for (int attempt = 1; attempt < 5; attempt++) {
                this.digests.send(DAY);
                assertThat(this.pending(reader)).as("try " + attempt).isEqualTo(2);
            }
            this.digests.send(DAY);
            assertThat(this.pending(reader)).as("given up").isZero();
            assertThat(this.database.sql("SELECT count(*) FROM notification_digest_failure WHERE person_id = ?")
                    .param(reader).query(Integer.class).single()).isZero();
        } finally {
            this.database.sql("DROP TRIGGER IF EXISTS digest_test_refuse ON notification_digest").update();
            this.database.sql("DROP FUNCTION IF EXISTS digest_test_refuse()").update();
        }
        this.digests.send(DAY.plusDays(1));
        assertThat(this.rig.mails(this.rig.email(reader), "notification.digest")).isZero();
    }

    /**
     * Makes a person on the daily digest who watches a new project with two new topics.
     *
     * @param visibility the project's visibility
     * @param givenOwner the project's owner, or {@code null} for a new person
     * @return the person
     * @throws IOException if a request fails
     */
    @NotNull
    private UUID dailyReader(@NotNull final String visibility, @Nullable
                             final UUID givenOwner) throws IOException {
        final UUID owner = givenOwner == null ? this.rig.person() : givenOwner;
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, visibility);
        if ("private".equals(visibility)) {
            this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders",
                    List.of(reader)));
        }
        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", reader, Map.of("email", "daily",
                "importantImmediately", false, "language", "en"));
        this.rig.watch(reader, project, "project", 0, "all");
        this.rig.topic(project, owner, "First");
        this.rig.topic(project, owner, "Second");
        assertThat(this.pending(reader)).isEqualTo(2);
        return reader;
    }

    /**
     * Counts a person's sent digests on any day.
     *
     * @param person the person
     * @return the count
     */
    private int digestRows(@NotNull final UUID person) {
        return this.database.sql("SELECT count(*) FROM notification_digest WHERE person_id = ?").param(person)
                .query(Integer.class).single();
    }

    /**
     * Counts a person's entries that wait for the digest.
     *
     * @param person the person
     * @return the count
     */
    private int pending(@NotNull final UUID person) {
        return this.database.sql("SELECT count(*) FROM notification_entry WHERE person_id = ? AND digest_pending")
                .param(person).query(Integer.class).single();
    }
}
