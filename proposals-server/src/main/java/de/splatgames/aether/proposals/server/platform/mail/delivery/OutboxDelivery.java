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

import de.splatgames.aether.proposals.server.platform.mail.MailGuard;
import de.splatgames.aether.proposals.server.platform.mail.MailVerdict;
import de.splatgames.aether.proposals.server.platform.mail.MailSettings;
import de.splatgames.aether.proposals.server.platform.mail.template.MailTexts;
import de.splatgames.aether.proposals.server.platform.mail.template.RenderedMail;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hands the mails of the outbox to the mail server: takes a due mail, writes it, sends it within a bounded time and
 * marks what became of it.
 *
 * <h2>Delivery guarantee: at least once</h2>
 * A mail is marked sent only after the mail server accepted it. If the server stops, the database is away or the
 * connection breaks between the mail server's acceptance and the mark, nobody can know whether the mail arrived; the
 * row keeps its lease, and when the lease is over another sender sends the mail again. Every try of a mail carries the
 * same {@code Message-ID} ({@code <id@sender-domain>}), so mail programs that see it twice show it once. Losing a mail
 * such as an address confirmation is worse than a rare duplicate, hence at least once rather than at most once.
 *
 * <p>Concurrent senders never send the same mail twice while the lease holds: a claim locks the row and moves it out
 * of reach for the length of the lease, which {@link MailSettings} requires to be longer than the bound of one try,
 * and every mark checks the claim token. A duplicate needs a try that outlived its lease, which only a stopped server,
 * a lost database or a try timeout after the mail server already accepted can cause.
 *
 * <h2>Guard</h2>
 * Before every try the {@link MailGuard} is asked; a refusal marks the mail {@code CANCELLED} with the reason and it is
 * never sent. A guard that throws gives the try back for later.
 *
 * <h2>Failures</h2>
 * A refusal for good ({@link SmtpFailure.Kind#PERMANENT}: this recipient, this content) marks the mail failed at once.
 * A failure of this server's own setup ({@link SmtpFailure.Kind#PAUSE}: sender, sign-in, relay) pauses the whole
 * delivery instead: the mail goes back untried, nothing is taken until the pause is over, the pauses grow like the
 * waits between tries, and the log names the cause once until a mail goes through again. Anything else is tried again
 * after {@link MailSettings#retryDelay(int)}, until {@link MailSettings#maxTries()} or the mail's lifetime ends it.
 * A mail whose values open with none of the configured secret keys goes back untried and keeps waiting, never failed;
 * the log says so once for the life of the delivery. A
 * mail whose template can no longer be written is failed at once. An {@link Error} in a try (out of memory, for
 * instance) is thrown on and leaves the row as a crash would: under its lease, to be sent again later. The log names
 * the template, the id and the kind of failure, never an address or a value.
 *
 * <h2>Thread safety</h2>
 * Safe for any number of threads calling {@link #deliverDue()} at once; the state of the mails is in the database,
 * and the pause, kept per instance, is guarded by a lock. Several instances, in one server or in several, may work on
 * the same outbox; each pauses on its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OutboxDelivery implements AutoCloseable {

    /**
     * Notes what went wrong.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxDelivery.class);

    /**
     * Holds the mails.
     */
    @NotNull
    private final OutboxStore store;

    /**
     * Writes the mails.
     */
    @NotNull
    private final MailTexts texts;

    /**
     * The mail server and the sender address.
     */
    @NotNull
    private final SmtpConnection smtp;

    /**
     * Lease, bounds and retries.
     */
    @NotNull
    private final MailSettings settings;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Checks every mail once more right before it is tried.
     */
    @NotNull
    private final MailGuard guard;

    /**
     * Runs each try, so it can be abandoned when it takes too long.
     */
    @NotNull
    private final ExecutorService tries = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * Whether {@link #close()} was called.
     */
    private volatile boolean closed;

    /**
     * Guards the pause.
     */
    @NotNull
    private final Object pauseLock = new Object();

    /**
     * Until when nothing is taken, {@code null} while not paused.
     */
    @Nullable
    private volatile Instant pausedUntil;

    /**
     * The pauses in a row since the last mail that went through; guarded by {@link #pauseLock}.
     */
    private int pauses;

    /**
     * Whether a mail that does not open was already logged.
     */
    @NotNull
    private final AtomicBoolean unreadableLogged = new AtomicBoolean();

    /**
     * Creates a delivery.
     *
     * @param store    holds the mails
     * @param texts    writes the mails
     * @param smtp     the mail server and the sender address; must be {@linkplain SmtpConnection#available()
     *                 available}
     * @param settings lease, bounds and retries
     * @param clock    tells the time
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code smtp} has no mail server
     */
    public OutboxDelivery(@NotNull final OutboxStore store, @NotNull final MailTexts texts,
                          @NotNull final SmtpConnection smtp, @NotNull final MailSettings settings,
                          @NotNull final Clock clock) {
        this(store, texts, smtp, settings, clock, (mail, recipient) -> Optional.empty());
    }

    /**
     * Creates a delivery that asks a guard before every try.
     *
     * @param store    holds the mails
     * @param texts    writes the mails
     * @param smtp     the mail server and the sender address; must be {@linkplain SmtpConnection#available()
     *                 available}
     * @param settings lease, bounds and retries
     * @param clock    tells the time
     * @param guard    may cancel a mail right before it is tried
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code smtp} has no mail server
     */
    public OutboxDelivery(@NotNull final OutboxStore store, @NotNull final MailTexts texts,
                          @NotNull final SmtpConnection smtp, @NotNull final MailSettings settings,
                          @NotNull final Clock clock, @NotNull final MailGuard guard) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.store = Objects.requireNonNull(store, "store");
        this.texts = Objects.requireNonNull(texts, "texts");
        this.smtp = Objects.requireNonNull(smtp, "smtp");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (!smtp.available()) {
            throw new IllegalArgumentException("a delivery needs a mail server; set spring.mail.host");
        }
    }

    /**
     * What became of one mail.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Outcome {

        /**
         * The mail server accepted it and it was marked sent.
         */
        SENT,

        /**
         * It waits for another try.
         */
        RETRY,

        /**
         * It was marked failed for good.
         */
        FAILED,

        /**
         * The try ended, but the lease had passed to another sender, so the mark was left to that one.
         */
        LEASE_LOST,

        /**
         * The thread was interrupted; the mail keeps its lease and is sent again once it is over.
         */
        INTERRUPTED,

        /**
         * This server's setup made the mail server refuse; the mail went back untried and the delivery pauses.
         */
        PAUSED,

        /**
         * Its values open with none of the configured secret keys; it went back untried and keeps waiting.
         */
        HELD,

        /**
         * The {@link MailGuard} refused it: its reason is gone, so it is marked canceled and never sent.
         */
        CANCELLED
    }

    /**
     * Sends due mails one after the other until none is due, the delivery pauses or it is closed.
     *
     * @return how many mails were taken
     * @throws org.springframework.dao.DataAccessException if the database fails; the mail in hand keeps its lease
     */
    public int deliverDue() {
        int tried = 0;
        while (!this.closed && !Thread.currentThread().isInterrupted() && !this.paused()) {
            final Optional<ClaimedMail> next = this.store.claim(this.clock.instant(), this.settings.lease());
            if (next.isEmpty()) {
                return tried;
            }
            tried++;
            final Outcome outcome = this.deliver(next.get());
            if (outcome == Outcome.INTERRUPTED || outcome == Outcome.PAUSED) {
                return tried;
            }
        }
        return tried;
    }

    /**
     * Sends one claimed mail and marks what became of it.
     *
     * @param mail the mail, claimed by this caller
     * @return what became of it
     * @throws NullPointerException if {@code mail} is {@code null}
     * @throws Error                if the try threw one; the mail keeps its lease
     */
    @NotNull
    public Outcome deliver(@NotNull final ClaimedMail mail) {
        Objects.requireNonNull(mail, "mail");
        final Map<String, String> values = mail.values();
        if (values == null) {
            if (this.unreadableLogged.compareAndSet(false, true)) {
                LOGGER.error("Waiting mails do not open with proposals.secret-key or proposals.old-secret-keys, so "
                        + "they cannot be sent; they keep waiting until their lifetime is over. Give the key they were "
                        + "written with in proposals.old-secret-keys (PROPOSALS_OLD_SECRET_KEYS). First of them: {}.",
                        mail.id());
            }
            return this.mark(mail, this.store.release(mail, this.clock.instant().plus(this.settings.poll()),
                    "cannot be read with the configured secret keys"), Outcome.HELD);
        }
        final MailVerdict verdict;
        try {
            verdict = this.guard.verdict(mail.id(), mail.recipient(), values);
        } catch (final RuntimeException exception) {
            LOGGER.warn("Checking mail {} ({}) before sending failed; it is tried again later: {}.", mail.id(),
                    mail.template(), exception.getClass().getSimpleName());
            return this.mark(mail, this.store.retry(mail, this.clock.instant().plus(this.settings.poll()),
                    "check failed: " + exception.getClass().getSimpleName()), Outcome.RETRY);
        }
        final String refusal = verdict.refusal();
        if (refusal != null) {
            LOGGER.info("Mail {} ({}) is canceled before sending: {}.", mail.id(), mail.template(), refusal);
            return this.mark(mail, this.store.markCanceled(mail, this.clock.instant(), refusal), Outcome.CANCELLED);
        }
        final Map<String, String> checked = verdict.values();
        final RenderedMail rendered;
        final MimeMessage message;
        try {
            rendered = this.texts.render(mail.template(), mail.language(), checked);
            message = this.message(mail, checked, rendered);
        } catch (final IllegalArgumentException | MessagingException exception) {
            LOGGER.warn("Mail {} ({}) cannot be written and is marked failed: {}.", mail.id(), mail.template(),
                    exception.getClass().getSimpleName());
            return this.mark(mail, this.store.markFailed(mail, this.clock.instant(),
                    "cannot be written: " + exception.getClass().getSimpleName()), Outcome.FAILED);
        }
        final Future<?> attempt = this.tries.submit(() -> {
            this.smtp.sender().send(message);
            return null;
        });
        try {
            attempt.get(this.settings.tryTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (final ExecutionException exception) {
            final Throwable cause = Objects.requireNonNullElse(exception.getCause(), exception);
            if (cause instanceof final Error error) {
                throw error;
            }
            return this.failed(mail, SmtpFailure.of(cause));
        } catch (final TimeoutException exception) {
            attempt.cancel(true);
            return this.failed(mail, new SmtpFailure(SmtpFailure.Kind.TRANSIENT,
                    "timeout after " + this.settings.tryTimeout()));
        } catch (final InterruptedException exception) {
            attempt.cancel(true);
            Thread.currentThread().interrupt();
            return Outcome.INTERRUPTED;
        }
        this.resume();
        return this.mark(mail, this.store.markSent(mail, this.clock.instant()), Outcome.SENT);
    }

    /**
     * Tells until when the delivery pauses because the mail server refused this server's setup.
     *
     * @return the end of the pause, {@code null} while not paused
     */
    @Nullable
    public Instant pausedUntil() {
        return this.pausedUntil;
    }

    /**
     * Stops taking mails and abandons the tries on their way; their mails keep their leases and go out again later.
     * Calling it again does nothing.
     */
    @Override
    public void close() {
        this.closed = true;
        this.tries.shutdownNow();
    }

    /**
     * Decides what becomes of a mail whose try failed.
     *
     * @param mail    the mail
     * @param failure what went wrong
     * @return what became of it
     */
    @NotNull
    private Outcome failed(@NotNull final ClaimedMail mail, @NotNull final SmtpFailure failure) {
        final Instant now = this.clock.instant();
        if (failure.kind() == SmtpFailure.Kind.PAUSE) {
            final Instant until = this.pause(now, failure);
            return this.mark(mail, this.store.release(mail, until, failure.text()), Outcome.PAUSED);
        }
        if (failure.permanent()) {
            LOGGER.warn("Mail {} ({}) was refused for good and is marked failed: {}.", mail.id(), mail.template(),
                    failure.text());
            return this.mark(mail, this.store.markFailed(mail, now, failure.text()), Outcome.FAILED);
        }
        if (mail.tries() >= this.settings.maxTries()) {
            LOGGER.warn("Mail {} ({}) is marked failed after {} tries: {}.", mail.id(), mail.template(),
                    mail.tries(), failure.text());
            return this.mark(mail, this.store.markFailed(mail, now, failure.text() + "; gave up after "
                    + mail.tries() + " tries"), Outcome.FAILED);
        }
        final Duration wait = this.settings.retryDelay(mail.tries());
        final Instant next = now.plus(wait);
        if (!next.isBefore(mail.expiresAt())) {
            LOGGER.warn("Mail {} ({}) could not be sent within its lifetime and is marked failed: {}.", mail.id(),
                    mail.template(), failure.text());
            return this.mark(mail, this.store.markFailed(mail, now, "expired: " + failure.text()), Outcome.FAILED);
        }
        LOGGER.info("Mail {} ({}) could not be sent and is tried again in {} s: {}.", mail.id(), mail.template(),
                wait.toSeconds(), failure.text());
        return this.mark(mail, this.store.retry(mail, next, failure.text()), Outcome.RETRY);
    }

    /**
     * Tells whether the delivery pauses now.
     *
     * @return {@code true} before the end of a pause
     */
    private boolean paused() {
        final Instant until = this.pausedUntil;
        return until != null && this.clock.instant().isBefore(until);
    }

    /**
     * Pauses the delivery after a refusal of this server's setup, longer with every pause in a row.
     *
     * @param now     the time
     * @param failure the refusal
     * @return the end of the pause
     */
    @NotNull
    private Instant pause(@NotNull final Instant now, @NotNull final SmtpFailure failure) {
        synchronized (this.pauseLock) {
            final Instant current = this.pausedUntil;
            if (current != null && now.isBefore(current)) {
                // Another worker already paused for the same cause.
                return current;
            }
            this.pauses++;
            final Instant until = now.plus(this.settings.retryDelay(this.pauses));
            this.pausedUntil = until;
            if (this.pauses == 1) {
                LOGGER.error("Mail sending is paused: the mail server refuses this server's own setup ({}), which no "
                        + "recipient causes. Check spring.mail.* and proposals.mail.from; every mail keeps waiting and "
                        + "sending resumes by itself once the server accepts again.", failure.text());
            }
            return until;
        }
    }

    /**
     * Ends the pauses after a mail went through.
     */
    private void resume() {
        if (this.pausedUntil == null) {
            return;
        }
        synchronized (this.pauseLock) {
            if (this.pauses > 0) {
                LOGGER.info("Mail sending resumed: the mail server accepts this server's mails again.");
            }
            this.pauses = 0;
            this.pausedUntil = null;
        }
    }

    /**
     * Reports a mark that found the lease taken over.
     *
     * @param mail    the mail
     * @param marked  whether the mark changed the row
     * @param outcome what the mark meant
     * @return {@code outcome}, or {@link Outcome#LEASE_LOST} if the row did not change
     */
    @NotNull
    private Outcome mark(@NotNull final ClaimedMail mail, final boolean marked, @NotNull final Outcome outcome) {
        if (marked) {
            return outcome;
        }
        LOGGER.warn("Mail {} ({}) took longer than proposals.mail.lease; another sender holds it now and may send it "
                + "again.", mail.id(), mail.template());
        return Outcome.LEASE_LOST;
    }

    /**
     * Writes the message as mail servers want it.
     *
     * @param mail     the mail
     * @param values   its values
     * @param rendered its texts
     * @return the message
     * @throws MessagingException if it cannot be written
     */
    @NotNull
    private MimeMessage message(@NotNull final ClaimedMail mail, @NotNull final Map<String, String> values,
                                @NotNull final RenderedMail rendered)
            throws MessagingException {
        final String domain = this.smtp.domain();
        final MimeBodyPart plain = new MimeBodyPart();
        plain.setText(rendered.plain(), StandardCharsets.UTF_8.name(), "plain");
        final MimeBodyPart html = new MimeBodyPart();
        html.setText(rendered.html(), StandardCharsets.UTF_8.name(), "html");
        final MimeMessage message = this.smtp.sender().createMimeMessage();
        message.setFrom(this.smtp.from());
        message.setRecipient(MimeMessage.RecipientType.TO, new InternetAddress(mail.recipient(), true));
        message.setSubject(rendered.subject(), StandardCharsets.UTF_8.name());
        message.setSentDate(Date.from(this.clock.instant()));
        message.setContent(new MimeMultipart("alternative", plain, html));
        message.setHeader("Content-Language", rendered.language());
        message.setHeader("Message-ID", "<" + mail.id() + "@" + domain + ">");
        if (mail.thread() != null) {
            final String thread = "<" + mail.thread() + "@" + domain + ">";
            message.setHeader("In-Reply-To", thread);
            message.setHeader("References", thread);
        }
        if (mail.listId() != null) {
            message.setHeader("List-Id", "<" + mail.listId() + "." + domain + ">");
        }
        final String unsubscribe = values.get("unsubscribe");
        if (unsubscribe != null) {
            message.setHeader("List-Unsubscribe", "<" + unsubscribe + ">");
            message.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
        }
        // Tells programs that answer by themselves, such as an absence note, not to.
        message.setHeader("Auto-Submitted", "auto-generated");
        message.setHeader("X-Auto-Response-Suppress", "All");
        return message;
    }
}
