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
import de.splatgames.aether.proposals.server.identity.registration.LinkTokens;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores and redeems password links (table {@code password_link}).
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>Only the SHA-256 hash of a token is stored; the token exists only in the link.</li>
 *   <li>A link is redeemed at most once: {@link #redeem} locks its row and marks it used in the caller's transaction,
 *       so of two redemptions at once exactly one succeeds, and a redemption whose transaction rolls back leaves the
 *       link unused.</li>
 *   <li>A link of one purpose never redeems for another.</li>
 *   <li>A new link replaces the account's earlier links of the same purpose: only the last one mailed works.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class PasswordLinks {

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The public address the links start with.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the component.
     *
     * @param jdbc     the database
     * @param settings the public address the links start with
     * @param clock    tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public PasswordLinks(@NotNull final JdbcClient jdbc,
                         @NotNull final InstanceSettings settings,
                         @NotNull final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Makes a new link for an account, replacing its earlier links of the same purpose.
     *
     * @param account the account
     * @param purpose what the link is for
     * @return the link and until when it works
     * @throws ApiException with status 409 and {@link ProblemType#PUBLIC_ADDRESS_MISSING} if the instance has no public
     *                      address
     */
    @NotNull
    @Transactional(propagation = Propagation.MANDATORY)
    public Issued issue(@NotNull final Account account, @NotNull final PasswordLinkPurpose purpose) {
        final URI base = this.settings.requirePublicAddress("Password links");
        final int replaced = this.jdbc.sql("DELETE FROM password_link WHERE account_id = ? AND purpose = ?")
                .param(account.id()).param(purpose.name()).update();
        final String token = LinkTokens.newToken();
        final Instant now = this.clock.instant();
        final Instant expires = now.plus(purpose.lifetime());
        this.jdbc.sql("INSERT INTO password_link (id, account_id, purpose, token_hash, created_at, expires_at) VALUES "
                        + "(?, ?, ?, ?, ?, ?)")
                .param(UUID.randomUUID()).param(account.id()).param(purpose.name()).param(LinkTokens.hash(token))
                .param(Timestamp.from(now)).param(Timestamp.from(expires)).update();
        return new Issued(URI.create(base + purpose.page() + "#" + token), expires, replaced > 0);
    }

    /**
     * Tells whether an account got an unused link of a purpose recently, so a flood of requests does not become a
     * flood of mails.
     *
     * @param account the account
     * @param purpose the purpose
     * @param since   the start of the window
     * @return {@code true} if a link of the purpose was made after {@code since} and is still unused
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean issuedSince(@NotNull final Account account,
                               @NotNull final PasswordLinkPurpose purpose,
                               @NotNull final Instant since) {
        return this.jdbc.sql("SELECT EXISTS (SELECT 1 FROM password_link WHERE account_id = ? AND purpose = ? AND "
                        + "created_at > ? AND used_at IS NULL)")
                .param(account.id()).param(purpose.name()).param(Timestamp.from(since)).query(Boolean.class)
                .single();
    }

    /**
     * Redeems a link: checks it and marks it used, in the caller's transaction.
     *
     * @param token   the token from the link, as typed
     * @param purpose what the link must be for
     * @return the id of the link's account
     * @throws ApiException with status 404 and {@link ProblemType#LINK_UNKNOWN} for an unknown token or one of another
     *                      purpose, 410 with {@link ProblemType#LINK_USED} for a used link, 410 with
     *                      {@link ProblemType#LINK_EXPIRED} for an expired one
     */
    @NotNull
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID redeem(@Nullable final String token, @NotNull final PasswordLinkPurpose purpose) {
        final Stored stored = this.jdbc.sql("SELECT id, account_id, purpose, expires_at, used_at IS NOT NULL AS used "
                        + "FROM password_link WHERE token_hash = ? FOR UPDATE")
                .param(LinkTokens.hash(token))
                .query((row, number) -> new Stored(row.getObject("id", UUID.class),
                        row.getObject("account_id", UUID.class), row.getString("purpose"),
                        row.getTimestamp("expires_at").toInstant(), row.getBoolean("used")))
                .optional()
                .filter(found -> found.purpose().equals(purpose.name()))
                .orElseThrow(() -> ApiException.notFound(ProblemType.LINK_UNKNOWN, "This link is not known; it may "
                        + "be cut off, or a newer one replaced it"));
        if (stored.used()) {
            throw ApiException.gone(ProblemType.LINK_USED, "This link was used already; each works once");
        }
        if (!this.clock.instant().isBefore(stored.expiresAt())) {
            throw ApiException.gone(ProblemType.LINK_EXPIRED, "This link has expired; ask for a new one");
        }
        final int used = this.jdbc.sql("UPDATE password_link SET used_at = ? WHERE id = ? AND used_at IS NULL")
                .param(Timestamp.from(this.clock.instant())).param(stored.id()).update();
        if (used != 1) {
            throw new IllegalStateException("The locked password link " + stored.id() + " was used meanwhile");
        }
        return stored.accountId();
    }

    /**
     * Deletes an account's links of a purpose, used or not.
     *
     * @param account the account
     * @param purpose the purpose
     * @return how many were deleted
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int forget(@NotNull final Account account, @NotNull final PasswordLinkPurpose purpose) {
        return this.jdbc.sql("DELETE FROM password_link WHERE account_id = ? AND purpose = ? AND used_at IS NULL")
                .param(account.id()).param(purpose.name()).update();
    }

    /**
     * A new link.
     *
     * @param link      the link, with the token after {@code #}
     * @param expiresAt until when it works
     * @param replaced  whether it replaced an earlier link of the same purpose
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Issued(@NotNull URI link, @NotNull Instant expiresAt, boolean replaced) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Issued {
            Objects.requireNonNull(link, "link");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }

        /**
         * Returns the link without its token.
         *
         * @return a text for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "PasswordLinks.Issued[expiresAt=" + this.expiresAt + ", replaced=" + this.replaced + "]";
        }
    }

    /**
     * A stored link.
     *
     * @param id        the link's id
     * @param accountId the account's id
     * @param purpose   the purpose's name
     * @param expiresAt until when it works
     * @param used      whether it was redeemed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stored(@NotNull UUID id,
                          @NotNull UUID accountId,
                          @NotNull String purpose,
                          @NotNull Instant expiresAt,
                          boolean used) {
    }
}
