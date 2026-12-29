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

import de.splatgames.aether.proposals.server.platform.mail.DeliveryMode;
import de.splatgames.aether.proposals.server.platform.mail.Mail;
import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import de.splatgames.aether.proposals.server.platform.security.SecretKeys;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestSecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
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
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks that the values of waiting mails cannot be read in the database: not as text, not with another key, not
 * copied into another row; and that a mail whose values no longer open waits, never sent without them and never
 * given up for it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
@ExtendWith(OutputCaptureExtension.class)
class ValuesAtRestTest {

    /**
     * A code that must never stand readable in the database.
     */
    @NotNull
    private static final String CODE = "SECRET-CODE-4711";

    /**
     * A link that must never stand readable in the database.
     */
    @NotNull
    private static final String LINK = "https://proposals.example.org/confirm/token-abcdef";

    /**
     * Another valid secret key: 32 bytes in Base64.
     */
    @NotNull
    private static final String OTHER_KEY = "YW5vdGhlciBrZXkgdGhhdCBpcyBub3QgdGhlIHNhbWU=";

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
    @DisplayName("a waiting mail's values are no readable text in the database, and are gone once it is sent")
    void unreadableWhileWaiting() {
        final UUID id = this.rig.outbox.enqueue(this.mail("ada@example.org")).id();

        final byte[] stored = Objects.requireNonNull(this.contents("mail_outbox", id), "contents");
        final String asText = new String(stored, StandardCharsets.ISO_8859_1);
        assertThat(asText).doesNotContain(CODE).doesNotContain("token-abcdef").doesNotContain("\"code\"")
                .doesNotContain("\"link\"");
        assertThat(this.jdbc.sql("SELECT count(*) FROM mail_outbox WHERE contents::text LIKE '%' || :part || '%'")
                .param("part", HexFormat.of().formatHex(CODE.getBytes(StandardCharsets.UTF_8)))
                .query(Integer.class).single()).isZero();

        this.rig.delivery().deliverDue();
        assertThat(this.rig.smtp.next().plain()).contains(CODE).contains(LINK);
        assertThat(this.contents("mail_outbox", id)).isNull();
    }

    @Test
    @DisplayName("equal values give different bytes in two mails, and open only in their own row")
    void boundToTheRow() {
        final UUID first = this.rig.outbox.enqueue(this.mail("ada@example.org")).id();
        final UUID second = this.rig.outbox.enqueue(this.mail("ada@example.org")).id();
        final byte[] sealed = Objects.requireNonNull(this.contents("mail_outbox", first), "contents");

        assertThat(sealed).isNotEqualTo(this.contents("mail_outbox", second));
        assertThat(this.rig.store.opened(sealed, OutboxStore.bound(first, "ada@example.org")))
                .containsEntry("code", CODE).containsEntry("link", LINK);
        assertThat(this.rig.store.opened(sealed, OutboxStore.bound(second, "ada@example.org"))).isNull();
        assertThat(this.rig.store.opened(sealed, OutboxStore.bound(first, "eve@example.org"))).isNull();
        assertThat(this.rig.store.opened(new byte[12], OutboxStore.bound(first, "ada@example.org"))).isNull();

        // Copied into another row, the values of the first mail do not open there: that mail waits, untouched.
        this.jdbc.sql("UPDATE mail_outbox SET contents = :sealed WHERE id = :id").param("sealed", sealed)
                .param("id", second).update();
        this.jdbc.sql("UPDATE mail_outbox SET created_at = created_at - interval '1 minute', "
                + "next_try_at = next_try_at - interval '1 minute' WHERE id = :id").param("id", second).update();
        this.rig.delivery().deliverDue();
        assertThat(this.rig.column(second, "status")).isEqualTo("PENDING");
        assertThat(this.contents("mail_outbox", second)).isEqualTo(sealed);
        assertThat(this.rig.column(first, "status")).isEqualTo("SENT");
        assertThat(this.rig.smtp.received()).as("only the first mail went out").hasSize(1);
    }

    @Test
    @DisplayName("a mail that does not open with the configured keys stays waiting, untried, and is never failed")
    void otherKey() {
        final UUID id = this.rig.outbox.enqueue(this.mail("ada@example.org")).id();
        final OutboxStore other = new OutboxStore(this.jdbc, new SecretKeys(OTHER_KEY));

        final ClaimedMail claimed = other.claim(this.rig.clock.instant(), Duration.ofMinutes(1)).orElseThrow();

        assertThat(claimed.values()).isNull();
        assertThat(claimed.toString()).doesNotContain(CODE);
        this.rig.delivery().deliver(claimed);
        assertThat(this.rig.column(id, "status")).isEqualTo("PENDING");
        assertThat(this.rig.column(id, "tries")).isEqualTo("0");
        assertThat(this.rig.column(id, "claim")).isNull();
        assertThat(this.rig.column(id, "contents")).isNotNull();
        assertThat(this.rig.smtp.connections()).isZero();

        this.rig.clock.advance(Duration.ofMinutes(1));
        this.rig.delivery().deliverDue();
        assertThat(this.rig.column(id, "status")).isEqualTo("SENT");
    }

    @Test
    @DisplayName("a mail written before a restart is sent after it, with the same key")
    void survivesRestart() {
        final UUID id = this.rig.outbox.enqueue(this.mail("ada@example.org")).id();
        final OutboxStore restarted = new OutboxStore(this.jdbc, new SecretKeys(TestSecretKey.VALUE));
        final OutboxDelivery delivery = new OutboxDelivery(restarted, this.rig.texts,
                new SmtpConnection(this.rig.smtp.sender(1_000), MailRig.FROM), this.rig.settings, this.rig.clock);
        try {
            assertThat(delivery.deliverDue()).isEqualTo(1);
        } finally {
            delivery.close();
        }

        assertThat(this.rig.column(id, "status")).isEqualTo("SENT");
        assertThat(this.rig.smtp.next().plain()).contains(CODE).contains(LINK);
    }

    @Test
    @DisplayName("after a change of key the old values are read through the old keys; new values use the new key only")
    void oldKeys() {
        final UUID before = this.rig.outbox.enqueue(this.mail("ada@example.org")).id();
        final OutboxStore rotated = new OutboxStore(this.jdbc, new SecretKeys(OTHER_KEY, TestSecretKey.VALUE));
        final UUID after = UUID.randomUUID();
        rotated.insert(after, "bob@example.org", "en", "sample", MailCategory.TRANSACTIONAL,
                Map.of("name", "Bob", "code", CODE, "link", LINK), null, null, this.rig.clock.instant(),
                this.rig.clock.instant().plus(Duration.ofHours(1)));
        final byte[] fresh = Objects.requireNonNull(this.contents("mail_outbox", after), "contents");

        assertThat(new OutboxStore(this.jdbc, new SecretKeys(OTHER_KEY))
                .opened(fresh, OutboxStore.bound(after, "bob@example.org"))).containsEntry("name", "Bob");
        assertThat(this.rig.store.opened(fresh, OutboxStore.bound(after, "bob@example.org"))).isNull();
        final OutboxDelivery delivery = new OutboxDelivery(rotated, this.rig.texts,
                new SmtpConnection(this.rig.smtp.sender(1_000), MailRig.FROM), this.rig.settings, this.rig.clock);
        try {
            assertThat(delivery.deliverDue()).isEqualTo(2);
        } finally {
            delivery.close();
        }
        assertThat(this.rig.column(before, "status")).isEqualTo("SENT");
        assertThat(this.rig.column(after, "status")).isEqualTo("SENT");
    }

    @Test
    @DisplayName("mails that do not open are logged once for the life of the sender, not once per mail or round")
    void unreadableLoggedOnce(@NotNull final CapturedOutput output) {
        for (final String to : List.of("ada@example.org", "bob@example.org", "eve@example.org")) {
            this.rig.outbox.enqueue(this.mail(to));
        }
        final OutboxDelivery delivery = new OutboxDelivery(new OutboxStore(this.jdbc, new SecretKeys(OTHER_KEY)),
                this.rig.texts, new SmtpConnection(this.rig.smtp.sender(1_000), MailRig.FROM), this.rig.settings,
                this.rig.clock);
        try {
            delivery.deliverDue();
            this.rig.clock.advance(this.rig.settings.poll());
            delivery.deliverDue();
        } finally {
            delivery.close();
        }

        assertThat(this.rig.count("status = 'PENDING' AND tries = 0 AND claim IS NULL")).isEqualTo(3);
        assertThat(output.getAll().split("Waiting mails do not open", -1)).hasSize(2);
        assertThat(this.rig.smtp.connections()).isZero();
    }

    @Test
    @DisplayName("a notification held for a digest is encrypted too, and its values are gone once it is in the digest")
    void digestItems() {
        this.rig.preferences.choose("ada@example.org", DeliveryMode.DIGEST);
        final Mail notice = Mail.builder("ada@example.org", "sample").value("name", "Ada").value("code", CODE)
                .category(MailCategory.NOTIFICATION).lifetime(Duration.ofDays(3)).build();
        final UUID id = this.rig.outbox.enqueue(notice).id();

        final byte[] stored = Objects.requireNonNull(this.contents("mail_digest_item", id), "contents");
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(CODE).doesNotContain("Ada");
        assertThat(this.rig.store.opened(stored, OutboxStore.bound(id, "ada@example.org")))
                .isEqualTo(Map.of("code", CODE, "name", "Ada"));

        this.rig.clock.advance(Duration.ofDays(1));
        assertThat(this.rig.digests.foldDue(this.rig.clock.instant(), Duration.ofDays(1))).isEqualTo(1);
        assertThat(this.contents("mail_digest_item", id)).isNull();
        final List<UUID> digests = this.jdbc.sql("SELECT id FROM mail_outbox WHERE template = 'digest'")
                .query(UUID.class).list();
        assertThat(digests).hasSize(1);
        final byte[] digest = Objects.requireNonNull(this.contents("mail_outbox", digests.getFirst()), "digest");
        assertThat(new String(digest, StandardCharsets.ISO_8859_1)).doesNotContain("Ada").doesNotContain("items");
        assertThat(this.rig.store.opened(digest, OutboxStore.bound(digests.getFirst(), "ada@example.org")))
                .as("the digest's values are at rest encrypted, and open to the list of subjects")
                .hasEntrySatisfying("items", items -> assertThat(items).contains("Ada"));
    }

    /**
     * Makes a mail with a code and a link.
     *
     * @param to the recipient
     * @return the mail
     */
    @NotNull
    private Mail mail(@NotNull final String to) {
        return Mail.builder(to, "sample").value("name", "Ada").value("code", CODE).value("link", LINK).build();
    }

    /**
     * Reads the stored values of a row as they are in the database.
     *
     * @param table the table
     * @param id    the row
     * @return the bytes, {@code null} once deleted
     */
    private byte @Nullable [] contents(@NotNull final String table, @NotNull final UUID id) {
        return this.jdbc.sql("SELECT contents FROM " + table + " WHERE id = :id").param("id", id)
                .query((row, number) -> row.getBytes(1)).list().getFirst();
    }
}
