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
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.jackson.WebauthnJacksonModule;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialCreationOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialRequestOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutableRelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.JdbcUserCredentialRepository;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyPublicKey;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The passkeys of accounts, through Spring Security's WebAuthn relying party and its JDBC repositories.
 *
 * <h2>Relying party</h2>
 * The relying party id is the host of the instance's public address and the only allowed origin is that address, so
 * passkeys exist only once the public address is set ({@link #available()}). A relying party is made per address and
 * kept, so changing the address takes effect at once; passkeys made under another host no longer work, which is what
 * the browser would do anyway. Every ceremony asks for a discoverable credential and for user verification, so a
 * passkey alone is a complete sign-in.
 *
 * <h2>Ceremonies</h2>
 * Each ceremony is two calls: the options, which the caller keeps in the browser's session (they carry the challenge),
 * and the browser's answer, checked against them. Messages are the W3C JSON forms, read and written with Spring's
 * WebAuthn Jackson module. A failed check is answered with {@code 422} for a registration and {@code 401} for a
 * sign-in, with a sentence that reveals nothing about the stored credentials.
 *
 * <h2>Accounts</h2>
 * The WebAuthn user entity of an account is named by its username, which never changes, and is created on the first
 * registration; its random user handle is what the authenticator stores. Deleting the account deletes it and its
 * passkeys. The service writes no security log entry; its callers do.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Passkeys {

    /**
     * The name of the relying party the authenticator shows.
     */
    @NotNull
    public static final String RELYING_PARTY = "Aether Proposals";

    /**
     * The most characters of a passkey's name.
     */
    public static final int MAX_LABEL = 64;

    /**
     * The WebAuthn user entities.
     */
    @NotNull
    private final JdbcPublicKeyCredentialUserEntityRepository userEntities;

    /**
     * The stored passkeys.
     */
    @NotNull
    private final JdbcUserCredentialRepository credentials;

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows accounts;

    /**
     * Knows the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The relying party per public address.
     */
    @NotNull
    private final Map<URI, Webauthn4JRelyingPartyOperations> parties = new ConcurrentHashMap<>();

    /**
     * Reads and writes the W3C JSON forms.
     */
    @NotNull
    private final JsonMapper json = JsonMapper.builder().addModule(new WebauthnJacksonModule()).build();

    /**
     * The type of a registration answer.
     */
    @NotNull
    private final JavaType attestation = this.json.getTypeFactory().constructParametricType(
            PublicKeyCredential.class, AuthenticatorAttestationResponse.class);

    /**
     * The type of a sign-in answer.
     */
    @NotNull
    private final JavaType assertion = this.json.getTypeFactory().constructParametricType(PublicKeyCredential.class,
            AuthenticatorAssertionResponse.class);

    /**
     * Creates the service.
     *
     * @param jdbc     the database
     * @param accounts the accounts
     * @param settings knows the public address
     * @throws NullPointerException if an argument is {@code null}
     */
    public Passkeys(@NotNull final JdbcOperations jdbc,
                    @NotNull final AccountRows accounts,
                    @NotNull final InstanceSettings settings) {
        Objects.requireNonNull(jdbc, "jdbc");
        this.userEntities = new JdbcPublicKeyCredentialUserEntityRepository(jdbc);
        this.credentials = new JdbcUserCredentialRepository(jdbc);
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Tells whether passkeys can be used: the instance has a public address.
     *
     * @return {@code true} if they can
     */
    public boolean available() {
        return this.settings.publicAddress().isPresent();
    }

    /**
     * Starts adding a passkey to an account, creating its WebAuthn user entity on the first one.
     *
     * @param account the account
     * @return the options for {@code navigator.credentials.create}, to keep for {@link #register}
     * @throws ApiException with status 409 if the instance has no public address
     */
    @NotNull
    @Transactional
    public PublicKeyCredentialCreationOptions creationOptions(@NotNull final Account account) {
        final Webauthn4JRelyingPartyOperations party = this.party();
        final PublicKeyCredentialUserEntity existing = this.userEntities.findByUsername(account.username());
        if (existing == null) {
            this.userEntities.save(ImmutablePublicKeyCredentialUserEntity.builder().id(Bytes.random())
                    .name(account.username()).displayName(account.displayName()).build());
        } else if (!account.displayName().equals(existing.getDisplayName())) {
            this.userEntities.save(ImmutablePublicKeyCredentialUserEntity.builder().id(existing.getId())
                    .name(account.username()).displayName(account.displayName()).build());
        }
        return party.createPublicKeyCredentialCreationOptions(new ImmutablePublicKeyCredentialCreationOptionsRequest(
                UsernamePasswordAuthenticationToken.authenticated(account.username(), null, List.of())));
    }

    /**
     * Checks the browser's answer to {@link #creationOptions(Account)} and stores the passkey.
     *
     * @param account the account
     * @param options the options the ceremony started with
     * @param body    {@code {"credential": <PublicKeyCredential JSON>, "label": "..."}}
     * @return the stored passkey
     * @throws ApiException with status 409 if the options belong to another account, 422 if the answer is no passkey
     *                      or does not check out
     */
    @NotNull
    @Transactional
    public Passkey register(@NotNull final Account account,
                            @NotNull final PublicKeyCredentialCreationOptions options,
                            @NotNull final JsonNode body) {
        final Webauthn4JRelyingPartyOperations party = this.party();
        if (!account.username().equals(options.getUser().getName())) {
            throw ApiException.conflict("This passkey was started for another account; start again");
        }
        final String label = label(body.path("label").isString() ? body.path("label").stringValue() : null);
        final RelyingPartyPublicKey key;
        try {
            key = new RelyingPartyPublicKey(this.json.treeToValue(body.path("credential"), this.attestation), label);
        } catch (final JacksonException | IllegalArgumentException | NullPointerException exception) {
            throw ApiException.invalid("The browser's answer is not a passkey");
        }
        final CredentialRecord stored;
        try {
            stored = party.registerCredential(new ImmutableRelyingPartyRegistrationRequest(options, key));
        } catch (final RuntimeException exception) {
            throw ApiException.invalid("The passkey could not be checked; try again, or use another passkey");
        }
        return view(stored);
    }

    /**
     * Starts a sign-in or a confirmation with a passkey.
     *
     * @param account the account whose passkeys are allowed, or {@code null} for any discoverable passkey
     * @return the options for {@code navigator.credentials.get}, to keep for {@link #authenticate}
     * @throws ApiException with status 409 if the instance has no public address
     */
    @NotNull
    @Transactional(readOnly = true)
    public PublicKeyCredentialRequestOptions requestOptions(@Nullable final Account account) {
        return this.party().createCredentialRequestOptions(new ImmutablePublicKeyCredentialRequestOptionsRequest(
                account == null ? null : UsernamePasswordAuthenticationToken.authenticated(account.username(), null,
                        List.of())));
    }

    /**
     * Checks the browser's answer to {@link #requestOptions(Account)} and names the account of the passkey.
     *
     * @param options the options the ceremony started with
     * @param body    the {@code PublicKeyCredential} JSON
     * @return the passkey's account, active or not
     * @throws ApiException with status 401 if the answer is no passkey, an unknown one, or does not check out
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public Account authenticate(@NotNull final PublicKeyCredentialRequestOptions options,
                                @NotNull final JsonNode body) {
        final Webauthn4JRelyingPartyOperations party = this.party();
        final PublicKeyCredential<AuthenticatorAssertionResponse> credential;
        try {
            credential = this.json.treeToValue(body, this.assertion);
        } catch (final JacksonException | IllegalArgumentException | NullPointerException exception) {
            throw ApiException.unauthorized("The browser's answer is not a passkey");
        }
        final PublicKeyCredentialUserEntity owner;
        try {
            owner = party.authenticate(new RelyingPartyAuthenticationRequest(options, credential));
        } catch (final RuntimeException exception) {
            throw ApiException.unauthorized("This passkey is not known here, or it could not be checked");
        }
        return this.accounts.findByUsername(owner.getName())
                .orElseThrow(() -> ApiException.unauthorized("This passkey is not known here"));
    }

    /**
     * Lists an account's passkeys, oldest first.
     *
     * @param account the account
     * @return the passkeys
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<Passkey> list(@NotNull final Account account) {
        return this.records(account).stream().map(Passkeys::view)
                .sorted(Comparator.comparing(Passkey::createdAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
    }

    /**
     * Counts an account's passkeys.
     *
     * @param account the account
     * @return the number of passkeys
     */
    @Transactional(readOnly = true)
    public int count(@NotNull final Account account) {
        return this.records(account).size();
    }

    /**
     * Renames a passkey.
     *
     * @param account the account
     * @param id      the credential id in URL-safe Base64
     * @param label   the new name; blank for the default
     * @return the renamed passkey
     * @throws ApiException with status 404 if the account has no such passkey, 422 if the name is too long
     */
    @NotNull
    @Transactional
    public Passkey rename(@NotNull final Account account, @NotNull final String id, @Nullable final String label) {
        final CredentialRecord record = this.find(account, id);
        final CredentialRecord renamed = ImmutableCredentialRecord.fromCredentialRecord(record).label(label(label))
                .build();
        this.credentials.save(renamed);
        return view(renamed);
    }

    /**
     * Removes a passkey.
     *
     * @param account the account
     * @param id      the credential id in URL-safe Base64
     * @return the removed passkey
     * @throws ApiException with status 404 if the account has no such passkey
     */
    @NotNull
    @Transactional
    public Passkey remove(@NotNull final Account account, @NotNull final String id) {
        final CredentialRecord record = this.find(account, id);
        this.credentials.delete(record.getCredentialId());
        return view(record);
    }

    /**
     * Writes a WebAuthn value as JSON.
     *
     * @param value the value, such as options
     * @return the JSON tree
     */
    @NotNull
    public JsonNode toJson(@NotNull final Object value) {
        return this.json.valueToTree(value);
    }

    /**
     * Reads a request body as JSON.
     *
     * @param body the body
     * @return the JSON tree
     * @throws ApiException with status 400 if the body is not JSON
     */
    @NotNull
    public JsonNode read(@NotNull final String body) {
        try {
            return this.json.readTree(body);
        } catch (final JacksonException exception) {
            throw ApiException.badRequest("The request is not JSON");
        }
    }

    /**
     * Returns the relying party of the current public address.
     *
     * @return the relying party
     * @throws ApiException with status 409 if the instance has no public address
     */
    @NotNull
    private Webauthn4JRelyingPartyOperations party() {
        return this.parties.computeIfAbsent(this.settings.requirePublicAddress("Passkeys"), this::newParty);
    }

    /**
     * Makes the relying party of a public address.
     *
     * @param url the public address
     * @return the relying party
     */
    @NotNull
    private Webauthn4JRelyingPartyOperations newParty(@NotNull final URI url) {
        final URI origin = URI.create(url.getScheme() + "://" + url.getRawAuthority());
        final Webauthn4JRelyingPartyOperations party = new Webauthn4JRelyingPartyOperations(this.userEntities,
                this.credentials, PublicKeyCredentialRpEntity.builder().id(url.getHost()).name(RELYING_PARTY).build(),
                Set.of(origin.toString()));
        party.setCustomizeCreationOptions(options -> options.authenticatorSelection(AuthenticatorSelectionCriteria
                .builder().residentKey(ResidentKeyRequirement.REQUIRED)
                .userVerification(UserVerificationRequirement.REQUIRED).build()));
        party.setCustomizeRequestOptions(options -> options.userVerification(UserVerificationRequirement.REQUIRED));
        return party;
    }

    /**
     * Reads the stored passkeys of an account.
     *
     * @param account the account
     * @return the records
     */
    @NotNull
    private List<CredentialRecord> records(@NotNull final Account account) {
        final PublicKeyCredentialUserEntity entity = this.userEntities.findByUsername(account.username());
        return entity == null ? List.of() : this.credentials.findByUserId(entity.getId());
    }

    /**
     * Finds one passkey of an account.
     *
     * @param account the account
     * @param id      the credential id in URL-safe Base64
     * @return the record
     * @throws ApiException with status 404 if there is none
     */
    @NotNull
    private CredentialRecord find(@NotNull final Account account, @NotNull final String id) {
        return this.records(account).stream()
                .filter(record -> record.getCredentialId().toBase64UrlString().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("You have no such passkey; it may have been removed "
                        + "already"));
    }

    /**
     * Checks a passkey's name.
     *
     * @param label the name, or {@code null}
     * @return the stripped name, or {@code Passkey} for none
     * @throws ApiException with status 422 if it is too long
     */
    @NotNull
    private static String label(@Nullable final String label) {
        final String text = label == null || label.isBlank() ? "Passkey" : label.strip();
        if (text.codePointCount(0, text.length()) > MAX_LABEL) {
            throw ApiException.invalid("A passkey's name has at most " + MAX_LABEL + " characters");
        }
        return text;
    }

    /**
     * Makes the view of a record.
     *
     * @param record the record
     * @return the view
     */
    @NotNull
    private static Passkey view(@NotNull final CredentialRecord record) {
        return new Passkey(record.getCredentialId().toBase64UrlString(), record.getLabel(), record.getCreated(),
                record.getLastUsed());
    }
}
