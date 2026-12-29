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
import de.splatgames.aether.proposals.server.platform.mail.MailGuard;
import de.splatgames.aether.proposals.server.platform.mail.delivery.ClaimedMail;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxDelivery;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/**
 * The way from a discussion event to inbox entries and mails: the journal and its worker, the check at send time and
 * the rules for mentions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class NotificationDeliveryTest {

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
     * The transactions.
     */
    @Autowired
    private TransactionOperations transactions;

    /**
     * The notification worker.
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
     * The rig.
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
     * The end of the usernames of the crowd a test made, or {@code null}; the crowd is removed after the test.
     */
    @Nullable
    private String crowd;

    /**
     * Closes the mail rig, removes a failing trigger or a crowd a test left behind and makes sure the worker runs.
     */
    @AfterEach
    void close() {
        this.database.sql("DROP TRIGGER IF EXISTS delivery_test_refuse ON notification_entry").update();
        this.database.sql("DROP FUNCTION IF EXISTS delivery_test_refuse()").update();
        this.worker.start();
        this.mail.close();
        if (this.crowd != null) {
            this.remove(this.crowd);
        }
    }

    @Test
    @DisplayName("a queued notification mail is canceled at send time when access ended, the post was hidden, the "
            + "person unsubscribed or the address changed, and only then")
    void checkedAtSendTime() throws IOException {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "private");
        final UUID decider = this.reader(owner, project);
        this.rig.topic(project, owner, "Still fine");
        assertThat(this.deliverAll()).as("nothing changed").containsOnly(OutboxDelivery.Outcome.SENT);
        assertThat(this.mail.smtp.received()).hasSize(1);
        this.mail.clear();

        this.rig.topic(project, owner, "Access ends");
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders", List.of()));
        this.expectCanceled("the project may no longer be read");
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders",
                List.of(decider)));

        final int hidden = this.rig.topic(project, owner, "Hidden");
        this.rig.expect(200, "POST", "/api/v1/projects/" + project + "/discussions/" + hidden + "/posts/1/hide", owner,
                Map.of("reason", "Off topic."));
        this.expectCanceled("the post was hidden");

        this.rig.topic(project, owner, "Address changes");
        this.database.sql("UPDATE account SET email = ? WHERE id = ?").params(List.of("moved-" + decider
                + "@example.org", decider)).update();
        this.expectCanceled("the address changed");

        this.rig.topic(project, owner, "Unsubscribed");
        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", decider, Map.of("email", "off",
                "importantImmediately", true, "language", "en"));
        this.expectCanceled("notification mails were turned off");
    }

    @Test
    @DisplayName("a recipient whose delivery fails never holds up the others and is delivered exactly once later, "
            + "with a count that a failed try left untouched")
    void failingRecipient() throws IOException {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final UUID good = this.rig.person();
        final UUID bad = this.rig.person();
        this.rig.watch(good, project, "project", 0, "all");
        this.rig.watch(bad, project, "project", 0, "all");
        this.database.sql("CREATE FUNCTION delivery_test_refuse() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "IF NEW.person_id = '" + bad + "' THEN RAISE EXCEPTION 'refused'; END IF; RETURN NEW; END $$")
                .update();
        this.database.sql("CREATE TRIGGER delivery_test_refuse BEFORE INSERT OR UPDATE ON notification_entry "
                + "FOR EACH ROW EXECUTE FUNCTION delivery_test_refuse()").update();

        final int topic = this.rig.topic(project, owner, "Partly delivered");
        assertThat(this.rig.unread(good)).isEqualTo(1);
        assertThat(this.rig.inbox(bad)).isEmpty();
        assertThat(this.counted(bad)).as("the failed try counted nothing").isZero();
        final Map<String, Object> waiting = this.database.sql("SELECT attempts, last_error FROM notification_delivery "
                + "WHERE person_id = ?").param(bad).query().singleRow();
        assertThat(waiting.get("attempts")).isEqualTo(1);
        assertThat((String) waiting.get("last_error")).isNotBlank();

        this.database.sql("DROP TRIGGER delivery_test_refuse ON notification_entry").update();
        this.makeDue();
        this.rig.drain();
        this.makeDue();
        this.rig.drain();
        assertThat(this.rig.unread(bad)).isEqualTo(1);
        assertThat(this.counted(bad)).isEqualTo(1);
        assertThat(this.rig.inbox(bad).get(0).path("discussion").asInt()).isEqualTo(topic);
        assertThat(this.rig.unread(good)).as("the good recipient got it once").isEqualTo(1);
        assertThat(this.database.sql("SELECT count(*) FROM notification_delivery WHERE person_id IN (?, ?)")
                .params(List.of(good, bad)).query(Integer.class).single()).isZero();
    }

    @Test
    @DisplayName("an event committed while the worker is down is delivered exactly once after it starts again")
    void survivesRestart() throws IOException {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final UUID reader = this.rig.person();
        this.rig.watch(reader, project, "project", 0, "all");
        this.worker.stop();
        final int topic = this.rig.topicQuietly(project, owner, "While down");
        assertThat(this.database.sql("SELECT count(*) FROM notification_event WHERE project = ?")
                .param(project).query(Integer.class).single()).isEqualTo(1);
        assertThat(this.rig.inbox(reader)).isEmpty();

        this.worker.start();
        this.rig.drain();
        this.rig.drain();
        assertThat(this.rig.unread(reader)).isEqualTo(1);
        assertThat(this.rig.inbox(reader).get(0).path("discussion").asInt()).isEqualTo(topic);
        assertThat(this.rig.mails(this.rig.email(reader), "notification.post")).isEqualTo(1);
    }

    @Test
    @DisplayName("an event with 2,000 watchers is delivered in bounded batches with one mail and one entry each")
    void manyWatchers() throws IOException {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final String tag = UUID.randomUUID().toString().substring(0, 8);
        this.crowd = tag;
        this.database.sql("INSERT INTO account (id, username, display_name, email, instance_role, state, created_at, "
                + "version) SELECT gen_random_uuid(), 'w' || g || '-' || ?, 'Watcher ' || g, 'w' || g || '-' || ? "
                + "|| '@example.org', 'MEMBER', 'ACTIVE', now(), 0 FROM generate_series(1, 2000) g")
                .params(List.of(tag, tag)).update();
        this.database.sql("INSERT INTO notification_subscription (person_id, project_id, target, number, level, "
                + "origin, created_at, updated_at) SELECT a.id, p.id, 'project', 0, 'all', 'chosen', now(), now() FROM "
                + "account a, project p WHERE p.key = ? AND a.username LIKE ?").params(List.of(project, "w%-" + tag))
                .update();
        // The owner watches too, but writes the topic, and nobody hears of their own post.
        final int expected = this.database.sql("SELECT count(*) FROM notification_subscription s JOIN project p "
                + "ON p.id = s.project_id WHERE p.key = ? AND s.level = 'all' AND s.person_id <> ?")
                .params(List.of(project, owner)).query(Integer.class).single();
        assertThat(expected).isEqualTo(2_000);

        final long started = System.nanoTime();
        this.rig.topic(project, owner, "Crowded");
        final Duration took = Duration.ofNanos(System.nanoTime() - started);
        assertThat(this.database.sql("SELECT count(*) FROM notification_entry e JOIN project p ON p.id = e.project_id "
                + "WHERE p.key = ?").param(project).query(Integer.class).single()).isEqualTo(expected);
        assertThat(this.database.sql("SELECT count(DISTINCT recipient) FROM mail_outbox WHERE template = "
                + "'notification.post'").query(Integer.class).single()).isEqualTo(this.database.sql("SELECT count(*) "
                + "FROM mail_outbox WHERE template = 'notification.post'").query(Integer.class).single());
        assertThat(took).as("2,000 recipients").isLessThan(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("a mention reaches a person who muted the project but never makes them watch; a non-reader stays "
            + "unmentioned")
    void mentions() throws IOException {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "private");
        final UUID muted = this.reader(owner, project);
        final UUID outsider = this.rig.person();
        this.rig.watch(muted, project, "project", 0, "none");
        final int topic = this.rig.topic(project, owner, "Quiet");
        assertThat(this.rig.inbox(muted)).isEmpty();

        this.rig.post(project, topic, owner, "Ping @" + this.rig.username(muted) + " and @"
                + this.rig.username(outsider));
        assertThat(this.rig.inbox(muted)).hasSize(1);
        assertThat(this.rig.inbox(muted).get(0).path("reason").asString()).isEqualTo("mention");
        assertThat(this.rig.inbox(outsider)).as("cannot read the project").isEmpty();
        assertThat(this.database.sql("SELECT level FROM notification_subscription WHERE person_id = ? AND target = "
                + "'discussion'").param(muted).query(String.class).optional()).as("no watch from a mention")
                .isEmpty();

        this.rig.post(project, topic, owner, "Another post without a mention.");
        assertThat(this.rig.unread(muted)).as("still muted").isEqualTo(1);
    }

    @Test
    @DisplayName("notification mails keep their own digest and are never gathered into the platform digest")
    void ownDigest() throws IOException {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final UUID reader = this.rig.person();
        this.rig.watch(reader, project, "project", 0, "all");
        this.database.sql("INSERT INTO mail_delivery_mode (recipient_key, mode, updated_at) VALUES (lower(?), "
                + "'DIGEST', now())").param(this.rig.email(reader)).update();
        this.rig.topic(project, owner, "Not gathered");
        assertThat(this.rig.mails(this.rig.email(reader), "notification.post")).isEqualTo(1);
        assertThat(this.database.sql("SELECT count(*) FROM mail_digest_item").query(Integer.class).single())
                .isZero();
    }

    /**
     * Removes the accounts of a crowd and what was made for them: the database is shared with every other test
     * class, and some of them go through all accounts.
     *
     * @param tag the end of their usernames
     */
    private void remove(@NotNull final String tag) {
        for (final String table : List.of("notification_entry", "notification_subscription")) {
            this.database.sql("DELETE FROM " + table + " WHERE person_id IN (SELECT id FROM account WHERE username "
                    + "LIKE ?)").param("w%-" + tag).update();
        }
        this.database.sql("DELETE FROM account WHERE username LIKE ?").param("w%-" + tag).update();
    }

    /**
     * Adds a decider who reads a private project and watches all of it.
     *
     * @param owner   the project's owner
     * @param project the project key
     * @return the decider
     * @throws IOException if a request fails
     */
    @NotNull
    private UUID reader(@NotNull final UUID owner, @NotNull final String project) throws IOException {
        final UUID decider = this.rig.person();
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders",
                List.of(decider)));
        this.rig.watch(decider, project, "project", 0, "all");
        return decider;
    }

    /**
     * Delivers every waiting mail through the guard to the SMTP double.
     *
     * @return the outcomes
     */
    @NotNull
    private List<OutboxDelivery.Outcome> deliverAll() {
        final OutboxDelivery delivery = this.mail.delivery(this.mail.smtp.sender(1_000), this.guard);
        final Instant later = this.clock.instant().plus(Duration.ofDays(1));
        final List<OutboxDelivery.Outcome> outcomes = new ArrayList<>();
        Optional<ClaimedMail> next = this.mail.store.claim(later, this.mail.settings.lease());
        while (next.isPresent()) {
            outcomes.add(delivery.deliver(next.get()));
            next = this.mail.store.claim(later, this.mail.settings.lease());
        }
        return outcomes;
    }

    /**
     * Delivers every waiting mail and expects all of them canceled with a reason, none at the SMTP double.
     *
     * @param reason the reason
     */
    private void expectCanceled(@NotNull final String reason) {
        assertThat(this.deliverAll()).isNotEmpty().containsOnly(OutboxDelivery.Outcome.CANCELLED);
        assertThat(this.mail.smtp.received()).as(reason).isEmpty();
        assertThat(this.database.sql("SELECT DISTINCT last_error FROM mail_outbox WHERE status = 'CANCELLED'")
                .query(String.class).list()).containsExactly(reason);
        this.mail.clear();
    }

    /**
     * Makes every waiting delivery due now.
     */
    private void makeDue() {
        this.database.sql("UPDATE notification_delivery SET next_try_at = ?").param(Timestamp.from(
                this.clock.instant().minusSeconds(1))).update();
        this.database.sql("UPDATE notification_event SET next_try_at = ?").param(Timestamp.from(
                this.clock.instant().minusSeconds(1))).update();
    }

    /**
     * Counts the posts counted for a person.
     *
     * @param person the person
     * @return the count
     */
    private int counted(@NotNull final UUID person) {
        return this.database.sql("SELECT count(*) FROM notification_counted WHERE person_id = ?").param(person)
                .query(Integer.class).single();
    }
}
