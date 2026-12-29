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


package de.splatgames.aether.proposals.server.agent.token;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.DelegatedAccess;
import de.splatgames.aether.proposals.server.identity.registration.LinkTokens;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.setup.AgentTokenLifetime;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, lists, revokes and checks the tokens through which agents act for their person.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A token's secret is {@value #PREFIX} followed by 43 URL-safe characters (32 random bytes). Only its SHA-256
 *       hash is stored; the secret is returned once, by {@link #create}, and can never be read again.</li>
 *   <li>A person has at most {@value #MAX_UNREVOKED} tokens that are not revoked, and no two of them share a name
 *       (compared without case): the name is what the trail shows as the agent's name.</li>
 *   <li>{@link #authenticate} checks the token on every call, so a revoked or expired token is refused at the next
 *       request; so is every token of a disabled account.</li>
 *   <li>{@link #revokeAll} ends every token of a person after a password reset or change, signing out everywhere
 *       else or the account being disabled, so a token survives no takeover cleanup; enabling the account again does
 *       not bring them back.</li>
 *   <li>Creating and revoking are written to the security log, in the same transaction as the change.</li>
 * </ul>
 *
 * <p>Thread safety: stateless; safe for concurrent use. Two creations for one person at the same time are serialized
 * by a lock on the person's account row, so the name and count rules hold under concurrency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class AgentTokens implements DelegatedAccess {

    /**
     * How every token's secret starts, so a leaked one is recognizable as an Aether Proposals agent token.
     */
    @NotNull
    public static final String PREFIX = "apt_";

    /**
     * The longest token name, in characters.
     */
    public static final int MAX_NAME = 60;

    /**
     * The most tokens one person may hold that are not revoked.
     */
    public static final int MAX_UNREVOKED = 50;

    /**
     * How many characters of the secret the list shows.
     */
    private static final int HINT = 4;

    /**
     * The stored tokens.
     */
    @NotNull
    private final AgentTokenRows tokens;

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows accounts;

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
     * Bounds how long a token may live.
     */
    @NotNull
    private final AgentTokenLifetime lifetime;

    /**
     * Creates the service.
     *
     * @param tokens   the stored tokens
     * @param accounts the accounts
     * @param events   the security log
     * @param clock    tells the time
     * @param lifetime bounds how long a token may live
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentTokens(@NotNull final AgentTokenRows tokens,
                       @NotNull final AccountRows accounts,
                       @NotNull final SecurityEvents events,
                       @NotNull final Clock clock,
                       @NotNull final AgentTokenLifetime lifetime) {
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
    }

    /**
     * Creates a token for a person that expires at the given time, or after the default lifetime, and returns it with
     * its secret, which is never shown again. The same as {@link #create(Account, String, AgentTokenScope, Instant,
     * boolean)} with a token that expires.
     *
     * @param owner     the person the agent will act for
     * @param name      the name; see {@link #create(Account, String, AgentTokenScope, Instant, boolean)}
     * @param scope     what the token may do
     * @param expiresAt when it stops working, or {@code null} for {@link AgentTokenLifetime#DEFAULT_DAYS} days from
     *                  now (or the instance's maximum, if shorter)
     * @return the token and its secret
     * @throws NullPointerException if {@code owner} or {@code scope} is {@code null}
     * @throws ApiException as {@link #create(Account, String, AgentTokenScope, Instant, boolean)}
     */
    @NotNull
    @Transactional
    public CreatedAgentToken create(@NotNull final Account owner,
                                    @Nullable final String name,
                                    @NotNull final AgentTokenScope scope,
                                    @Nullable final Instant expiresAt) {
        return this.create(owner, name, scope, expiresAt, false);
    }

    /**
     * Creates a token for a person and returns it with its secret, which is never shown again.
     *
     * <p>Every token expires unless an administrator lifted the bound on token lifetimes
     * ({@link AgentTokenLifetime}) and the person asks for one that never does.
     *
     * @param owner        the person the agent will act for
     * @param name         the name, 1 to {@value #MAX_NAME} characters without control or invisible formatting
     *                     characters, after leading and trailing white space is removed
     * @param scope        what the token may do
     * @param expiresAt    when it stops working, or {@code null} for the default lifetime; must lie in the future and
     *                     within the instance's longest lifetime
     * @param neverExpires {@code true} for a token that works until it is revoked, which only an instance without a
     *                     bound on token lifetimes allows; {@code expiresAt} must then be {@code null}
     * @return the token and its secret
     * @throws NullPointerException if {@code owner} or {@code scope} is {@code null}
     * @throws ApiException {@code 422} if the name or expiry is invalid, the expiry lies beyond the instance's longest
     *                      lifetime, a token that never expires is not allowed, or the person holds
     *                      {@value #MAX_UNREVOKED} tokens already, {@code 409} ({@code agent-token-name-taken}) if
     *                      another token of the person that is not revoked has the name
     */
    @NotNull
    @Transactional
    public CreatedAgentToken create(@NotNull final Account owner,
                                    @Nullable final String name,
                                    @NotNull final AgentTokenScope scope,
                                    @Nullable final Instant expiresAt,
                                    final boolean neverExpires) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(scope, "scope");
        final String clean = checkName(name);
        final Instant now = this.now();
        final Instant expiry = this.expiry(now, expiresAt, neverExpires);
        // Serializes the creations of one person, so the name and count checks below see every committed token.
        if (this.accounts.lock(owner.id()).isEmpty()) {
            throw ApiException.unauthorized("Sign in first");
        }
        final Optional<AgentToken> same = this.tokens.findUnrevokedByName(owner.id(), clean);
        if (same.isPresent()) {
            throw ApiException.conflict(ProblemType.AGENT_TOKEN_NAME_TAKEN, "You already have a token named "
                    + same.get().name() + (same.get().live(now) ? "" : " (expired)") + "; choose another name or "
                    + "revoke that token first").with("token", same.get().id()).with("field", "name");
        }
        if (this.tokens.countUnrevoked(owner.id()) >= MAX_UNREVOKED) {
            throw ApiException.invalid("You hold " + MAX_UNREVOKED + " tokens that are not revoked, the most "
                    + "allowed; revoke one you no longer use first");
        }
        final String secret = PREFIX + LinkTokens.newToken();
        final AgentToken token = new AgentToken(UUID.randomUUID(), clean, scope,
                secret.substring(secret.length() - HINT), now,
                expiry, null, null);
        this.tokens.insert(owner.id(), token, LinkTokens.hash(secret));
        this.events.event(SecurityEventKind.AGENT_TOKEN_CREATED).self(owner).detail("token", token.id())
                .detail("name", token.name()).detail("scope", scope.code()).detail("expiresAt", token.expiresAt())
                .record();
        return new CreatedAgentToken(token, secret);
    }

    /**
     * Lists a person's tokens, newest first, revoked and expired ones included.
     *
     * @param owner the person
     * @return the tokens, never with their secrets
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AgentToken> list(@NotNull final Account owner) {
        return this.tokens.list(Objects.requireNonNull(owner, "owner").id());
    }

    /**
     * Revokes one of a person's tokens; the next call with it is refused. Revoking a revoked token changes nothing
     * and writes no second log entry.
     *
     * @param owner the person
     * @param id    the token's id
     * @return the token, revoked
     * @throws NullPointerException if an argument is {@code null}
     * @throws ApiException {@code 404} if the person has no such token
     */
    @NotNull
    @Transactional
    public AgentToken revoke(@NotNull final Account owner, @NotNull final UUID id) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(id, "id");
        final AgentToken token = this.tokens.lock(owner.id(), id)
                .orElseThrow(() -> ApiException.notFound("You have no token " + id));
        if (token.revokedAt() != null) {
            return token;
        }
        final Instant now = this.now();
        this.tokens.revoke(id, now);
        this.events.event(SecurityEventKind.AGENT_TOKEN_REVOKED).self(owner).detail("token", id)
                .detail("name", token.name()).detail("reason", "revoked-by-owner").record();
        return new AgentToken(token.id(), token.name(), token.scope(), token.hint(), token.createdAt(),
                token.expiresAt(), token.lastUsedAt(), now);
    }

    /**
     * Revokes every token of a person that is not revoked yet, after a step that cleans up a possible takeover, and
     * logs each with the reason. Runs in the caller's transaction.
     *
     * @param account the person
     * @param reason  why, for the security log
     * @return how many tokens were revoked
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    @Transactional
    public int revokeAll(@NotNull final Account account, @NotNull final Reason reason) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(reason, "reason");
        final List<AgentToken> revoked = this.tokens.revokeAll(account.id(), this.now());
        for (final AgentToken token : revoked) {
            this.events.event(SecurityEventKind.AGENT_TOKEN_REVOKED).subject(account).detail("token", token.id())
                    .detail("name", token.name()).detail("reason", reason.code()).record();
        }
        return revoked.size();
    }

    /**
     * Checks a token an agent presented and records that it was used.
     *
     * @param secret the token as sent, or {@code null}
     * @return the token and its person, or empty if the token is unknown, revoked or expired, or its person's account
     *     is gone or disabled
     */
    @NotNull
    public Optional<AgentCredential> authenticate(@Nullable final String secret) {
        if (secret == null || !secret.startsWith(PREFIX)) {
            return Optional.empty();
        }
        final Instant now = this.now();
        final Optional<AgentTokenRows.Owned> found = this.tokens.findByHash(LinkTokens.hash(secret));
        if (found.isEmpty() || !found.get().token().live(now)) {
            return Optional.empty();
        }
        final Optional<Account> account = this.accounts.findById(found.get().account()).filter(Account::active);
        if (account.isEmpty()) {
            return Optional.empty();
        }
        this.tokens.touch(found.get().token().id(), now);
        return Optional.of(new AgentCredential(account.get(), found.get().token()));
    }

    /**
     * Works out when a new token expires and checks it against the instance's longest lifetime.
     *
     * @param now          the current time
     * @param expiresAt    the expiry asked for, or {@code null} for the default
     * @param neverExpires whether a token that never expires is asked for
     * @return the expiry to the microsecond, or {@code null} for a token that never expires
     * @throws ApiException {@code 422} if the expiry is not in the future or too far away, or a token that never
     *                      expires is asked for where none is allowed or together with an expiry
     */
    @Nullable
    private Instant expiry(@NotNull final Instant now, @Nullable final Instant expiresAt, final boolean neverExpires) {
        final Optional<Duration> max = this.lifetime.max();
        if (neverExpires) {
            if (expiresAt != null) {
                throw ApiException.invalid("Give either an expiry or a token that never expires, not both")
                        .with("field", "neverExpires");
            }
            if (max.isPresent()) {
                throw ApiException.invalid("This instance lets a token live at most " + max.get().toDays()
                        + " days; choose an expiry").with("field", "neverExpires")
                        .with("maxLifetimeDays", max.get().toDays());
            }
            return null;
        }
        if (expiresAt == null) {
            return now.plus(this.lifetime.defaultLifetime());
        }
        if (!expiresAt.isAfter(now)) {
            throw ApiException.invalid("The expiry " + expiresAt + " is not in the future; leave it out for a token "
                    + "that lives " + this.lifetime.defaultLifetime().toDays() + " days").with("field", "expiresAt");
        }
        if (max.isPresent() && expiresAt.isAfter(now.plus(max.get()))) {
            throw ApiException.invalid("This instance lets a token live at most " + max.get().toDays() + " days; "
                    + "choose an expiry before " + now.plus(max.get())).with("field", "expiresAt")
                    .with("maxLifetimeDays", max.get().toDays());
        }
        return expiresAt.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Checks and cleans a token name.
     *
     * @param name the name as given, or {@code null}
     * @return the name without leading and trailing white space
     * @throws ApiException {@code 422} if it is missing, too long or contains control or invisible formatting
     *                      characters
     */
    @NotNull
    private static String checkName(@Nullable final String name) {
        final String clean = name == null ? "" : name.strip();
        if (clean.isEmpty()) {
            throw ApiException.invalid("Give the token a name, such as the agent that will use it")
                    .with("field", "name");
        }
        if (clean.codePointCount(0, clean.length()) > MAX_NAME) {
            throw ApiException.invalid("The name is longer than " + MAX_NAME + " characters")
                    .with("field", "name");
        }
        if (clean.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid("The name contains a control character; use letters, digits and spaces")
                    .with("field", "name");
        }
        // Direction overrides and zero-width characters would let two names look alike or one read backwards.
        if (clean.codePoints().anyMatch(point -> Character.getType(point) == Character.FORMAT)) {
            throw ApiException.invalid("The name contains an invisible formatting character, such as a direction "
                    + "mark or a zero-width space; use letters, digits and spaces").with("field", "name");
        }
        return clean;
    }

    /**
     * Returns the current time at the precision the database keeps.
     *
     * @return now, to the microsecond
     */
    @NotNull
    private Instant now() {
        return this.clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
