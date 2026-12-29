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

import de.splatgames.aether.proposals.server.platform.mail.MailAddress;
import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import de.splatgames.aether.proposals.server.platform.mail.delivery.MailEnqueued;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxStore;
import de.splatgames.aether.proposals.server.platform.mail.template.MailTexts;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Keeps the notifications of recipients who chose a digest, and turns them into digest mails.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #hold} writes the item in the caller's transaction, like any other mail of the outbox.</li>
 *   <li>{@link #foldDue} makes one digest mail per recipient whose oldest waiting item is at least the digest interval
 *       old. The digest mail and the marks on its items are written in one transaction, so every item ends in exactly
 *       one digest: never in none once it is folded, never in two.</li>
 *   <li>Several servers may fold at once: a recipient is folded by one of them at a time, under an advisory lock, and
 *       the others pass the recipient over. So the recipient gets one digest, not one from each server.</li>
 *   <li>A digest lists the subject of each item in the digest's language, oldest first, and is then sent like any
 *       other mail. An item whose template no longer exists is listed by its template name.</li>
 *   <li>An item keeps the lifetime of its mail: an item whose lifetime is over is left out of every digest and
 *       deleted. The digest mail lives as long as the longest-lived item in it.</li>
 *   <li>An item whose values open with none of the configured secret keys is left out and keeps waiting, untouched,
 *       until its lifetime is over; the log says so once for the life of the server.</li>
 *   <li>A recipient whose digest cannot be written is logged and tried again in the next round; the others are not
 *       held up by it.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Stateless apart from a flag for the log; safe from any thread and from several servers at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class MailDigests {

    /**
     * The template of the digest mail.
     */
    @NotNull
    public static final String TEMPLATE = "digest";

    /**
     * Notes digests that cannot be written and items that do not open.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(MailDigests.class);

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Stores the digest mails and reads and writes values.
     */
    @NotNull
    private final OutboxStore store;

    /**
     * Writes the subjects of the items.
     */
    @NotNull
    private final MailTexts texts;

    /**
     * Runs each digest in a transaction of its own.
     */
    @NotNull
    private final TransactionOperations transactions;

    /**
     * Wakes the delivery after a digest was written.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Whether an item that does not open was already logged.
     */
    @NotNull
    private final AtomicBoolean unreadableLogged = new AtomicBoolean();

    /**
     * Creates the digests; Spring instantiates the class while scanning components.
     *
     * @param jdbc         runs the statements
     * @param store        stores the digest mails
     * @param texts        writes the subjects of the items
     * @param transactions runs each digest in a transaction of its own
     * @param events       wakes the delivery after a digest was written
     * @throws NullPointerException if an argument is {@code null}
     */
    public MailDigests(@NotNull final JdbcClient jdbc, @NotNull final OutboxStore store,
                       @NotNull final MailTexts texts, @NotNull final TransactionOperations transactions,
                       @NotNull final ApplicationEventPublisher events) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.store = Objects.requireNonNull(store, "store");
        this.texts = Objects.requireNonNull(texts, "texts");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Keeps a notification for the recipient's next digest, in the caller's transaction.
     *
     * @param recipient the normalized address
     * @param language  the tag of a language that has texts
     * @param template  the name of the notification's template
     * @param values    what stands in its places
     * @param now       the time
     * @param expiresAt when the notification is no longer worth sending; it is left out of digests after that
     * @return the id of the item
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public UUID hold(@NotNull final String recipient, @NotNull final String language, @NotNull final String template,
                     @NotNull final Map<String, String> values, @NotNull final Instant now,
                     @NotNull final Instant expiresAt) {
        final UUID id = UUID.randomUUID();
        final String key = MailAddress.key(Objects.requireNonNull(recipient, "recipient"));
        this.jdbc.sql("""
                        INSERT INTO mail_digest_item (id, recipient_key, recipient, language, template, contents,
                                                      created_at, expires_at)
                        VALUES (:id, :key, :recipient, :language, :template, :contents, :now, :expires)""")
                .param("id", id)
                .param("key", key)
                .param("recipient", recipient)
                .param("language", Objects.requireNonNull(language, "language"))
                .param("template", Objects.requireNonNull(template, "template"))
                .param("contents", this.store.sealed(values, OutboxStore.bound(id, key)))
                .param("now", OutboxStore.at(now))
                .param("expires", OutboxStore.at(expiresAt))
                .update();
        return id;
    }

    /**
     * Makes the digests that are due: one mail for each recipient whose oldest waiting item is at least
     * {@code interval} old.
     *
     * @param now      the time
     * @param interval how old the oldest item must be
     * @return how many digest mails were written
     * @throws NullPointerException if an argument is {@code null}
     */
    public int foldDue(@NotNull final Instant now, @NotNull final Duration interval) {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(interval, "interval");
        final int expired = this.jdbc.sql("DELETE FROM mail_digest_item WHERE digest_id IS NULL AND expires_at <= :now")
                .param("now", OutboxStore.at(now))
                .update();
        if (expired > 0) {
            LOGGER.warn("{} notifications waiting for a digest outlived their lifetime and are left out.", expired);
        }
        final List<String> due = this.jdbc.sql("""
                        SELECT recipient_key FROM mail_digest_item WHERE digest_id IS NULL AND expires_at > :now
                        GROUP BY recipient_key HAVING min(created_at) <= :cutoff ORDER BY recipient_key""")
                .param("now", OutboxStore.at(now))
                .param("cutoff", OutboxStore.at(now.minus(interval)))
                .query(String.class).list();
        int made = 0;
        for (final String key : due) {
            try {
                if (Boolean.TRUE.equals(this.transactions.execute(status -> this.fold(key, now, interval)))) {
                    made++;
                }
            } catch (final RuntimeException exception) {
                LOGGER.warn("A digest could not be written and is tried again in the next round: {}.",
                        exception.toString());
            }
        }
        return made;
    }

    /**
     * Makes the digest of one recipient, unless another server is at it or has just made it. Must run in a
     * transaction.
     *
     * @param key      the recipient key
     * @param now      the time
     * @param interval how old the oldest item must be
     * @return whether a digest was written
     */
    private boolean fold(@NotNull final String key, @NotNull final Instant now, @NotNull final Duration interval) {
        if (!this.claim(key) || !this.stillDue(key, now, interval)) {
            return false;
        }
        final List<HeldItem> held = this.jdbc.sql("""
                        SELECT id, recipient_key, recipient, language, template, contents, created_at, expires_at
                        FROM mail_digest_item WHERE recipient_key = :key AND digest_id IS NULL AND expires_at > :now
                        ORDER BY created_at, id FOR UPDATE SKIP LOCKED""")
                .param("key", key)
                .param("now", OutboxStore.at(now))
                .query((row, number) -> this.item(row))
                .list();
        final List<DigestItem> items = new ArrayList<>();
        Instant expiresAt = now;
        for (final HeldItem item : held) {
            if (item.item() == null) {
                if (this.unreadableLogged.compareAndSet(false, true)) {
                    LOGGER.error("Notifications waiting for a digest do not open with proposals.secret-key or "
                            + "proposals.old-secret-keys; they are left out and keep waiting until their lifetime is "
                            + "over. Give the key they were written with in proposals.old-secret-keys.");
                }
                continue;
            }
            items.add(item.item());
            if (item.expiresAt().isAfter(expiresAt)) {
                expiresAt = item.expiresAt();
            }
        }
        if (items.isEmpty()) {
            return false;
        }
        final DigestGroup group = DigestGrouping.group(items).getFirst();
        final List<String> lines = new ArrayList<>();
        final List<UUID> ids = new ArrayList<>();
        for (final DigestItem item : group.items()) {
            lines.add(this.subject(item, group.language()));
            ids.add(item.id());
        }
        final UUID digest = UUID.randomUUID();
        this.store.insert(digest, group.recipient(), this.texts.language(group.language()), TEMPLATE,
                MailCategory.NOTIFICATION, Map.of("items", String.join("\n", lines)), null, null, now, expiresAt);
        this.jdbc.sql("UPDATE mail_digest_item SET digest_id = :digest, contents = NULL WHERE id IN (:ids)")
                .param("digest", digest).param("ids", ids)
                .update();
        this.events.publishEvent(new MailEnqueued());
        return true;
    }

    /**
     * Takes the recipient for the current transaction, without waiting.
     *
     * <p>Locking the items alone is not enough: two servers locking them at once would each get some of them and each
     * write a digest.
     *
     * @param key the recipient key
     * @return whether no other transaction has the recipient
     */
    private boolean claim(@NotNull final String key) {
        return this.jdbc.sql("SELECT pg_try_advisory_xact_lock(hashtext(:key))")
                .param("key", "mail-digest:" + key)
                .query(Boolean.class).single();
    }

    /**
     * Says whether the recipient is still due. The list of who is due is read before the recipient is taken, and
     * another server may have written the digest in between.
     *
     * @param key      the recipient key
     * @param now      the time
     * @param interval how old the oldest item must be
     * @return whether an item that old is still waiting
     */
    private boolean stillDue(@NotNull final String key, @NotNull final Instant now,
                             @NotNull final Duration interval) {
        return this.jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM mail_digest_item WHERE recipient_key = :key
                                AND digest_id IS NULL AND expires_at > :now AND created_at <= :cutoff)""")
                .param("key", key)
                .param("now", OutboxStore.at(now))
                .param("cutoff", OutboxStore.at(now.minus(interval)))
                .query(Boolean.class).single();
    }

    /**
     * Writes the line of one item.
     *
     * @param item     the item
     * @param language the language of the digest
     * @return the subject of the item's mail, or its template name if that cannot be written any more
     */
    @NotNull
    private String subject(@NotNull final DigestItem item, @NotNull final String language) {
        try {
            return this.texts.render(item.template(), language, item.values()).subject();
        } catch (final IllegalArgumentException exception) {
            return item.template();
        }
    }

    /**
     * Reads a waiting item.
     *
     * @param row the row
     * @return the item with its lifetime; its item is {@code null} if its values open with none of the keys
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private HeldItem item(@NotNull final ResultSet row) throws SQLException {
        final UUID id = row.getObject("id", UUID.class);
        final String key = row.getString("recipient_key");
        final Map<String, String> values = this.store.opened(row.getBytes("contents"), OutboxStore.bound(id, key));
        final Instant expiresAt = row.getObject("expires_at", OffsetDateTime.class).toInstant();
        if (values == null) {
            return new HeldItem(null, expiresAt);
        }
        return new HeldItem(new DigestItem(id, key, row.getString("recipient"), row.getString("language"),
                row.getString("template"), values, row.getObject("created_at", OffsetDateTime.class).toInstant()),
                expiresAt);
    }

    /**
     * A waiting item as read for a digest.
     *
     * @param item      the item, {@code null} if its values open with none of the keys
     * @param expiresAt when it is no longer worth sending
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record HeldItem(@Nullable DigestItem item, @NotNull Instant expiresAt) {
    }
}
