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

package de.splatgames.aether.proposals.server.identity.provider;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.secret.SecretCipher;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * The administration of the sign-in providers.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>An OpenID Connect provider's endpoints are read from its discovery document when it is saved, so a typo
 *       fails in the form, not at sign-in; the document must name exactly the typed issuer. Every endpoint must be
 *       {@code https} ({@code http} only to this machine).</li>
 *   <li>A GitHub provider's endpoints follow from its base address: github.com, or a GitHub Enterprise Server.</li>
 *   <li>The client secret is sealed before it is stored and never answered. GitHub needs one; an OpenID Connect
 *       provider may be a public client, which PKCE protects.</li>
 *   <li>The issuer cannot change while identities are connected, since an identity is the issuer and a subject.</li>
 *   <li>A provider is not deleted while an account would lose its last way to sign in by it; turn it off
 *       instead.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Providers {

    /**
     * What a key may look like.
     */
    @NotNull
    private static final Pattern KEY = Pattern.compile("[a-z0-9][a-z0-9-]{1,63}");

    /**
     * The longest label.
     */
    private static final int MAX_LABEL = 60;

    /**
     * The longest address.
     */
    private static final int MAX_ADDRESS = 500;

    /**
     * The providers.
     */
    @NotNull
    private final ProviderRows rows;

    /**
     * The database, for counting identities.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Reads discovery documents.
     */
    @NotNull
    private final ProviderHttp http;

    /**
     * Seals the client secrets.
     */
    @NotNull
    private final SecretCipher cipher;

    /**
     * Makes the callback addresses.
     */
    @NotNull
    private final DatabaseClientRegistrationRepository registrations;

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
     * @param rows          the providers
     * @param jdbc          the database, for counting identities
     * @param http          reads discovery documents
     * @param cipher        seals the client secrets
     * @param registrations makes the callback addresses
     * @param events        the security log
     * @param clock         the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public Providers(@NotNull final ProviderRows rows,
                     @NotNull final JdbcClient jdbc,
                     @NotNull final ProviderHttp http,
                     @NotNull final SecretCipher cipher,
                     @NotNull final DatabaseClientRegistrationRepository registrations,
                     @NotNull final SecurityEvents events,
                     @NotNull final Clock clock) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.http = Objects.requireNonNull(http, "http");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.registrations = Objects.requireNonNull(registrations, "registrations");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Lists every provider.
     *
     * @return the providers in label order
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<ProviderView> list() {
        return this.rows.all().stream().map(this::view).toList();
    }

    /**
     * Returns one provider.
     *
     * @param key the provider's key
     * @return the provider
     * @throws ApiException with status 404 if there is none
     */
    @NotNull
    @Transactional(readOnly = true)
    public ProviderView get(@NotNull final String key) {
        return this.view(this.find(key));
    }

    /**
     * Finds a provider.
     *
     * @param key the provider's key
     * @return the provider
     * @throws ApiException with status 404 if there is none
     */
    @NotNull
    @Transactional(readOnly = true)
    public SignInProvider find(@NotNull final String key) {
        return this.rows.findByKey(key).orElseThrow(() -> ApiException.notFound("There is no sign-in provider "
                + key));
    }

    /**
     * Sets up a provider.
     *
     * @param actor the administrator
     * @param input the provider
     * @return the provider
     * @throws ApiException with status 409 if the key is taken, 422 if a value is missing or wrong or the provider's
     *                      discovery document cannot be read
     */
    @NotNull
    @Transactional
    public ProviderView create(@NotNull final Account actor, @NotNull final Input input) {
        final String key = Objects.requireNonNullElse(input.key(), "").strip();
        if (!KEY.matcher(key).matches()) {
            throw ApiException.invalid("The key is 2 to 64 lower-case letters, digits and dashes, starting with a "
                    + "letter or digit; it names the provider in addresses");
        }
        final ProviderPreset preset = input.preset() == null ? ProviderPreset.GENERIC_OIDC : input.preset();
        final String sealed = blank(input.clientSecret()) ? null
                : this.cipher.seal(DatabaseClientRegistrationRepository.SECRET_PURPOSE, input.clientSecret().strip());
        final Connection connection = this.connection(preset.type(),
                blank(input.issuer()) ? preset.issuer() : input.issuer(), input.clientId(), sealed);
        final Instant now = this.clock.instant();
        final SignInProvider provider = new SignInProvider(UUID.randomUUID(), key, preset.type(), preset,
                label(input.label() == null ? preset.label() : input.label()),
                input.enabled() == null || input.enabled(), connection.issuer(), connection.clientId(), sealed,
                connection.authorizationUri(), connection.tokenUri(), connection.jwkSetUri(),
                connection.userInfoUri(), connection.issParameter(), Boolean.TRUE.equals(input.allowNewAccounts()),
                now, now, 0);
        try {
            this.rows.insert(provider);
        } catch (final DuplicateKeyException exception) {
            throw ApiException.conflict("There is a sign-in provider " + key + " already; choose another key");
        }
        this.events.event(SecurityEventKind.PROVIDER_CREATED).actor(actor).detail("provider", key)
                .detail("type", preset.type()).record();
        return this.view(provider);
    }

    /**
     * Changes a provider.
     *
     * @param actor  the administrator
     * @param key    the provider's key
     * @param change the values to change; absent values stay
     * @return the provider after the change
     * @throws ApiException with status 404 if there is no such provider, 409 if it changed in the meantime or the
     *                      issuer would change while identities are connected, 422 if a value is wrong
     */
    @NotNull
    @Transactional
    public ProviderView change(@NotNull final Account actor, @NotNull final String key, @NotNull final Change change) {
        final SignInProvider stored = this.find(key);
        if (change.version() != null && change.version() != stored.version()) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The provider " + key + " was changed in the "
                    + "meantime; reload it");
        }
        String sealed = stored.sealedSecret();
        if (change.clientSecret() != null) {
            sealed = change.clientSecret().isBlank() ? null : this.cipher.seal(
                    DatabaseClientRegistrationRepository.SECRET_PURPOSE, change.clientSecret().strip());
        }
        Connection connection = new Connection(stored.issuer(), stored.clientId(), stored.authorizationUri(),
                stored.tokenUri(), stored.jwkSetUri(), stored.userInfoUri(), stored.issParameter());
        if (change.issuer() != null || change.clientId() != null || change.clientSecret() != null) {
            connection = this.connection(stored.type(), change.issuer() == null ? stored.issuer() : change.issuer(),
                    change.clientId() == null ? stored.clientId() : change.clientId(), sealed);
            if (!connection.issuer().equals(stored.issuer()) && this.identities(stored.id()) > 0) {
                throw ApiException.conflict("Accounts have connected identities of " + stored.label() + "; its "
                        + "issuer cannot change, since an identity is bound to it. Set up a new provider instead");
            }
        }
        final SignInProvider changed = new SignInProvider(stored.id(), stored.key(), stored.type(), stored.preset(),
                change.label() == null ? stored.label() : label(change.label()),
                change.enabled() == null ? stored.enabled() : change.enabled(), connection.issuer(),
                connection.clientId(), sealed, connection.authorizationUri(), connection.tokenUri(),
                connection.jwkSetUri(), connection.userInfoUri(), connection.issParameter(),
                change.allowNewAccounts() == null ? stored.allowNewAccounts() : change.allowNewAccounts(),
                stored.createdAt(), this.clock.instant(), stored.version());
        if (!this.rows.update(changed)) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The provider " + key + " was changed in the "
                    + "meantime; reload it");
        }
        this.events.event(SecurityEventKind.PROVIDER_CHANGED).actor(actor).detail("provider", key)
                .detail("enabled", changed.enabled()).detail("secretChanged", change.clientSecret() != null)
                .record();
        return this.view(this.find(key));
    }

    /**
     * Deletes a provider and the identities connected with it.
     *
     * @param actor the administrator
     * @param key   the provider's key
     * @throws ApiException with status 404 if there is no such provider, 409 with
     *                      {@link ProblemType#LAST_SIGN_IN_METHOD} if an account signs in only through it
     */
    @Transactional
    public void delete(@NotNull final Account actor, @NotNull final String key) {
        final SignInProvider provider = this.find(key);
        this.jdbc.sql("SELECT id FROM sign_in_provider WHERE id = ? FOR UPDATE").param(provider.id())
                .query(UUID.class).single();
        final int stranded = this.jdbc.sql("SELECT count(*) FROM account_identity i JOIN account a ON a.id = "
                        + "i.account_id WHERE i.provider_id = ? AND a.password_hash IS NULL AND NOT EXISTS (SELECT 1 "
                        + "FROM user_entities e JOIN user_credentials c ON c.user_entity_user_id = e.id WHERE "
                        + "e.name = a.username) AND NOT EXISTS (SELECT 1 FROM account_identity o WHERE o.account_id "
                        + "= a.id AND o.provider_id <> i.provider_id)")
                .param(provider.id()).query(Integer.class).single();
        if (stranded > 0) {
            throw ApiException.conflict(ProblemType.LAST_SIGN_IN_METHOD, stranded + (stranded == 1 ? " account signs"
                    : " accounts sign") + " in only through " + provider.label() + " and would be locked out; turn "
                    + "the provider off instead, or let them add a password or passkey first");
        }
        final int identities = this.identities(provider.id());
        this.rows.delete(provider.id());
        this.events.event(SecurityEventKind.PROVIDER_DELETED).actor(actor).detail("provider", key)
                .detail("identities", identities).record();
    }

    /**
     * Makes the view of a provider.
     *
     * @param provider the provider
     * @return the view
     */
    @NotNull
    private ProviderView view(@NotNull final SignInProvider provider) {
        return new ProviderView(provider.key(), provider.type(), provider.preset(), provider.label(),
                provider.enabled(), provider.issuer(), provider.clientId(), provider.sealedSecret() != null,
                provider.allowNewAccounts(), this.registrations.redirectUri(provider.key()).orElse(null),
                this.identities(provider.id()), provider.createdAt(), provider.updatedAt(), provider.version());
    }

    /**
     * Counts the identities connected with a provider.
     *
     * @param id the provider
     * @return the number
     */
    private int identities(@NotNull final UUID id) {
        return this.jdbc.sql("SELECT count(*) FROM account_identity WHERE provider_id = ?").param(id)
                .query(Integer.class).single();
    }

    /**
     * Works out how to reach a provider.
     *
     * @param type     the type
     * @param issuer   the issuer or base address as typed
     * @param clientId the client id as typed
     * @param sealed   the sealed secret, or {@code null}
     * @return the connection
     */
    @NotNull
    private Connection connection(@NotNull final ProviderType type,
                                  @Nullable final String issuer,
                                  @Nullable final String clientId,
                                  @Nullable final String sealed) {
        final String client = clientId == null ? "" : clientId.strip();
        if (client.isEmpty() || client.length() > 255) {
            throw ApiException.invalid("The client id is missing or longer than 255 characters");
        }
        return switch (type) {
            case OIDC -> this.discover(address("issuer", issuer), client);
            case GITHUB -> {
                if (sealed == null) {
                    throw ApiException.invalid("The client secret is missing; GitHub gives one with the OAuth app");
                }
                final String base = address("base address", issuer).replaceAll("/+$", "");
                final String api = ProviderType.githubApi(base);
                yield new Connection(base, client, base + "/login/oauth/authorize", base + "/login/oauth/access_token",
                        null, api + "/user", false);
            }
        };
    }

    /**
     * Reads an OpenID Connect provider's discovery document.
     *
     * @param issuer   the issuer
     * @param clientId the client id
     * @return the connection
     */
    @NotNull
    private Connection discover(@NotNull final String issuer, @NotNull final String clientId) {
        final URI document = URI.create((issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer)
                + "/.well-known/openid-configuration");
        // One answer for every way the document cannot be read, so the form tells nothing about what answers at an
        // address beyond whether it is a discovery document.
        final String unreadable = "No OpenID Connect discovery document could be read at " + document + "; check "
                + "the issuer";
        final JsonNode metadata;
        try {
            metadata = this.http.json(document, null).orElseThrow(() -> ApiException.invalid(unreadable));
        } catch (final ProviderHttp.ProviderHttpException exception) {
            if (exception.getMessage() != null && exception.getMessage().startsWith("may not ask")) {
                throw ApiException.invalid("The server " + exception.getMessage());
            }
            throw ApiException.invalid(unreadable);
        }
        if (!metadata.path("authorization_endpoint").isString() || !metadata.path("jwks_uri").isString()) {
            throw ApiException.invalid(unreadable);
        }
        final String named = metadata.path("issuer").asString("");
        if (!issuer.equals(named)) {
            throw ApiException.invalid("The provider names itself " + (named.isEmpty() ? "nothing" : named)
                    + ", not " + issuer + "; use exactly the issuer it names");
        }
        return new Connection(issuer, clientId, Objects.requireNonNull(endpoint(metadata, "authorization_endpoint",
                true)), Objects.requireNonNull(endpoint(metadata, "token_endpoint", true)),
                endpoint(metadata, "jwks_uri", true), endpoint(metadata, "userinfo_endpoint", false),
                metadata.path("authorization_response_iss_parameter_supported").asBoolean(false));
    }

    /**
     * Reads an endpoint from a discovery document.
     *
     * @param metadata the document
     * @param name     the endpoint's name
     * @param required whether it must be there
     * @return the endpoint, or {@code null} if an optional one is missing
     */
    @Nullable
    private static String endpoint(@NotNull final JsonNode metadata,
                                   @NotNull final String name,
                                   final boolean required) {
        final String value = metadata.path(name).asString("");
        if (value.isEmpty()) {
            if (required) {
                throw ApiException.invalid("The provider's discovery document names no " + name);
            }
            return null;
        }
        if (!ProviderHttp.allowed(parse(value))) {
            throw ApiException.invalid("The provider's " + name + " " + value + " is not https");
        }
        return value;
    }

    /**
     * Checks a typed address.
     *
     * @param what  what it is, for the message
     * @param value the address as typed
     * @return the stripped address
     */
    @NotNull
    private static String address(@NotNull final String what, @Nullable final String value) {
        final String typed = value == null ? "" : value.strip();
        if (typed.isEmpty()) {
            throw ApiException.invalid("The " + what + " is missing");
        }
        if (typed.length() > MAX_ADDRESS || !ProviderHttp.allowed(parse(typed)) || parse(typed).getQuery() != null) {
            throw ApiException.invalid("The " + what + " must be an https address without a query (http only to "
                    + "this machine)");
        }
        return typed;
    }

    /**
     * Parses an address.
     *
     * @param value the text
     * @return the address
     */
    @NotNull
    private static URI parse(@NotNull final String value) {
        try {
            return new URI(value);
        } catch (final URISyntaxException exception) {
            throw ApiException.invalid(value + " is no address");
        }
    }

    /**
     * Checks a label.
     *
     * @param value the label as typed
     * @return the stripped label
     */
    @NotNull
    private static String label(@NotNull final String value) {
        final String label = value.strip();
        if (label.isEmpty() || label.length() > MAX_LABEL) {
            throw ApiException.invalid("The label is 1 to " + MAX_LABEL + " characters");
        }
        return label;
    }

    /**
     * Tells whether a text is absent or blank.
     *
     * @param value the text
     * @return {@code true} if it is
     */
    private static boolean blank(@Nullable final String value) {
        return value == null || value.isBlank();
    }

    /**
     * A new provider, as the administrator sends it.
     *
     * @param key              the key
     * @param preset           the preset, or {@code null} for generic OpenID Connect
     * @param label            the label, or {@code null} for the preset's
     * @param issuer           the issuer or GitHub base address, or {@code null} for the preset's
     * @param clientId         the client id
     * @param clientSecret     the client secret, or {@code null} for a public client
     * @param enabled          whether it is on; {@code null} turns it on
     * @param allowNewAccounts whether new accounts may come from it; {@code null} means no
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Input(@Nullable String key,
                        @Nullable ProviderPreset preset,
                        @Nullable String label,
                        @Nullable String issuer,
                        @Nullable String clientId,
                        @Nullable String clientSecret,
                        @Nullable Boolean enabled,
                        @Nullable Boolean allowNewAccounts) {

        /**
         * Returns the input without the secret.
         *
         * @return the key and the preset
         */
        @NotNull
        @Override
        public String toString() {
            return "Providers.Input[" + this.key + ", " + this.preset + "]";
        }
    }

    /**
     * A change of a provider; absent values stay.
     *
     * @param label            the new label
     * @param issuer           the new issuer or base address
     * @param clientId         the new client id
     * @param clientSecret     the new client secret; blank removes it
     * @param enabled          whether it is on
     * @param allowNewAccounts whether new accounts may come from it
     * @param version          the version the change is based on, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Change(@Nullable String label,
                         @Nullable String issuer,
                         @Nullable String clientId,
                         @Nullable String clientSecret,
                         @Nullable Boolean enabled,
                         @Nullable Boolean allowNewAccounts,
                         @Nullable Long version) {

        /**
         * Returns the change without the secret.
         *
         * @return the changed label and state
         */
        @NotNull
        @Override
        public String toString() {
            return "Providers.Change[" + this.label + ", enabled=" + this.enabled + "]";
        }
    }

    /**
     * How to reach a provider.
     *
     * @param issuer           the issuer or base address
     * @param clientId         the client id
     * @param authorizationUri where the browser signs in
     * @param tokenUri         where the code is exchanged
     * @param jwkSetUri        the signing keys, or {@code null}
     * @param userInfoUri      where the person is read, or {@code null}
     * @param issParameter     whether answers name the issuer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Connection(@NotNull String issuer,
                              @NotNull String clientId,
                              @NotNull String authorizationUri,
                              @NotNull String tokenUri,
                              @Nullable String jwkSetUri,
                              @Nullable String userInfoUri,
                              boolean issParameter) {
    }
}
