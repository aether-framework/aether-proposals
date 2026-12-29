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
package de.splatgames.aether.proposals.server.identity.account.emailchange;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountRules;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMailer;
import de.splatgames.aether.proposals.server.identity.registration.LinkTokens;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Changes the e-mail address of an account once the new address is confirmed.
 *
 * <h2>Asking</h2>
 * {@link #request} checks the address, stores a pending change with the hash of a fresh token (replacing an earlier
 * one) and puts a mail with the link into the outbox, addressed to the new address. The account keeps its old address
 * until then.
 *
 * <h2>Confirming</h2>
 * {@link #confirm} takes the token from the link. It works only for the account that asked, so a link forwarded to
 * somebody else changes nothing; the address must still be free, and the link must not have expired.
 *
 * <h2>Thread safety</h2>
 * Safe from any thread; each step runs in one transaction and locks the pending row it changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class EmailChanges {

    /**
     * How long a confirmation link works.
     */
    @NotNull
    public static final Duration LIFETIME = Duration.ofHours(24);

    /**
     * The page of the web application that confirms the change; the token follows after {@code #}.
     */
    @NotNull
    public static final String PAGE = "/confirm-email";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * The instance's public address, for the link.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The mailer and whether mail works.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param jdbc         the database
     * @param rows         the accounts
     * @param settings     the instance's settings
     * @param registration the mailer and whether mail works
     * @param events       the security log
     * @param clock        the clock
     */
    public EmailChanges(@NotNull final JdbcClient jdbc, @NotNull final AccountRows rows,
                        @NotNull final InstanceSettings settings, @NotNull final RegistrationSettings registration,
                        @NotNull final SecurityEvents events, @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells the change an account waits for, if it has one that has not expired.
     *
     * @param account the account
     * @return the pending change
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<Pending> pending(@NotNull final Account account) {
        Objects.requireNonNull(account, "account");
        return this.jdbc.sql("SELECT email, expires_at FROM email_change WHERE account_id = ? AND expires_at > ?")
                .param(account.id()).param(Timestamp.from(this.clock.instant()))
                .query((row, number) -> new Pending(row.getString("email"), row.getTimestamp("expires_at").toInstant()))
                .optional();
    }

    /**
     * Asks to change an account's address: stores the pending change and mails the link to the new address.
     *
     * @param account  the account
     * @param email    the new address as typed
     * @param language the language of the mail
     * @return the pending change
     * @throws ApiException with status 422 if the address is missing, malformed or already the account's, 409 with
     *                      {@link ProblemType#EMAIL_TAKEN} if another account has it, 409 with
     *                      {@link ProblemType#MAIL_UNAVAILABLE} without a mail server or with
     *                      {@link ProblemType#PUBLIC_ADDRESS_MISSING} without a public address for the link
     */
    @NotNull
    @Transactional
    public Pending request(@NotNull final Account account, @Nullable final String email,
                           @NotNull final Locale language) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(language, "language");
        final String address = AccountRules.requireEmail(email);
        if (address.equals(account.email())) {
            throw ApiException.invalid("This is the account's address already");
        }
        if (this.rows.findByEmail(address).isPresent()) {
            throw ApiException.conflict(ProblemType.EMAIL_TAKEN, "Another account has this address");
        }
        final ConfirmationMailer mailer = this.registration.requireMailer("confirming a new address needs; ask an "
                + "administrator");
        final URI base = this.settings.requirePublicAddress("Address changes");
        final String token = LinkTokens.newToken();
        final Instant now = this.clock.instant();
        final Instant expires = now.plus(LIFETIME);
        this.jdbc.sql("INSERT INTO email_change (account_id, email, token_hash, created_at, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?) ON CONFLICT (account_id) DO UPDATE SET email = excluded.email, "
                        + "token_hash = excluded.token_hash, created_at = excluded.created_at, "
                        + "expires_at = excluded.expires_at")
                .param(account.id()).param(address).param(LinkTokens.hash(token)).param(Timestamp.from(now))
                .param(Timestamp.from(expires)).update();
        mailer.send(new ConfirmationMail(ConfirmationMail.Kind.CONFIRM_EMAIL_CHANGE, address,
                URI.create(base + PAGE + "#" + token), expires, language));
        this.events.event(SecurityEventKind.EMAIL_CHANGE_REQUESTED).self(account).detail("domain", domain(address))
                .record();
        return new Pending(address, expires);
    }

    /**
     * Drops the change an account waits for; its link stops working.
     *
     * @param account the account
     * @return {@code true} if there was one
     */
    @Transactional
    public boolean cancel(@NotNull final Account account) {
        Objects.requireNonNull(account, "account");
        return this.jdbc.sql("DELETE FROM email_change WHERE account_id = ?").param(account.id()).update() > 0;
    }

    /**
     * Confirms a change from its link's token and gives the account its new address.
     *
     * @param account the signed-in account, which must be the one that asked
     * @param token   the token from the link
     * @return the new address
     * @throws ApiException with status 404 and {@link ProblemType#LINK_UNKNOWN} for a token that is unknown,
     *                      replaced or of another account, 410 with {@link ProblemType#LINK_EXPIRED} for an expired
     *                      one, 409 with {@link ProblemType#EMAIL_TAKEN} if another account took the address meanwhile
     */
    @NotNull
    @Transactional
    public String confirm(@NotNull final Account account, @Nullable final String token) {
        Objects.requireNonNull(account, "account");
        final Stored stored = this.jdbc.sql("SELECT account_id, email, expires_at FROM email_change "
                        + "WHERE token_hash = ? FOR UPDATE")
                .param(LinkTokens.hash(token))
                .query((row, number) -> new Stored(row.getObject("account_id", UUID.class), row.getString("email"),
                        row.getTimestamp("expires_at").toInstant()))
                .optional()
                .filter(found -> found.accountId().equals(account.id()))
                .orElseThrow(() -> ApiException.notFound(ProblemType.LINK_UNKNOWN, "This link is not known for "
                        + "this account; it may be cut off, replaced by a newer one, or meant for another account"));
        if (!this.clock.instant().isBefore(stored.expiresAt())) {
            throw ApiException.gone(ProblemType.LINK_EXPIRED, "This link has expired; ask for a new one");
        }
        if (this.rows.findByEmail(stored.email()).isPresent()) {
            throw ApiException.conflict(ProblemType.EMAIL_TAKEN, "Another account took this address meanwhile");
        }
        try {
            this.rows.updateEmail(account.id(), stored.email());
        } catch (final DuplicateKeyException exception) {
            throw ApiException.conflict(ProblemType.EMAIL_TAKEN, "Another account took this address meanwhile");
        }
        this.jdbc.sql("DELETE FROM email_change WHERE account_id = ?").param(account.id()).update();
        this.events.event(SecurityEventKind.EMAIL_CHANGED).self(account).detail("domain", domain(stored.email()))
                .record();
        return stored.email();
    }

    /**
     * Changes another account's address on an administrator's word, without a confirmation mail: the way to fix an
     * address on a server that sends no mail, or one with a typo. Links that went to the old address (a waiting
     * address change, unused set-up and reset links) stop working, so they cannot be used by whoever reads that box.
     * The caller has checked that the actor is an administrator who confirmed recently.
     *
     * @param actor    the administrator
     * @param username the account
     * @param email    the new address, as entered
     * @param version  the version of the account the change is based on, or {@code null} to change whatever is stored
     * @return the changed account
     * @throws ApiException with status 404 if there is no such account, 422 naming the field {@code email} if the
     *                      address is missing or no address, 409 with {@link ProblemType#EMAIL_TAKEN} naming the field
     *                      if another account has it, 409 with {@link ProblemType#VERSION_CONFLICT} if the account
     *                      changed meanwhile
     */
    @NotNull
    @Transactional
    public Account changeByAdministrator(@NotNull final Account actor, @NotNull final String username,
                                         @Nullable final String email, @Nullable final Long version) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(username, "username");
        final Account found = this.rows.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no account " + username));
        final Account target = this.rows.lock(found.id())
                .orElseThrow(() -> ApiException.notFound("There is no account " + username));
        final String address;
        try {
            address = AccountRules.requireEmail(email);
        } catch (final ApiException exception) {
            throw exception.with("field", "email");
        }
        if (version != null && version != target.version()) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The account " + username + " was changed in "
                    + "the meantime (version " + target.version() + ", expected " + version + "); reload it");
        }
        if (address.equals(target.email())) {
            return target;
        }
        if (this.rows.findByEmail(address).isPresent()) {
            throw ApiException.conflict(ProblemType.EMAIL_TAKEN, "Another account has this address")
                    .with("field", "email");
        }
        try {
            if (this.rows.updateEmail(target.id(), address, target.version()) == 0) {
                throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The account " + username + " was changed "
                        + "in the meantime; reload it");
            }
        } catch (final DuplicateKeyException exception) {
            throw ApiException.conflict(ProblemType.EMAIL_TAKEN, "Another account took this address meanwhile")
                    .with("field", "email");
        }
        this.jdbc.sql("DELETE FROM email_change WHERE account_id = ?").param(target.id()).update();
        final int links = this.jdbc.sql("DELETE FROM password_link WHERE account_id = ? AND used_at IS NULL")
                .param(target.id()).update();
        this.events.event(SecurityEventKind.EMAIL_CHANGED).actor(actor).subject(target)
                .detail("domain", domain(address)).detail("linksEnded", links).record();
        return this.rows.findById(target.id()).orElseThrow();
    }

    /**
     * Gives the domain of an address, the only part the security log keeps.
     *
     * @param address the address
     * @return the part after the last {@code @}
     */
    @NotNull
    private static String domain(@NotNull final String address) {
        return address.substring(address.lastIndexOf('@') + 1);
    }

    /**
     * A change that waits for its confirmation.
     *
     * @param email     the new address
     * @param expiresAt when the link stops working
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pending(@NotNull String email, @NotNull Instant expiresAt) {

        /**
         * Checks the values.
         *
         * @param email     the new address
         * @param expiresAt when the link stops working
         */
        public Pending {
            Objects.requireNonNull(email, "email");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }
    }

    /**
     * A stored change, as read for its confirmation.
     *
     * @param accountId the account that asked
     * @param email     the new address
     * @param expiresAt when the link stops working
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stored(@NotNull UUID accountId, @NotNull String email, @NotNull Instant expiresAt) {
    }
}
