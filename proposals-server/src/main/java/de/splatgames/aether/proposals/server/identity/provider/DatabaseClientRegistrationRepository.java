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

import de.splatgames.aether.proposals.server.identity.secret.SecretCipher;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns the stored sign-in providers into Spring Security's client registrations, read fresh on every use, so a
 * changed provider counts at once.
 *
 * <p>Every registration uses the authorization code flow with PKCE, and the callback address
 * {@value #CALLBACK} below the instance's public address. A provider with a client secret authenticates with HTTP
 * Basic; one without is a public client.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DatabaseClientRegistrationRepository implements ClientRegistrationRepository {

    /**
     * The callback path, with the provider's key in place of {@code {registrationId}}.
     */
    @NotNull
    public static final String CALLBACK = "/api/v1/sign-in/providers/{registrationId}/callback";

    /**
     * The purpose the client secrets are sealed for.
     */
    @NotNull
    public static final String SECRET_PURPOSE = "sign-in-provider.client-secret";

    /**
     * The providers.
     */
    @NotNull
    private final ProviderRows providers;

    /**
     * Opens the client secrets.
     */
    @NotNull
    private final SecretCipher cipher;

    /**
     * Knows the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Creates the repository.
     *
     * @param providers the providers
     * @param cipher    opens the client secrets
     * @param settings  knows the public address
     * @throws NullPointerException if an argument is {@code null}
     */
    public DatabaseClientRegistrationRepository(@NotNull final ProviderRows providers,
                                                @NotNull final SecretCipher cipher,
                                                @NotNull final InstanceSettings settings) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns a provider's registration.
     *
     * @param registrationId the provider's key
     * @return the registration, or {@code null} if there is no such provider
     */
    @Nullable
    @Override
    @Transactional(readOnly = true)
    public ClientRegistration findByRegistrationId(@NotNull final String registrationId) {
        return this.providers.findByKey(registrationId).map(this::registration).orElse(null);
    }

    /**
     * Returns the callback address of a provider, which the administrator registers at the provider.
     *
     * @param key the provider's key
     * @return the address, or empty while the instance has no public address
     */
    @NotNull
    public Optional<String> redirectUri(@NotNull final String key) {
        return this.settings.publicAddress().map(url -> url + CALLBACK.replace("{registrationId}", key));
    }

    /**
     * Makes the registration of a provider.
     *
     * @param provider the provider
     * @return the registration
     */
    @NotNull
    public ClientRegistration registration(@NotNull final SignInProvider provider) {
        final String secret = provider.sealedSecret() == null ? null
                : this.cipher.open(SECRET_PURPOSE, provider.sealedSecret());
        final String base = this.settings.publicAddress().map(Object::toString).orElse("{baseUrl}");
        final ClientRegistration.Builder builder = ClientRegistration.withRegistrationId(provider.key())
                .clientName(provider.label())
                .clientId(provider.clientId())
                .clientAuthenticationMethod(secret == null ? ClientAuthenticationMethod.NONE
                        : ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(base + CALLBACK)
                .scope(provider.type().scopes())
                .authorizationUri(provider.authorizationUri())
                .tokenUri(provider.tokenUri())
                .jwkSetUri(provider.jwkSetUri())
                .userInfoUri(provider.userInfoUri())
                .userNameAttributeName(provider.type() == ProviderType.GITHUB ? "id" : "sub")
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build());
        if (secret != null) {
            builder.clientSecret(secret);
        }
        if (provider.type() == ProviderType.OIDC) {
            builder.issuerUri(provider.issuer());
        }
        return builder.build();
    }
}
