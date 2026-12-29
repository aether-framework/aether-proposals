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

package de.splatgames.aether.proposals.server.identity.account;

import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates and changes accounts.
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>A username and an e-mail address belong to at most one account; the database's unique constraints decide a
 *       race, and the loser gets {@code 409} with {@link ProblemType#USERNAME_TAKEN} or
 *       {@link ProblemType#EMAIL_TAKEN}.</li>
 *   <li>Once the instance has an administrator, it always keeps at least one active administrator: every change of a
 *       role or a state holds the administrators' lock, so two administrators cannot demote each other at the same
 *       time.</li>
 *   <li>A changed password or a disabled account ends the account's other sessions (all of them for a disabled
 *       account).</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use; the database serializes what has to be.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Accounts {

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * Hashes passwords.
     */
    @NotNull
    private final PasswordEncoder encoder;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Holds the administrators' lock.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Ends sessions.
     */
    @NotNull
    private final AccountSessions sessions;

    /**
     * Slows down guessing the current password.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * The clock accounts are stamped with.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param rows     the accounts
     * @param encoder  hashes passwords
     * @param events   the security log
     * @param settings holds the administrators' lock
     * @param sessions ends sessions
     * @param throttle slows down guessing the current password
     * @param clock    the clock accounts are stamped with
     * @throws NullPointerException if an argument is {@code null}
     */
    public Accounts(@NotNull final AccountRows rows,
                    @NotNull final PasswordEncoder encoder,
                    @NotNull final SecurityEvents events,
                    @NotNull final InstanceSettings settings,
                    @NotNull final AccountSessions sessions,
                    @NotNull final SignInThrottle throttle,
                    @NotNull final Clock clock) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.events = Objects.requireNonNull(events, "events");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Creates an account and logs it.
     *
     * @param request what the account is made of
     * @return the stored account
     * @throws NullPointerException if {@code request} is {@code null}
     * @throws ApiException         with status 422 if a value breaks a rule, 409 with
     *                              {@link ProblemType#USERNAME_TAKEN} or {@link ProblemType#EMAIL_TAKEN} if the
     *                              username or the address is taken
     */
    @NotNull
    @Transactional
    public Account create(@NotNull final NewAccount request) {
        Objects.requireNonNull(request, "request");
        final String username = AccountRules.requireUsername(request.username());
        final String displayName = AccountRules.requireDisplayName(request.displayName());
        final String email = AccountRules.email(request.email());
        String hash = request.passwordHash();
        if (hash == null && request.password() != null) {
            hash = this.encoder.encode(AccountRules.requirePassword(request.password(), username));
        }
        if (this.rows.usernameTaken(username)) {
            throw usernameTaken(username);
        }
        if (email != null && this.rows.findByEmail(email).isPresent()) {
            throw emailTaken();
        }
        final Account account = new Account(UUID.randomUUID(), username, displayName, email, hash, request.role(),
                AccountState.ACTIVE, this.clock.instant(), null, 0);
        try {
            this.rows.insert(account);
        } catch (final DuplicateKeyException exception) {
            // A concurrent insert won. The transaction is aborted now, so the constraint's name tells which value.
            final String message = String.valueOf(exception.getMostSpecificCause().getMessage());
            throw message.contains("uq_account_username") ? usernameTaken(username) : emailTaken();
        }
        this.events.event(SecurityEventKind.ACCOUNT_CREATED).subject(account).detail("how", request.how())
                .detail("role", request.role()).record();
        return account;
    }

    /**
     * Returns a free username based on a text, such as a provider's preferred username: the text made valid, with a
     * number added while it is taken.
     *
     * @param text the text
     * @return a valid username no account has at the time of the call
     */
    @NotNull
    @Transactional(readOnly = true)
    public String freeUsername(@Nullable final String text) {
        final String base = AccountRules.usernameFrom(text);
        if (!this.rows.usernameTaken(base)) {
            return base;
        }
        for (int number = 2; ; number++) {
            final String suffix = "-" + number;
            final String candidate = base.substring(0, Math.min(base.length(), AccountRules.MAX_USERNAME
                    - suffix.length())) + suffix;
            if (!this.rows.usernameTaken(candidate)) {
                return candidate;
            }
        }
    }

    /**
     * Changes an account's display name.
     *
     * @param account     the account
     * @param displayName the new name
     * @return the changed account
     * @throws ApiException with status 422 if the name breaks a rule, 404 if the account is gone
     */
    @NotNull
    @Transactional
    public Account changeDisplayName(@NotNull final Account account, @Nullable final String displayName) {
        final String name = AccountRules.requireDisplayName(displayName);
        if (this.rows.updateDisplayName(account.id(), name) == 0) {
            throw ApiException.notFound("The account no longer exists");
        }
        return this.require(account.id());
    }

    /**
     * Changes an account's password, after checking the current one, and ends the account's other sessions.
     *
     * @param account   the account
     * @param current   the current password; ignored for an account without one
     * @param next      the new password
     * @param address   the client's address, for the throttle
     * @param sessionId the id of the session that stays signed in, or {@code null} to end all
     * @throws ApiException with status 403 and {@link ProblemType#WRONG_PASSWORD} if the current password is wrong,
     *                      422 if the new one breaks a rule, 429 after too many wrong passwords
     */
    @Transactional
    public void changePassword(@NotNull final Account account,
                               @Nullable final String current,
                               @Nullable final String next,
                               @Nullable final String address,
                               @Nullable final String sessionId) {
        final Duration wait = this.throttle.wait(account.username(), address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many wrong passwords; try again in "
                    + SignInThrottle.words(wait), wait);
        }
        final Account stored = this.rows.lock(account.id())
                .orElseThrow(() -> ApiException.notFound("The account no longer exists"));
        if (stored.passwordHash() != null && (current == null
                || !this.encoder.matches(current, stored.passwordHash()))) {
            this.throttle.failed(stored.username(), address);
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(stored).detail("method", "password")
                    .detail("purpose", "change-password").recordAlone();
            throw ApiException.forbidden(ProblemType.WRONG_PASSWORD, "The current password is not right");
        }
        final String password = AccountRules.requirePassword(next, stored.username());
        this.rows.updatePassword(stored.id(), this.encoder.encode(password));
        final int ended = sessionId == null ? this.sessions.endAll(stored.username())
                : this.sessions.endOthers(stored.username(), sessionId);
        this.sessions.revokeDelegated(stored, DelegatedAccess.Reason.PASSWORD_CHANGED);
        this.events.event(SecurityEventKind.PASSWORD_CHANGED).self(stored).detail("sessionsEnded", ended).record();
    }

    /**
     * Changes another account's role or state, as an administrator.
     *
     * @param actor    the administrator
     * @param username the account to change
     * @param role     the new role, or {@code null} to keep it
     * @param state    the new state, or {@code null} to keep it
     * @param version  the version the change is based on, or {@code null} to change whatever is stored
     * @return the changed account
     * @throws ApiException with status 403 if the actor is no administrator, 404 if the account does not exist, 409
     *                      with {@link ProblemType#VERSION_CONFLICT} if it changed in the meantime, 409 with
     *                      {@link ProblemType#LAST_ADMINISTRATOR} if no active administrator with a way to sign in
     *                      would be left
     */
    @NotNull
    @Transactional
    public Account change(@NotNull final Account actor,
                          @NotNull final String username,
                          @Nullable final InstanceRole role,
                          @Nullable final AccountState state,
                          @Nullable final Long version) {
        this.settings.lock(InstanceSettings.ADMINISTRATORS_LOCK);
        final Account current = this.rows.findByUsername(actor.username()).filter(Account::administrator)
                .orElseThrow(() -> ApiException.forbidden("Only administrators of the instance may do this"));
        final Account target = this.rows.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no account " + username));
        if (version != null && version != target.version()) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The account " + username + " was changed in "
                    + "the meantime (version " + target.version() + ", expected " + version + "); reload it");
        }
        final InstanceRole newRole = role == null ? target.role() : role;
        final AccountState newState = state == null ? target.state() : state;
        if (newRole == target.role() && newState == target.state()) {
            return target;
        }
        final boolean losesAdministration = target.administrator()
                && (newRole != InstanceRole.ADMINISTRATOR || newState != AccountState.ACTIVE);
        if (losesAdministration && this.rows.countUsableAdministratorsExcept(target.id()) == 0) {
            throw ApiException.conflict(ProblemType.LAST_ADMINISTRATOR, "The instance would have no active "
                    + "administrator left; make another account administrator first");
        }
        if (this.rows.updateRoleAndState(target.id(), newRole, newState, target.version()) == 0) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The account " + username + " was changed in "
                    + "the meantime; reload it");
        }
        if (newRole != target.role()) {
            this.events.event(SecurityEventKind.ROLE_CHANGED).actor(current).subject(target)
                    .detail("from", target.role()).detail("to", newRole).record();
        }
        if (newState != target.state()) {
            final int ended = newState == AccountState.DISABLED ? this.sessions.endAll(target.username()) : 0;
            if (newState == AccountState.DISABLED) {
                this.sessions.revokeDelegated(target, DelegatedAccess.Reason.ACCOUNT_DISABLED);
            }
            this.events.event(newState == AccountState.DISABLED ? SecurityEventKind.ACCOUNT_DISABLED
                    : SecurityEventKind.ACCOUNT_ENABLED).actor(current).subject(target)
                    .detail("sessionsEnded", newState == AccountState.DISABLED ? ended : null).record();
        }
        return this.require(target.id());
    }

    /**
     * Reads an account that must exist.
     *
     * @param id the account's id
     * @return the account
     * @throws ApiException with status 404 if it is gone
     */
    @NotNull
    private Account require(@NotNull final UUID id) {
        return this.rows.findById(id).orElseThrow(() -> ApiException.notFound("The account no longer exists"));
    }

    /**
     * Returns the refusal of a taken username.
     *
     * @param username the username
     * @return the exception
     */
    @NotNull
    private static ApiException usernameTaken(@NotNull final String username) {
        return ApiException.conflict(ProblemType.USERNAME_TAKEN, "The username " + username + " is taken; choose "
                + "another one");
    }

    /**
     * Returns the refusal of a taken address.
     *
     * @return the exception
     */
    @NotNull
    private static ApiException emailTaken() {
        return ApiException.conflict(ProblemType.EMAIL_TAKEN, "Another account has this e-mail address");
    }
}
