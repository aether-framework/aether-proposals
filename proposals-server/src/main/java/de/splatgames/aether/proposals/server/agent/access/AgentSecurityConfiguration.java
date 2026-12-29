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


package de.splatgames.aether.proposals.server.agent.access;

import de.splatgames.aether.proposals.server.agent.token.AgentTokens;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/**
 * The security filter chain of the MCP endpoint: agent tokens only, no session, no CSRF token.
 *
 * <p>It matches {@value #PATH} and nothing else and runs before the browser's chain. Agent tokens are accepted here
 * alone; every other address keeps the browser's chain, so a token can never reach the account, token or
 * administration API. CSRF protection is not needed: the token travels in a header a browser never adds on its own.
 *
 * <p>The filter is created inside the chain, not as a bean, so it does not also run for every other request.
 *
 * <p>Thread safety: configuration; the beans are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class AgentSecurityConfiguration {

    /**
     * The address of the MCP endpoint.
     */
    @NotNull
    public static final String PATH = "/mcp";

    /**
     * Creates the configuration.
     */
    public AgentSecurityConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Builds the chain of the MCP endpoint.
     *
     * @param http     the builder
     * @param tokens   checks tokens
     * @param accounts tells what an account still has to set up
     * @param throttle slows down an address that keeps presenting tokens that do not work
     * @param events   logs the first refusal of a throttled address
     * @return the chain
     * @throws Exception if the chain cannot be built
     */
    @NotNull
    @Bean
    @Order(1)
    public SecurityFilterChain agentFilterChain(@NotNull final HttpSecurity http,
                                                @NotNull final AgentTokens tokens,
                                                @NotNull final CurrentAccount accounts,
                                                @NotNull final SignInThrottle throttle,
                                                @NotNull final SecurityEvents events) throws Exception {
        http
                .securityMatcher(PATH, PATH + "/**")
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable())
                .requestCache(cache -> cache.disable())
                .anonymous(anonymous -> anonymous.disable())
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .addFilterBefore(new AgentBearerFilter(tokens, accounts, throttle, events), AuthorizationFilter.class);
        return http.build();
    }
}
