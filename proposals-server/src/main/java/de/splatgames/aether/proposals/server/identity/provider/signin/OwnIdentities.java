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

package de.splatgames.aether.proposals.server.identity.provider.signin;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.SignInMethods;
import de.splatgames.aether.proposals.server.identity.provider.Identity;
import de.splatgames.aether.proposals.server.identity.provider.IdentityRows;
import de.splatgames.aether.proposals.server.identity.provider.ProviderRows;
import de.splatgames.aether.proposals.server.identity.provider.SignInProvider;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The provider identities of the signed-in account: which are connected, and disconnecting one.
 *
 * <h2>Contract</h2>
 * An identity is disconnected only if the account keeps another way to sign in (a password, a passkey or another
 * identity); the check holds the account's row lock, so two removals at once cannot both pass it.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class OwnIdentities {

    /**
     * The identities.
     */
    @NotNull
    private final IdentityRows identities;

    /**
     * The providers.
     */
    @NotNull
    private final ProviderRows providers;

    /**
     * Counts the ways to sign in.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the service.
     *
     * @param identities the identities
     * @param providers  the providers
     * @param methods    counts the ways to sign in
     * @param events     the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public OwnIdentities(@NotNull final IdentityRows identities,
                         @NotNull final ProviderRows providers,
                         @NotNull final SignInMethods methods,
                         @NotNull final SecurityEvents events) {
        this.identities = Objects.requireNonNull(identities, "identities");
        this.providers = Objects.requireNonNull(providers, "providers");
        this.methods = Objects.requireNonNull(methods, "methods");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Lists the account's identities.
     *
     * @param account the account
     * @return the identities, oldest first
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<OwnIdentity> list(@NotNull final Account account) {
        final Map<UUID, SignInProvider> byId = this.providers.all().stream()
                .collect(Collectors.toMap(SignInProvider::id, Function.identity()));
        return this.identities.ofAccount(account.id()).stream().map(identity -> {
            final SignInProvider provider = byId.get(identity.providerId());
            return new OwnIdentity(provider.key(), provider.label(), provider.enabled(), identity.shownName(),
                    identity.connectedAt(), identity.lastUsedAt());
        }).toList();
    }

    /**
     * Disconnects the account's identity at a provider.
     *
     * @param account the account
     * @param key     the provider's key
     * @throws ApiException with status 404 if the account has no identity there, 409 with
     *                      {@code last-sign-in-method} if it is the account's last way to sign in
     */
    @Transactional
    public void disconnect(@NotNull final Account account, @NotNull final String key) {
        final SignInProvider provider = this.providers.findByKey(key)
                .orElseThrow(() -> ApiException.notFound("There is no sign-in provider " + key));
        final Identity identity = this.identities.findOfAccount(provider.id(), account.id())
                .orElseThrow(() -> ApiException.notFound("Your account has no identity at " + provider.label()));
        this.methods.requireAnotherBesidesOne(account);
        if (!this.identities.delete(identity.id())) {
            throw ApiException.notFound("Your account has no identity at " + provider.label());
        }
        this.events.event(SecurityEventKind.IDENTITY_DISCONNECTED).self(account).detail("provider", key).record();
    }

    /**
     * One connected identity.
     *
     * @param provider    the provider's key
     * @param label       the provider's label
     * @param enabled     whether the provider is on
     * @param shownName   the name the provider gave last, or {@code null}
     * @param connectedAt when it was connected
     * @param lastUsedAt  when it was last used to sign in, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A provider identity of the own account.")
    public record OwnIdentity(@NotNull @Schema(description = "The provider's key.") String provider,
                              @NotNull @Schema(description = "The provider's label.") String label,
                              @Schema(description = "Whether the provider is turned on.") boolean enabled,
                              @Nullable @Schema(description = "The name or address the provider gave last.",
                                      nullable = true) String shownName,
                              @NotNull @Schema(description = "When it was connected.") Instant connectedAt,
                              @Nullable @Schema(description = "When it was last used to sign in.", nullable = true)
                              Instant lastUsedAt) {

        /**
         * Checks the required components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OwnIdentity {
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(connectedAt, "connectedAt");
        }
    }
}
