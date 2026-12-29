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


package de.splatgames.aether.proposals.server.agent.token.web;

import de.splatgames.aether.proposals.server.agent.token.AgentTokens;
import de.splatgames.aether.proposals.server.agent.token.web.AgentTokenBodies.CreatedTokenView;
import de.splatgames.aether.proposals.server.agent.token.web.AgentTokenBodies.NewTokenBody;
import de.splatgames.aether.proposals.server.agent.token.web.AgentTokenBodies.TokenView;
import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.platform.web.Required;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in person's agent tokens: list, create, revoke.
 *
 * <p>Reached only with a browser session; an agent token is accepted on {@code /mcp} alone, so no agent can manage the
 * tokens agents run on.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Agent tokens", description = "The tokens through which agents act for the signed-in person on the MCP "
        + "endpoint /mcp.")
@RestController
@RequestMapping(path = "/api/v1/agent-tokens", produces = MediaType.APPLICATION_JSON_VALUE)
public class AgentTokenController {

    /**
     * Manages the tokens.
     */
    @NotNull
    private final AgentTokens tokens;

    /**
     * Names the signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Checks that the person proved recently that it is them.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Creates the controller.
     *
     * @param tokens  manages the tokens
     * @param current names the signed-in account
     * @param clock   tells the time
     * @param browser checks that the person proved recently that it is them
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentTokenController(@NotNull final AgentTokens tokens,
                                @NotNull final CurrentAccount current,
                                @NotNull final Clock clock,
                                @NotNull final BrowserSession browser) {
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.current = Objects.requireNonNull(current, "current");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.browser = Objects.requireNonNull(browser, "browser");
    }

    /**
     * Lists the signed-in person's tokens.
     *
     * @return the tokens, newest first
     */
    @NotNull
    @Unmodifiable
    @Operation(summary = "Lists the own agent tokens", description = "Returns every token of the signed-in person, "
            + "newest first, revoked and expired ones included. Secrets are never returned; the hint shows a token's "
            + "last four characters.")
    @ApiResponse(responseCode = "200", description = "The tokens.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account must first set a sign-in method or a second "
            + "factor.")
    @GetMapping
    public List<TokenView> list() {
        return this.tokens.list(this.current.require()).stream()
                .map(token -> TokenView.of(token, this.clock.instant())).toList();
    }

    /**
     * Creates a token for the signed-in person.
     *
     * @param body    the name, scope and expiry
     * @param request the request, whose session must hold a recent proof
     * @return the token with its secret
     */
    @NotNull
    @Operation(summary = "Creates an agent token", description = "Creates a token through which an agent acts for "
            + "the signed-in person on /mcp, and returns its secret this once; only a hash is stored. The token never "
            + "exceeds the person's rights; a read token cannot change anything. Every change made with it is marked "
            + "in the trail as an agent's, under the token's name. Written to the security log.")
    @ApiResponse(responseCode = "201", description = "The token and its secret.")
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION + " A scope other than read or write is "
            + "refused with field scope and the allowed words in allowed.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required), or the account must "
            + "first set a sign-in method or a second factor.")
    @ApiResponse(responseCode = "409", description = "Another token of the person that is not revoked has the name "
            + "(agent-token-name-taken, with token and field).")
    @ApiResponse(responseCode = "422", description = "The name is too long or has control or invisible formatting "
            + "characters, the expiry is not in the future or beyond the instance's longest token lifetime, a token "
            + "that never expires is not allowed here, or the person holds 50 tokens that are not revoked. The "
            + "extension member field names the refused field (name, expiresAt or neverExpires); a lifetime refusal "
            + "adds maxLifetimeDays.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedTokenView create(@RequestBody @NotNull final NewTokenBody body,
                                   @NotNull final HttpServletRequest request) {
        Required.in().value("name", body.name()).value("scope", body.scope()).check();
        final Account owner = this.current.require();
        this.browser.requireRecent(request);
        return CreatedTokenView.of(this.tokens.create(owner, body.name(),
                Objects.requireNonNull(body.scope()), body.expiresAt(), Boolean.TRUE.equals(body.neverExpires())),
                this.clock.instant());
    }

    /**
     * Revokes one of the signed-in person's tokens.
     *
     * @param id the token's id
     * @return the token, revoked
     */
    @NotNull
    @Operation(summary = "Revokes an agent token", description = "Revokes the token; the next call made with it is "
            + "refused. It stays in the list as revoked. Revoking a revoked token changes nothing. Written to the "
            + "security log.")
    @ApiResponse(responseCode = "200", description = "The token, revoked.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account must first set a sign-in method or a second "
            + "factor.")
    @ApiResponse(responseCode = "404", description = "The person has no such token.")
    @DeleteMapping("/{id}")
    public TokenView revoke(@Parameter(description = "The token's id.") @PathVariable("id") @NotNull final UUID id) {
        return TokenView.of(this.tokens.revoke(this.current.require(), id), this.clock.instant());
    }
}
