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

import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import de.splatgames.aether.proposals.server.platform.security.SecretKeys;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads and writes the table {@code mail_outbox}.
 *
 * <h2>Leases</h2>
 * {@link #claim(Instant, Duration)} takes the next due mail in one statement: it counts the try, moves
 * {@code next_try_at} to the end of the lease and writes a fresh claim token, skipping rows another sender has locked
 * at that moment. Until the lease is over no other claim returns the row. Every mark ({@link #markSent},
 * {@link #retry}, {@link #markFailed}) changes the row only while it still carries the caller's token, and reports
 * whether it did; a sender whose lease was taken over can therefore never overwrite what the new holder writes.
 *
 * <h2>Values at rest</h2>
 * The values of a mail (links, codes, names) are stored encrypted with AES-GCM under a key derived from the server's
 * secret key, bound to the row they belong to: copied into another row, or read with another key, they do not open.
 * Old keys ({@code proposals.old-secret-keys}) still open what they wrote. Once a mail is finished its values are
 * deleted. A mail whose values open with none of the keys is claimed with no values; the delivery gives it back
 * untried and it keeps waiting.
 *
 * <h2>Transactions</h2>
 * Every method runs in the caller's transaction if there is one (so {@link #insert} commits or rolls back with the
 * cause of the mail), and as a statement of its own otherwise. The delivery calls the claim and the marks outside any
 * transaction, so each is committed at once.
 *
 * <h2>Thread safety</h2>
 * Stateless apart from the shared JSON mapper, the keys and a random source, all safe to share; safe from any
 * thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class OutboxStore {

    /**
     * The longest error text kept with a mail.
     */
    private static final int LONGEST_ERROR = 200;

    /**
     * The cipher of the values.
     */
    @NotNull
    private static final String CIPHER = "AES/GCM/NoPadding";

    /**
     * The bytes of a nonce, written before the encrypted values.
     */
    private static final int NONCE = 12;

    /**
     * The bits of the authentication tag.
     */
    private static final int TAG_BITS = 128;

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Writes and reads the values as a JSON object.
     */
    @NotNull
    private final JsonMapper json = JsonMapper.builder().build();

    /**
     * The keys the values open with: the current one, which also encrypts, then the old ones.
     */
    @NotNull
    @Unmodifiable
    private final List<SecretKeySpec> keys;

    /**
     * Makes the nonces.
     */
    @NotNull
    private final SecureRandom random = new SecureRandom();

    /**
     * Creates the store; Spring instantiates it while scanning components.
     *
     * @param jdbc runs the statements
     * @param keys give the keys the values are encrypted and opened with
     * @throws NullPointerException if an argument is {@code null}
     */
    public OutboxStore(@NotNull final JdbcClient jdbc, @NotNull final SecretKeys keys) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        final List<SecretKeySpec> derived = new ArrayList<>();
        for (final byte[] key : Objects.requireNonNull(keys, "keys").deriveAll("mail values")) {
            derived.add(new SecretKeySpec(key, "AES"));
        }
        this.keys = List.copyOf(derived);
    }

    /**
     * Stores a new mail, due at once.
     *
     * @param id        the id of the mail
     * @param recipient the address it goes to
     * @param language  the tag of a language that has texts
     * @param template  the name of its template
     * @param category  whether it is transactional or a notification
     * @param values    what stands in the places of the template
     * @param thread    the thread, {@code null} for none
     * @param listId    the list, {@code null} for none
     * @param now       the time of writing
     * @param expiresAt when it is no longer worth sending
     * @throws NullPointerException if an argument other than {@code thread} or {@code listId} is {@code null}
     */
    public void insert(@NotNull final UUID id, @NotNull final String recipient, @NotNull final String language,
                       @NotNull final String template, @NotNull final MailCategory category,
                       @NotNull final Map<String, String> values, @Nullable final String thread,
                       @Nullable final String listId, @NotNull final Instant now, @NotNull final Instant expiresAt) {
        this.jdbc.sql("""
                        INSERT INTO mail_outbox (id, recipient, language, template, category, contents, thread, list_id,
                                                 created_at, next_try_at, expires_at)
                        VALUES (:id, :recipient, :language, :template, :category, :contents, :thread, :listId,
                                :now, :now, :expires)""")
                .param("id", Objects.requireNonNull(id, "id"))
                .param("recipient", Objects.requireNonNull(recipient, "recipient"))
                .param("language", Objects.requireNonNull(language, "language"))
                .param("template", Objects.requireNonNull(template, "template"))
                .param("category", Objects.requireNonNull(category, "category").name())
                .param("contents", this.sealed(values, bound(id, recipient)))
                .param("thread", thread)
                .param("listId", listId)
                .param("now", at(now))
                .param("expires", at(expiresAt))
                .update();
    }

    /**
     * Takes the next due mail and holds it for the length of the lease. Transactional mails come before
     * notifications, then the longest due first.
     *
     * @param now   the time
     * @param lease how long nobody else gets the mail
     * @return the mail with its claim token, empty if none is due
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<ClaimedMail> claim(@NotNull final Instant now, @NotNull final Duration lease) {
        final UUID token = UUID.randomUUID();
        return this.jdbc.sql("""
                        UPDATE mail_outbox SET tries = tries + 1, next_try_at = :leaseEnd, claim = :token
                        WHERE id = (SELECT id FROM mail_outbox
                                    WHERE status = 'PENDING' AND next_try_at <= :now AND expires_at > :now
                                    ORDER BY category = 'NOTIFICATION', next_try_at, id
                                    LIMIT 1 FOR UPDATE SKIP LOCKED)
                        RETURNING id, claim, recipient, language, template, category, contents, thread, list_id, tries,
                                  expires_at""")
                .param("now", at(now))
                .param("leaseEnd", at(now.plus(lease)))
                .param("token", token)
                .query((row, number) -> this.claimed(row))
                .optional();
    }

    /**
     * Marks a mail as sent and deletes its values.
     *
     * @param mail the claimed mail
     * @param now  the time
     * @return {@code false} if the caller no longer held the lease, so nothing changed
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean markSent(@NotNull final ClaimedMail mail, @NotNull final Instant now) {
        return this.jdbc.sql("""
                        UPDATE mail_outbox SET status = 'SENT', claim = NULL, contents = NULL, finished_at = :now,
                                               last_error = NULL
                        WHERE id = :id AND claim = :token AND status = 'PENDING'""")
                .param("id", mail.id()).param("token", mail.claim()).param("now", at(now))
                .update() == 1;
    }

    /**
     * Gives a mail back for another try at a later time.
     *
     * @param mail  the claimed mail
     * @param next  when it is due again
     * @param error what went wrong, without addresses or the words of the mail server
     * @return {@code false} if the caller no longer held the lease, so nothing changed
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean retry(@NotNull final ClaimedMail mail, @NotNull final Instant next, @NotNull final String error) {
        return this.jdbc.sql("""
                        UPDATE mail_outbox SET claim = NULL, next_try_at = :next, last_error = :error
                        WHERE id = :id AND claim = :token AND status = 'PENDING'""")
                .param("id", mail.id()).param("token", mail.claim()).param("next", at(next))
                .param("error", bounded(error))
                .update() == 1;
    }

    /**
     * Gives a mail back without counting its try: for a try that never reached the recipient's side, such as one the
     * outbox paused, or a mail whose values do not open with the configured keys.
     *
     * @param mail   the claimed mail
     * @param next   when it is due again
     * @param reason why, without addresses or the words of the mail server
     * @return {@code false} if the caller no longer held the lease, so nothing changed
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean release(@NotNull final ClaimedMail mail, @NotNull final Instant next,
                           @NotNull final String reason) {
        return this.jdbc.sql("""
                        UPDATE mail_outbox SET claim = NULL, tries = tries - 1, next_try_at = :next,
                                               last_error = :error
                        WHERE id = :id AND claim = :token AND status = 'PENDING'""")
                .param("id", mail.id()).param("token", mail.claim()).param("next", at(next))
                .param("error", bounded(reason))
                .update() == 1;
    }

    /**
     * Marks a mail as failed for good and deletes its values.
     *
     * @param mail  the claimed mail
     * @param now   the time
     * @param error why, without addresses or the words of the mail server
     * @return {@code false} if the caller no longer held the lease, so nothing changed
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean markFailed(@NotNull final ClaimedMail mail, @NotNull final Instant now,
                              @NotNull final String error) {
        return this.jdbc.sql("""
                        UPDATE mail_outbox SET status = 'FAILED', claim = NULL, contents = NULL, finished_at = :now,
                                               last_error = :error
                        WHERE id = :id AND claim = :token AND status = 'PENDING'""")
                .param("id", mail.id()).param("token", mail.claim()).param("now", at(now))
                .param("error", bounded(error))
                .update() == 1;
    }

    /**
     * Marks a mail as canceled and deletes its values: its reason went away before it was sent.
     *
     * @param mail   the claimed mail
     * @param now    the time
     * @param reason why, without addresses or names
     * @return {@code false} if the caller no longer held the lease, so nothing changed
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean markCanceled(@NotNull final ClaimedMail mail, @NotNull final Instant now,
                                 @NotNull final String reason) {
        return this.jdbc.sql("""
                        UPDATE mail_outbox SET status = 'CANCELLED', claim = NULL, contents = NULL, finished_at = :now,
                                               last_error = :error
                        WHERE id = :id AND claim = :token AND status = 'PENDING'""")
                .param("id", mail.id()).param("token", mail.claim()).param("now", at(now))
                .param("error", bounded(reason))
                .update() == 1;
    }

    /**
     * Marks the waiting mails whose lifetime is over as failed. A mail inside a running lease is left to its sender.
     *
     * @param now the time
     * @return how many mails were marked
     * @throws NullPointerException if {@code now} is {@code null}
     */
    public int expire(@NotNull final Instant now) {
        return this.jdbc.sql("""
                        UPDATE mail_outbox SET status = 'FAILED', claim = NULL, contents = NULL, finished_at = :now,
                                               last_error = 'expired: ' || coalesce(last_error, 'never tried')
                        WHERE status = 'PENDING' AND expires_at <= :now AND next_try_at <= :now""")
                .param("now", at(now))
                .update();
    }

    /**
     * Deletes finished mails, sent or failed, that were finished before a time.
     *
     * @param before the time
     * @return how many were deleted
     * @throws NullPointerException if {@code before} is {@code null}
     */
    public int purge(@NotNull final Instant before) {
        return this.jdbc.sql("DELETE FROM mail_outbox WHERE status <> 'PENDING' AND finished_at < :before")
                .param("before", at(before))
                .update();
    }

    /**
     * Encrypts values for one row.
     *
     * @param values the values
     * @param bound  what the row is known by, from {@link #bound(UUID, String)}
     * @return the nonce followed by the encrypted JSON object of the values
     * @throws NullPointerException if an argument is {@code null}
     */
    public byte @NotNull [] sealed(@NotNull final Map<String, String> values,
                                   @NotNull final byte @NotNull [] bound) {
        final byte[] plain = this.json.writeValueAsString(new TreeMap<>(Objects.requireNonNull(values, "values")))
                .getBytes(StandardCharsets.UTF_8);
        final byte[] nonce = new byte[NONCE];
        this.random.nextBytes(nonce);
        try {
            final Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, this.keys.getFirst(), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(Objects.requireNonNull(bound, "bound"));
            final byte[] encrypted = cipher.doFinal(plain);
            return ByteBuffer.allocate(NONCE + encrypted.length).put(nonce).put(encrypted).array();
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("this JVM cannot encrypt with AES-GCM", exception);
        }
    }

    /**
     * Decrypts values written by {@link #sealed(Map, byte[])}, with the current key or one of the old ones.
     *
     * @param sealed the nonce and the encrypted values
     * @param bound  what the row is known by, from {@link #bound(UUID, String)}
     * @return the values by name, sorted; {@code null} if they were not encrypted for this row with any of the keys
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public Map<String, String> opened(@NotNull final byte @NotNull [] sealed,
                                      @NotNull final byte @NotNull [] bound) {
        Objects.requireNonNull(sealed, "sealed");
        Objects.requireNonNull(bound, "bound");
        if (sealed.length <= NONCE) {
            return null;
        }
        final byte[] plain = this.decrypted(sealed, bound);
        if (plain == null) {
            return null;
        }
        return this.json.readValue(new String(plain, StandardCharsets.UTF_8),
                this.json.getTypeFactory().constructMapType(TreeMap.class, String.class, String.class));
    }

    /**
     * Tries every key on encrypted values.
     *
     * @param sealed the nonce and the encrypted values
     * @param bound  what the row is known by
     * @return the plain bytes, {@code null} if no key opens them
     */
    private byte @Nullable [] decrypted(@NotNull final byte @NotNull [] sealed,
                                        @NotNull final byte @NotNull [] bound) {
        for (final SecretKeySpec key : this.keys) {
            final byte[] plain = decrypted(key, sealed, bound);
            if (plain != null) {
                return plain;
            }
        }
        return null;
    }

    /**
     * Tries one key on encrypted values.
     *
     * @param key    the key
     * @param sealed the nonce and the encrypted values
     * @param bound  what the row is known by
     * @return the plain bytes, {@code null} if the key does not open them
     */
    private static byte @Nullable [] decrypted(@NotNull final SecretKeySpec key, @NotNull final byte @NotNull [] sealed,
                                               @NotNull final byte @NotNull [] bound) {
        try {
            final Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, sealed, 0, NONCE));
            cipher.updateAAD(bound);
            return cipher.doFinal(sealed, NONCE, sealed.length - NONCE);
        } catch (final GeneralSecurityException exception) {
            return null;
        }
    }

    /**
     * Names a row, so its values open in no other row and for no other recipient.
     *
     * @param id        the id of the row
     * @param recipient the address or recipient key stored with it
     * @return the bytes the encryption is bound to
     * @throws NullPointerException if an argument is {@code null}
     */
    public static byte @NotNull [] bound(@NotNull final UUID id, @NotNull final String recipient) {
        return (Objects.requireNonNull(id, "id") + "|" + Objects.requireNonNull(recipient, "recipient"))
                .getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Reads a claimed row.
     *
     * @param row the row
     * @return the mail
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private ClaimedMail claimed(@NotNull final ResultSet row) throws SQLException {
        final UUID id = row.getObject("id", UUID.class);
        final String recipient = row.getString("recipient");
        return new ClaimedMail(id, row.getObject("claim", UUID.class),
                recipient, row.getString("language"), row.getString("template"),
                MailCategory.valueOf(row.getString("category")),
                this.opened(row.getBytes("contents"), bound(id, recipient)),
                row.getString("thread"), row.getString("list_id"), row.getInt("tries"),
                row.getObject("expires_at", OffsetDateTime.class).toInstant());
    }

    /**
     * Cuts an error text to the length that is kept.
     *
     * @param error the text
     * @return at most {@link #LONGEST_ERROR} characters of it
     */
    @NotNull
    private static String bounded(@NotNull final String error) {
        Objects.requireNonNull(error, "error");
        return error.length() <= LONGEST_ERROR ? error : error.substring(0, LONGEST_ERROR);
    }

    /**
     * Writes a time the way the database takes it.
     *
     * @param time the time
     * @return the same time at UTC
     * @throws NullPointerException if {@code time} is {@code null}
     */
    @NotNull
    public static OffsetDateTime at(@NotNull final Instant time) {
        return Objects.requireNonNull(time, "time").atOffset(ZoneOffset.UTC);
    }
}
