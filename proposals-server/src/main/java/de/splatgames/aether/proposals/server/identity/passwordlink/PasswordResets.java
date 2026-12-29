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

package de.splatgames.aether.proposals.server.identity.passwordlink;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountRules;
import de.splatgames.aether.proposals.server.identity.account.AccountSessions;
import de.splatgames.aether.proposals.server.identity.account.DelegatedAccess;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMailer;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Resets forgotten passwords through a link sent by mail.
 *
 * <h2>Asking</h2>
 * {@link #request} answers the same for every address. Before the answer it only checks what does not depend on the
 * address (the instance can send mail and has a public address, the address is well-formed, the client is not over
 * its limit); everything that does (finding the account, storing the link, the mail) runs afterwards on a worker
 * thread, so neither the answer nor its timing tells whether the address has an account. An address without an active
 * account gets no mail. An account gets at most one reset mail per {@link #COOL_DOWN} while its last link is unused,
 * so asking many times does not flood its mailbox.
 *
 * <h2>Resetting</h2>
 * {@link #confirm} redeems the link once, sets the new password, deletes the account's other reset links and ends
 * every session of the account. It does not sign in: the next sign-in still asks for the second factor.
 *
 * <h2>Thread safety</h2>
 * Safe from any thread; the worker runs requests one or two at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PasswordResets {

    /**
     * The shortest time between two reset mails to one account while the earlier link is unused.
     */
    @NotNull
    public static final Duration COOL_DOWN = Duration.ofMinutes(2);

    /**
     * The most requests waiting for the worker; beyond it, requests are refused for a while.
     */
    private static final int QUEUE = 256;

    /**
     * The log of the server.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(PasswordResets.class);

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * The links.
     */
    @NotNull
    private final PasswordLinks links;

    /**
     * The mailer and whether mail works.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * The public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Holds back floods from one client.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * Hashes the new password.
     */
    @NotNull
    private final PasswordEncoder encoder;

    /**
     * Ends the sessions of an account whose password was reset.
     */
    @NotNull
    private final AccountSessions sessions;

    /**
     * The database, for the lock per address.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Runs the worker's part in a transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * The worker.
     */
    @NotNull
    private final ThreadPoolExecutor worker;

    /**
     * Creates the service.
     *
     * @param rows         the accounts
     * @param links        the links
     * @param registration the mailer and whether mail works
     * @param settings     the public address
     * @param throttle     holds back floods from one client
     * @param encoder      hashes the new password
     * @param sessions     ends the sessions of an account whose password was reset
     * @param jdbc         the database
     * @param events       the security log
     * @param clock        tells the time
     * @param transactions runs the worker's part in a transaction
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public PasswordResets(@NotNull final AccountRows rows,
                          @NotNull final PasswordLinks links,
                          @NotNull final RegistrationSettings registration,
                          @NotNull final InstanceSettings settings,
                          @NotNull final SignInThrottle throttle,
                          @NotNull final PasswordEncoder encoder,
                          @NotNull final AccountSessions sessions,
                          @NotNull final JdbcClient jdbc,
                          @NotNull final SecurityEvents events,
                          @NotNull final Clock clock,
                          @NotNull final PlatformTransactionManager transactions) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.links = Objects.requireNonNull(links, "links");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.worker = new ThreadPoolExecutor(1, 2, 1, TimeUnit.MINUTES, new ArrayBlockingQueue<>(QUEUE),
                Thread.ofPlatform().daemon().name("password-reset-", 0).factory());
        this.worker.allowCoreThreadTimeOut(true);
    }

    /**
     * Asks for a reset link for an address. Answers the same whether or not the address has an account; the link is
     * mailed after the answer.
     *
     * @param email    the address as typed
     * @param language the language of the mail
     * @param address  the client's address, for the throttle
     * @throws ApiException with status 409 and {@link ProblemType#MAIL_UNAVAILABLE} if the instance cannot send mail,
     *                      409 with {@link ProblemType#PUBLIC_ADDRESS_MISSING} if it has no public address, 422 if the
     *                      address is not one, 429 after too many requests from the client or while the worker is
     *                      busy
     */
    public void request(@Nullable final String email, @NotNull final Locale language, @Nullable final String address) {
        Objects.requireNonNull(language, "language");
        final ConfirmationMailer mailer = this.registration.requireMailer("resetting a password needs; ask an "
                + "administrator");
        this.settings.requirePublicAddress("Password reset links");
        final String normalized = AccountRules.requireEmail(email);
        final Duration wait = this.throttle.request("password-reset", address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many password resets from here; try again in "
                    + SignInThrottle.words(wait), wait);
        }
        try {
            this.worker.execute(new Delivery(normalized, language, mailer));
        } catch (final RejectedExecutionException busy) {
            throw ApiException.tooManyRequests("Too many password resets right now; try again in a minute",
                    Duration.ofMinutes(1));
        }
    }

    /**
     * Makes a password reset link for an account on an administrator's behalf, for a person who forgot the password.
     *
     * <p>With a mail server, the link goes to the account's address and is not returned; without one, or when the
     * account has no address, it is returned once for the administrator to pass on. A new link replaces the
     * account's earlier reset link, and the current password keeps working until the link is used. The cool-down of
     * {@link #request} does not apply: an administrator asks on purpose. The caller has checked that the actor is an
     * administrator who confirmed recently.</p>
     *
     * @param actor    the administrator
     * @param username the account's username
     * @param language the language of the mail
     * @return the account, the link when it was not mailed, its expiry and whether it was mailed
     * @throws ApiException 404 when there is no such account, 409 when it is disabled, and 409 when the instance has
     *                      no public address for the link
     */
    @NotNull
    @Transactional
    public Sent makeFor(@NotNull final Account actor, @NotNull final String username, @NotNull final Locale language) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(language, "language");
        final Account found = this.rows.findByUsername(Objects.requireNonNull(username, "username"))
                .orElseThrow(() -> ApiException.notFound("There is no account " + username));
        final Account account = this.rows.lock(found.id())
                .orElseThrow(() -> ApiException.notFound("There is no account " + username));
        if (!account.active()) {
            throw ApiException.conflict("The account " + username + " is disabled; enable it first");
        }
        final PasswordLinks.Issued issued = this.links.issue(account, PasswordLinkPurpose.RESET);
        final String email = account.email();
        final boolean mailed = email != null && this.registration.mailer().map(mailer -> {
            mailer.send(new ConfirmationMail(ConfirmationMail.Kind.RESET_PASSWORD, email, issued.link(),
                    issued.expiresAt(), language));
            return Boolean.TRUE;
        }).orElse(Boolean.FALSE);
        this.events.event(SecurityEventKind.PASSWORD_RESET_LINK_CREATED).actor(actor).subject(account)
                .detail("mailed", mailed).detail("replaced", issued.replaced()).record();
        return new Sent(account, mailed ? null : issued.link(), issued.expiresAt(), mailed);
    }

    /**
     * Sets a new password with a reset link.
     *
     * @param token    the token from the link
     * @param password the new password
     * @throws ApiException with status 404 and {@link ProblemType#LINK_UNKNOWN}, 410 with {@link ProblemType#LINK_USED}
     *                      or {@link ProblemType#LINK_EXPIRED} for a link that does not work (also when the account was
     *                      disabled meanwhile), 422 if the password breaks a rule; the link stays usable after a 422
     */
    @Transactional
    public void confirm(@Nullable final String token, @Nullable final String password) {
        final UUID id = this.links.redeem(token, PasswordLinkPurpose.RESET);
        final Account account = this.rows.lock(id).filter(Account::active).orElseThrow(() -> ApiException.gone(
                ProblemType.LINK_EXPIRED, "This link no longer works; the account is disabled"));
        final String checked = AccountRules.requirePassword(password, account.username());
        this.rows.updatePassword(account.id(), this.encoder.encode(checked));
        this.links.forget(account, PasswordLinkPurpose.RESET);
        final int ended = this.sessions.endAll(account.username());
        this.sessions.revokeDelegated(account, DelegatedAccess.Reason.PASSWORD_RESET);
        this.events.event(SecurityEventKind.PASSWORD_RESET).subject(account).detail("sessionsEnded", ended).record();
    }

    /**
     * Stops the worker, letting waiting requests finish for a few seconds.
     *
     * @throws InterruptedException if interrupted while waiting
     */
    @PreDestroy
    public void stop() throws InterruptedException {
        this.worker.shutdown();
        if (!this.worker.awaitTermination(5, TimeUnit.SECONDS)) {
            this.worker.shutdownNow();
        }
    }

    /**
     * Does the part of a request that depends on the address, in a transaction of its own.
     *
     * @param email    the address, normalized
     * @param language the language of the mail
     * @param mailer   the mailer
     */
    private void deliver(@NotNull final String email,
                         @NotNull final Locale language,
                         @NotNull final ConfirmationMailer mailer) {
        this.jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param("password-reset:" + email)
                .query(Object.class).optional();
        final Optional<Account> account = this.rows.findByEmail(email).filter(Account::active);
        if (account.isEmpty()
                || this.links.issuedSince(account.get(), PasswordLinkPurpose.RESET,
                this.clock.instant().minus(COOL_DOWN))) {
            return;
        }
        final PasswordLinks.Issued issued = this.links.issue(account.get(), PasswordLinkPurpose.RESET);
        mailer.send(new ConfirmationMail(ConfirmationMail.Kind.RESET_PASSWORD, email, issued.link(),
                issued.expiresAt(), language));
        this.events.event(SecurityEventKind.PASSWORD_RESET_REQUESTED).subject(account.get()).record();
    }

    /**
     * One request's part after the answer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Delivery implements Runnable {

        /**
         * The address, normalized.
         */
        @NotNull
        private final String email;

        /**
         * The language of the mail.
         */
        @NotNull
        private final Locale language;

        /**
         * The mailer.
         */
        @NotNull
        private final ConfirmationMailer mailer;

        /**
         * Creates the task.
         *
         * @param email    the address, normalized
         * @param language the language of the mail
         * @param mailer   the mailer
         */
        Delivery(@NotNull final String email,
                 @NotNull final Locale language,
                 @NotNull final ConfirmationMailer mailer) {
            this.email = email;
            this.language = language;
            this.mailer = mailer;
        }

        /**
         * Runs the part in a transaction; a failure is logged without the address, and the person may ask again.
         */
        @Override
        public void run() {
            try {
                PasswordResets.this.transactions.executeWithoutResult(
                        status -> PasswordResets.this.deliver(this.email, this.language, this.mailer));
            } catch (final RuntimeException exception) {
                LOGGER.warn("A password reset link could not be stored or mailed; the person can ask again",
                        exception);
            }
        }
    }

    /**
     * A reset link an administrator made.
     *
     * @param account   the account
     * @param link      the link, or {@code null} when it was mailed
     * @param expiresAt when the link stops working
     * @param mailed    whether the link went out by mail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sent(@NotNull Account account, @Nullable URI link, @NotNull Instant expiresAt, boolean mailed) {

        /**
         * Checks the parts.
         *
         * @param account   the account
         * @param link      the link, or {@code null} when it was mailed
         * @param expiresAt when the link stops working
         * @param mailed    whether the link went out by mail
         * @throws NullPointerException when the account or the expiry is {@code null}
         */
        public Sent {
            Objects.requireNonNull(account, "account");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }

        /**
         * Names the account and the way of delivery, never the link, which works as a password.
         *
         * @return the text
         */
        @NotNull
        @Override
        public String toString() {
            return "PasswordResets.Sent[" + this.account.username() + ", mailed=" + this.mailed + "]";
        }
    }
}
