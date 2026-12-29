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

import de.splatgames.aether.proposals.server.identity.provider.ProviderKeys;
import de.splatgames.aether.proposals.server.identity.provider.ProviderRows;
import de.splatgames.aether.proposals.server.identity.provider.SignInProvider;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/**
 * Checks the ID tokens an OpenID Connect provider signs.
 *
 * <p>Every ID token is checked against the provider's published keys (RS256, RS384, RS512, PS256, ES256 or ES384;
 * never an unsigned token) and by Spring Security's ID token rules: audience, authorized party, an issuer equal to
 * the configured one, expiry and issue time with a minute of skew, on the server's clock. The nonce is checked by
 * the sign-in itself.
 *
 * <p>Decoders are built per use, so a provider's changed settings count at once; its keys are kept by
 * {@link ProviderKeys}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProviderTokens implements JwtDecoderFactory<ClientRegistration> {

    /**
     * The signature algorithms the server accepts.
     */
    @NotNull
    private static final List<SignatureAlgorithm> ALGORITHMS = List.of(SignatureAlgorithm.RS256,
            SignatureAlgorithm.RS384, SignatureAlgorithm.RS512, SignatureAlgorithm.PS256, SignatureAlgorithm.ES256,
            SignatureAlgorithm.ES384);

    /**
     * The providers.
     */
    @NotNull
    private final ProviderRows providers;

    /**
     * The providers' keys.
     */
    @NotNull
    private final ProviderKeys keys;

    /**
     * The clock tokens are checked against.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the component.
     *
     * @param providers the providers
     * @param keys      the providers' keys
     * @param clock     the clock tokens are checked against
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderTokens(@NotNull final ProviderRows providers,
                          @NotNull final ProviderKeys keys,
                          @NotNull final Clock clock) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the decoder of a provider's ID tokens.
     *
     * @param registration the provider's client registration
     * @return the decoder
     * @throws IllegalStateException if the provider is gone or publishes no keys
     */
    @NotNull
    @Override
    public JwtDecoder createDecoder(@NotNull final ClientRegistration registration) {
        final SignInProvider provider = this.providers.findByKey(registration.getRegistrationId())
                .orElseThrow(() -> new IllegalStateException("The provider is gone"));
        final String jwks = provider.jwkSetUri();
        if (jwks == null) {
            throw new IllegalStateException("The provider publishes no signing keys");
        }
        final NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(this.keys.of(provider.key(), jwks))
                .jwsAlgorithms(algorithms -> algorithms.addAll(ALGORITHMS)).build();
        final OidcIdTokenValidator idToken = new OidcIdTokenValidator(registration);
        idToken.setClock(this.clock);
        final JwtTimestampValidator timestamps = new JwtTimestampValidator();
        timestamps.setClock(this.clock);
        final List<OAuth2TokenValidator<Jwt>> validators = List.of(timestamps, idToken);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        decoder.setClaimSetConverter(OidcIdTokenDecoderFactory.createDefaultClaimTypeConverter());
        return decoder;
    }
}
