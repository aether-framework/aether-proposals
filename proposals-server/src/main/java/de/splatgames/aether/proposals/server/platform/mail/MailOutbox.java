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

import de.splatgames.aether.proposals.server.platform.database.DatabaseTime;
import de.splatgames.aether.proposals.server.platform.mail.delivery.MailEnqueued;
import de.splatgames.aether.proposals.server.platform.mail.delivery.OutboxStore;
import de.splatgames.aether.proposals.server.platform.mail.delivery.SmtpConnection;
import de.splatgames.aether.proposals.server.platform.mail.digest.MailDigests;
import de.splatgames.aether.proposals.server.platform.mail.template.MailTexts;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * The one way the rest of the server sends mail: puts a mail into the outbox in the caller's transaction, from where
 * the background delivery hands it to the mail server.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * @Transactional
 * public void register(final String address, final String language) {
 *     final UUID account = accounts.create(address);
 *     outbox.enqueue(Mail.builder(address, "identity.address-confirmation")
 *             .language(language)
 *             .value("link", confirmations.link(account))
 *             .build());
 * }
 * }</pre>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>Same transaction.</b> The mail is written in the caller's transaction: it exists exactly when the cause
 *       does. A rollback takes it back unsent; a commit wakes the delivery at once. Without a transaction the mail is
 *       committed on its own.</li>
 *   <li><b>Checked at once.</b> The template is written once while enqueueing, so an unknown template, a missing
 *       value of the subject or a link that is no http or https address fails here, in the caller, with an
 *       {@link IllegalArgumentException}, instead of failing later in the background.</li>
 *   <li><b>Delivery.</b> At least once, with retries and backoff, each try under the same {@code Message-ID}; marked
 *       sent or failed in {@code mail_outbox}. Without a mail server ({@link #available()} {@code false}) mails wait
 *       until one is configured or their lifetime is over.</li>
 *   <li><b>Digest.</b> A {@link MailCategory#NOTIFICATION} to a recipient who chose {@link DeliveryMode#DIGEST} (see
 *       {@link MailPreferences}) waits for that recipient's next digest instead of going out on its own, and keeps
 *       its lifetime there, unless the mail is {@linkplain Mail#ownDigest() digested by its sender}.</li>
 *   <li><b>Guard.</b> Right before a try, the {@link MailGuard} the application provides may cancel a mail whose
 *       reason is gone; a canceled mail is marked {@code CANCELLED} with the reason and never sent.</li>
 *   <li><b>Escaping.</b> Values are plain text; the HTML part escapes all of them, and the subject is kept to one
 *       line.</li>
 *   <li><b>Values at rest.</b> While a mail waits its values are stored encrypted under a key derived from
 *       {@code proposals.secret-key}; once it is sent or given up they are deleted. After a change of that key the
 *       earlier one goes into {@code proposals.old-secret-keys} so waiting mails stay readable; a mail that opens with
 *       none of the keys keeps waiting, is never sent without its values, and is never failed for it.</li>
 *   <li><b>Pause.</b> A refusal of the server's own setup (the sender address, the sign-in, relaying) is no fault of
 *       any recipient: sending pauses with backoff, every mail keeps waiting without a try counted, and the log says
 *       so once.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Mail
 * @see MailPreferences
 */
@Component
public final class MailOutbox {

    /**
     * Stores immediate mails.
     */
    @NotNull
    private final OutboxStore store;

    /**
     * Keeps notifications for digests.
     */
    @NotNull
    private final MailDigests digests;

    /**
     * Tells how recipients want notifications.
     */
    @NotNull
    private final MailPreferences preferences;

    /**
     * Writes the mails, here to check them.
     */
    @NotNull
    private final MailTexts texts;

    /**
     * The default lifetime.
     */
    @NotNull
    private final MailSettings settings;

    /**
     * Tells whether there is a mail server.
     */
    @NotNull
    private final SmtpConnection smtp;

    /**
     * Wakes the delivery after the commit.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the outbox; Spring instantiates the class while scanning components.
     *
     * @param store       stores immediate mails
     * @param digests     keeps notifications for digests
     * @param preferences tells how recipients want notifications
     * @param texts       writes the mails
     * @param settings    the default lifetime
     * @param smtp        tells whether there is a mail server
     * @param events      wakes the delivery after the commit
     * @param time        the time of the database, which all servers agree on
     */
    @Autowired
    MailOutbox(@NotNull final OutboxStore store, @NotNull final MailDigests digests,
               @NotNull final MailPreferences preferences, @NotNull final MailTexts texts,
               @NotNull final MailSettings settings, @NotNull final SmtpConnection smtp,
               @NotNull final ApplicationEventPublisher events, @NotNull final DatabaseTime time) {
        this(store, digests, preferences, texts, settings, smtp, events, time.clock());
    }

    /**
     * Creates an outbox with a given clock.
     *
     * @param store       stores immediate mails
     * @param digests     keeps notifications for digests
     * @param preferences tells how recipients want notifications
     * @param texts       writes the mails
     * @param settings    the default lifetime
     * @param smtp        tells whether there is a mail server
     * @param events      wakes the delivery after the commit
     * @param clock       tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public MailOutbox(@NotNull final OutboxStore store, @NotNull final MailDigests digests,
                      @NotNull final MailPreferences preferences, @NotNull final MailTexts texts,
                      @NotNull final MailSettings settings, @NotNull final SmtpConnection smtp,
                      @NotNull final ApplicationEventPublisher events, @NotNull final Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.digests = Objects.requireNonNull(digests, "digests");
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.texts = Objects.requireNonNull(texts, "texts");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.smtp = Objects.requireNonNull(smtp, "smtp");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells whether there is a mail server, so features that cannot work without mail (such as self-registration
     * with a confirmed address) can say so instead of waiting for a mail that never comes.
     *
     * @return {@code true} if mails are sent
     */
    public boolean available() {
        return this.smtp.available();
    }

    /**
     * Puts a mail into the outbox, in the caller's transaction.
     *
     * @param mail the mail
     * @return its id and whether it goes out on its own or waits for a digest
     * @throws NullPointerException     if {@code mail} is {@code null}
     * @throws IllegalArgumentException if its template does not exist, a value its subject needs is missing, or a
     *                                  link value is no absolute http or https address
     */
    @NotNull
    public Enqueued enqueue(@NotNull final Mail mail) {
        Objects.requireNonNull(mail, "mail");
        this.texts.render(mail.template(), mail.language(), mail.values());
        final String language = this.texts.language(mail.language());
        final Instant now = this.clock.instant();
        final Instant expiresAt = now.plus(Objects.requireNonNullElse(mail.lifetime(), this.settings.lifetime()));
        if (mail.category() == MailCategory.NOTIFICATION && !mail.ownDigest()
                && this.preferences.mode(mail.recipient()) == DeliveryMode.DIGEST) {
            return new Enqueued(this.digests.hold(mail.recipient(), language, mail.template(), mail.values(), now,
                    expiresAt), DeliveryMode.DIGEST);
        }
        final UUID id = UUID.randomUUID();
        this.store.insert(id, mail.recipient(), language, mail.template(), mail.category(), mail.values(),
                mail.thread(), mail.listId(), now, expiresAt);
        this.events.publishEvent(new MailEnqueued());
        return new Enqueued(id, DeliveryMode.IMMEDIATE);
    }
}
