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

package de.splatgames.aether.proposals.server.identity.session;

import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ContentSecurityPolicy;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The security of the HTTP interface: who may call what, how passwords are hashed, and how a browser session is kept.
 *
 * <h2>Access</h2>
 * <ul>
 *   <li>Public: the health check, the API description at {@code /api/openapi}, the instance at
 *       {@code /api/v1/instance}, the setup, the sign-in, the session's own addresses, the registration and the
 *       password reset.</li>
 *   <li>The proposal process ({@code /api/v1/projects}, {@code /api/v1/presets}) is let through; it answers public
 *       reads to anybody and decides on writes from the person the session names, through
 *       {@link de.splatgames.aether.proposals.server.identity.account.SessionCurrentActor}.</li>
 *   <li>Every other address below {@code /api} needs a signed-in account; what an administrator may do is checked by
 *       the controllers against the stored account, so a role change takes effect at the next request. An address no
 *       controller serves answers {@code 404} to everybody.</li>
 *   <li>Everything else, the web application's files, is public.</li>
 * </ul>
 *
 * <h2>Browser protection</h2>
 * Changing requests need the CSRF token of the {@code XSRF-TOKEN} cookie in the {@code X-XSRF-TOKEN} header (Spring
 * Security's single-page-application setup). The response carries {@code Referrer-Policy: same-origin}. Form login,
 * HTTP Basic and Spring's logout page are off: signing in and out are API calls.
 *
 * <h2>Passwords</h2>
 * New hashes are PBKDF2-HMAC-SHA256 with Spring Security's 5.8 defaults; bcrypt hashes are still accepted. A hash in an
 * older format is replaced on the next successful sign-in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {

    /**
     * The id of the hash format new passwords get.
     */
    @NotNull
    public static final String PASSWORD_FORMAT = "pbkdf2@SpringSecurity_v5_8";

    /**
     * The order of Spring Security's filter chain in the servlet container.
     */
    static final int SECURITY_FILTER_ORDER = -100;

    /**
     * Creates the configuration.
     */
    public SecurityConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Hashes and checks passwords.
     *
     * @return the delegating encoder with PBKDF2 as the format of new hashes
     */
    @NotNull
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new DelegatingPasswordEncoder(PASSWORD_FORMAT, Map.of(
                PASSWORD_FORMAT, Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8(),
                "bcrypt", new BCryptPasswordEncoder()));
    }

    /**
     * Checks a username or address and password against the stored accounts.
     *
     * @param users           the accounts
     * @param passwordEncoder checks the hashes
     * @return the authentication manager
     */
    @NotNull
    @Bean
    public AuthenticationManager authenticationManager(@NotNull final AccountUserDetailsService users,
                                                       @NotNull final PasswordEncoder passwordEncoder) {
        final DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setUserDetailsPasswordService(users);
        return new ProviderManager(provider);
    }

    /**
     * Keeps the signed-in account in the browser's session.
     *
     * @return the repository
     */
    @NotNull
    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /**
     * Registers the filter that marks requests secure behind a TLS proxy, before every other filter.
     *
     * @param settings knows the public address
     * @return the registration
     */
    @NotNull
    @Bean
    public FilterRegistrationBean<SecureRequests> secureRequests(@NotNull final InstanceSettings settings) {
        final FilterRegistrationBean<SecureRequests> registration = new FilterRegistrationBean<>(
                new SecureRequests(settings::secure));
        registration.setOrder(Integer.MIN_VALUE);
        return registration;
    }

    /**
     * Registers the filter that ends sessions older than their absolute lifetime, after the session store and before
     * the security filters.
     *
     * @param lifetime the absolute lifetime, {@code 30d} unless {@value SessionLifetime#PROPERTY} says otherwise
     * @param clock    the clock
     * @return the registration
     */
    @NotNull
    @Bean
    public FilterRegistrationBean<SessionLifetime> sessionLifetime(
            @NotNull @Value("${" + SessionLifetime.PROPERTY + ":30d}") final Duration lifetime,
            @NotNull final Clock clock) {
        final FilterRegistrationBean<SessionLifetime> registration = new FilterRegistrationBean<>(
                new SessionLifetime(lifetime, clock));
        registration.setOrder(SECURITY_FILTER_ORDER - 1);
        return registration;
    }

    /**
     * Keeps the CSRF token in the {@code XSRF-TOKEN} cookie, readable by the web interface, which sends it back in
     * the {@code X-XSRF-TOKEN} header. Shared with {@link BrowserSession}, which replaces the token at each sign-in
     * step.
     *
     * @return the repository
     */
    @NotNull
    @Bean
    public CsrfTokenRepository csrfTokens() {
        return CookieCsrfTokenRepository.withHttpOnlyFalse();
    }

    /**
     * The filter chain of the HTTP interface.
     *
     * @param http                      Spring Security's builder
     * @param securityContextRepository keeps the signed-in account in the session
     * @param csrfTokens                keeps the CSRF token in its cookie
     * @param controllers               the handler mapping of the controllers, to tell unknown addresses apart
     * @param contentPolicy             what pages may load and run
     * @return the chain
     * @throws Exception if the chain cannot be built
     */
    @NotNull
    @Bean
    public SecurityFilterChain securityFilterChain(
            @NotNull final HttpSecurity http,
            @NotNull final SecurityContextRepository securityContextRepository,
            @NotNull final CsrfTokenRepository csrfTokens,
            @NotNull @Qualifier("requestMappingHandlerMapping")
            final ObjectProvider<RequestMappingHandlerMapping> controllers,
            @NotNull final ContentSecurityPolicy contentPolicy) throws Exception {
        final ProblemResponses problems = new ProblemResponses();
        http
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/api/openapi", "/api/openapi/**",
                                "/api/v1/instance")
                        .permitAll()
                        .requestMatchers("/api/v1/setup", "/api/v1/session", "/api/v1/session/**", "/api/v1/sign-in",
                                "/api/v1/sign-in/**", "/api/v1/registration", "/api/v1/registration/**",
                                "/api/v1/password-reset", "/api/v1/password-reset/**")
                        .permitAll()
                        // The proposal process answers public reads to anybody and decides on writes itself, from
                        // the signed-in person it is told.
                        .requestMatchers("/api/v1/presets", "/api/v1/projects", "/api/v1/projects/**")
                        .permitAll()
                        // Feed readers and mail programs have no session: a secret feed key or a signed
                        // unsubscribe link in the address is the whole proof, checked by the endpoint.
                        .requestMatchers("/api/v1/feeds/**", "/api/v1/unsubscribe")
                        .permitAll()
                        .requestMatchers("/api/**").access(new SignedInOrUnknown(controllers))
                        .anyRequest().permitAll())
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens)
                        // A one-click unsubscribe comes from the mail program, with no cookie and no token.
                        .ignoringRequestMatchers("/api/v1/unsubscribe"))
                .headers(headers -> headers.referrerPolicy(referrer -> referrer.policy(
                        ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN))
                        .contentSecurityPolicy(policy -> policy.policyDirectives(contentPolicy.directives())))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable());
        return http.build();
    }
}
