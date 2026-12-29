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

package de.splatgames.aether.proposals.server.identity.secondfactor;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRequirement;
import de.splatgames.aether.proposals.server.identity.account.AccountRequirements;
import de.splatgames.aether.proposals.server.identity.account.SignInMethods;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * The changes a person makes to the second factors of their own account, each logged.
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>Recovery codes exist only beside an authenticator app: setting up the app makes them, removing it removes
 *       them.</li>
 *   <li>A passkey that is the account's last way to sign in cannot be removed.</li>
 * </ul>
 * The ceremony state between two requests (the sealed secret of a new app, the options of a new passkey) is kept by
 * the caller, in the browser's session.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class SecondFactors {

    /**
     * The authenticator apps.
     */
    @NotNull
    private final TotpFactor totp;

    /**
     * The recovery codes.
     */
    @NotNull
    private final RecoveryCodes codes;

    /**
     * The passkeys.
     */
    @NotNull
    private final Passkeys passkeys;

    /**
     * Counts the ways to sign in.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * Tells whether the instance requires a second factor of an account.
     */
    @NotNull
    private final AccountRequirements requirements;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the service.
     *
     * @param totp         the authenticator apps
     * @param codes        the recovery codes
     * @param passkeys     the passkeys
     * @param methods      counts the ways to sign in
     * @param requirements tells whether the instance requires a second factor of an account
     * @param events       the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecondFactors(@NotNull final TotpFactor totp,
                         @NotNull final RecoveryCodes codes,
                         @NotNull final Passkeys passkeys,
                         @NotNull final SignInMethods methods,
                         @NotNull final AccountRequirements requirements,
                         @NotNull final SecurityEvents events) {
        this.totp = Objects.requireNonNull(totp, "totp");
        this.codes = Objects.requireNonNull(codes, "codes");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        this.methods = Objects.requireNonNull(methods, "methods");
        this.requirements = Objects.requireNonNull(requirements, "requirements");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Describes the second factors of an account.
     *
     * @param account the account
     * @return the overview
     */
    @NotNull
    @Transactional(readOnly = true)
    public Overview overview(@NotNull final Account account) {
        final RecoveryCodes.Count count = this.codes.count(account);
        return new Overview(this.totp.since(account).orElse(null), count.left(), this.passkeys.available(),
                this.passkeys.available() ? this.passkeys.list(account) : List.of());
    }

    /**
     * Makes a new authenticator secret to show; nothing is stored yet.
     *
     * @param account the account
     * @return the setup, whose sealed secret the caller keeps
     * @throws ApiException with status 409 if the account has an app already
     */
    @NotNull
    public TotpFactor.Setup startTotp(@NotNull final Account account) {
        if (this.totp.enabled(account)) {
            throw ApiException.conflict("Your account has an authenticator app already; remove it first to set up "
                    + "another one");
        }
        return this.totp.newSetup(account);
    }

    /**
     * Stores the authenticator app once a code from it is right, and makes recovery codes.
     *
     * @param account the account
     * @param sealed  the sealed secret of {@link #startTotp(Account)}
     * @param code    a code the app shows
     * @return the new recovery codes, shown once
     * @throws ApiException with status 409 if the account has an app already, 422 if the code is not right
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<String> enableTotp(@NotNull final Account account,
                                   @NotNull final String sealed,
                                   @NotNull final String code) {
        this.totp.enable(account, sealed, code);
        final List<String> made = this.codes.create(account);
        this.events.event(SecurityEventKind.SECOND_FACTOR_ADDED).self(account).detail("factor", "totp").record();
        return made;
    }

    /**
     * Removes the authenticator app and the recovery codes.
     *
     * @param account the account
     * @throws ApiException with status 404 if the account has no app, 409 with
     *                      {@link ProblemType#SECOND_FACTOR_REQUIRED} if the instance requires a second factor and this
     *                      is the account's last one
     */
    @Transactional
    public void removeTotp(@NotNull final Account account) {
        this.methods.countLocked(account);
        if (this.totp.remove(account) == 0) {
            throw ApiException.notFound("Your account has no authenticator app");
        }
        this.requireSecondFactorLeft(account);
        this.codes.clear(account);
        this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).self(account).detail("factor", "totp").record();
    }

    /**
     * Replaces the recovery codes with new ones.
     *
     * @param account the account
     * @return the new codes, shown once
     * @throws ApiException with status 409 if the account has no authenticator app
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<String> renewRecoveryCodes(@NotNull final Account account) {
        if (!this.totp.enabled(account)) {
            throw ApiException.conflict("Recovery codes go with an authenticator app; set one up first");
        }
        final List<String> made = this.codes.create(account);
        this.events.event(SecurityEventKind.RECOVERY_CODES_RENEWED).self(account).record();
        return made;
    }

    /**
     * Starts adding a passkey.
     *
     * @param account the account
     * @return the options, which the caller keeps for {@link #addPasskey}
     * @throws ApiException with status 409 if the instance has no public address
     */
    @NotNull
    @Transactional
    public PublicKeyCredentialCreationOptions startPasskey(@NotNull final Account account) {
        return this.passkeys.creationOptions(account);
    }

    /**
     * Stores a new passkey.
     *
     * @param account the account
     * @param options the options of {@link #startPasskey(Account)}
     * @param body    the browser's answer and the name
     * @return the stored passkey
     * @throws ApiException with status 409 if the options belong to another account, 422 if the answer does not check
     *                      out
     */
    @NotNull
    @Transactional
    public Passkey addPasskey(@NotNull final Account account,
                              @NotNull final PublicKeyCredentialCreationOptions options,
                              @NotNull final JsonNode body) {
        final Passkey added = this.passkeys.register(account, options, body);
        this.events.event(SecurityEventKind.SECOND_FACTOR_ADDED).self(account).detail("factor", "passkey")
                .detail("label", added.label()).record();
        return added;
    }

    /**
     * Renames a passkey.
     *
     * @param account the account
     * @param id      the passkey's id
     * @param label   the new name
     * @return the renamed passkey
     * @throws ApiException with status 404 if there is no such passkey, 422 if the name is too long
     */
    @NotNull
    @Transactional
    public Passkey renamePasskey(@NotNull final Account account,
                                 @NotNull final String id,
                                 @Nullable final String label) {
        return this.passkeys.rename(account, id, label);
    }

    /**
     * Removes a passkey, unless it is the account's last way to sign in.
     *
     * @param account the account
     * @param id      the passkey's id
     * @throws ApiException with status 404 if there is no such passkey, 409 if it is the last way to sign in, 409 with
     *                      {@link ProblemType#SECOND_FACTOR_REQUIRED} if the instance requires a second factor and this
     *                      is the account's last one
     */
    @Transactional
    public void removePasskey(@NotNull final Account account, @NotNull final String id) {
        this.methods.requireAnotherBesidesOne(account);
        final Passkey removed = this.passkeys.remove(account, id);
        this.requireSecondFactorLeft(account);
        this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).self(account).detail("factor", "passkey")
                .detail("label", removed.label()).record();
    }

    /**
     * Refuses a removal, rolling it back, that leaves the account without the second factor the instance requires.
     *
     * @param account the account, whose row the caller has locked
     * @throws ApiException with status 409 and {@link ProblemType#SECOND_FACTOR_REQUIRED} if the account needs a
     *                      second factor now
     */
    private void requireSecondFactorLeft(@NotNull final Account account) {
        if (this.requirements.of(account).contains(AccountRequirement.SECOND_FACTOR)) {
            throw ApiException.conflict(ProblemType.SECOND_FACTOR_REQUIRED, "This instance requires a second "
                    + "factor, and this is your last one; add another before you remove it");
        }
    }

    /**
     * The second factors of an account.
     *
     * @param totpSince         since when the account has an authenticator app, or {@code null} if it has none
     * @param recoveryCodesLeft the unused recovery codes
     * @param passkeysAvailable whether the instance can use passkeys: it has a public address
     * @param passkeys          the account's passkeys, oldest first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The second factors of an account.")
    public record Overview(@Nullable @Schema(description = "Since when the account has an authenticator app.",
                                   nullable = true) Instant totpSince,
                           @Schema(description = "The unused recovery codes.") int recoveryCodesLeft,
                           @Schema(description = "Whether the instance can use passkeys.") boolean passkeysAvailable,
                           @NotNull @Unmodifiable @Schema(description = "The account's passkeys, oldest first.")
                           List<Passkey> passkeys) {

        /**
         * Copies the passkeys.
         *
         * @throws NullPointerException if {@code passkeys} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Overview {
            passkeys = List.copyOf(passkeys);
        }
    }
}
