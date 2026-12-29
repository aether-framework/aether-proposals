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

import de.splatgames.aether.proposals.server.agent.token.AgentToken;
import de.splatgames.aether.proposals.server.agent.token.AgentTokenScope;
import de.splatgames.aether.proposals.server.agent.token.CreatedAgentToken;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The bodies of the agent token API.
 *
 * <p>Thread safety: the records are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentTokenBodies {

    /**
     * Holds the records only.
     *
     * @throws AssertionError always
     */
    private AgentTokenBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A token to create.
     *
     * @param name      the name
     * @param scope     what it may do
     * @param expiresAt    when it stops working, or {@code null} for the default lifetime
     * @param neverExpires {@code true} for a token that never expires, where the instance allows it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A token to create.")
    public record NewTokenBody(
            @Schema(description = "The name, 1 to 60 characters; the trail shows it as the agent's name. No two tokens "
                    + "of a person that are not revoked share a name.", example = "Claude Code on my laptop",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String name,
            @Schema(description = "What the token may do: read, or read and change (write). Either way it never "
                    + "exceeds what its person may do.", allowableValues = {"read", "write"}, example = "write",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable AgentTokenScope scope,
            @Schema(description = "When the token stops working; must lie in the future and within the instance's "
                    + "longest token lifetime (365 days unless an administrator set another). Left out, the token "
                    + "works for 90 days, or the longest lifetime if shorter.", example = "2027-06-30T00:00:00Z")
            @Nullable Instant expiresAt,
            @Schema(description = "true for a token that works until it is revoked; only where an administrator "
                    + "lifted the bound on token lifetimes. Not together with expiresAt.")
            @Nullable Boolean neverExpires) {
    }

    /**
     * A token as the list shows it.
     *
     * @param id         the token's id
     * @param name       the name
     * @param scope      what it may do
     * @param hint       the last four characters of the secret
     * @param createdAt  when it was created
     * @param expiresAt  when it stops working, or {@code null} for never
     * @param lastUsedAt when an agent last used it, or {@code null}
     * @param revokedAt  when it was revoked, or {@code null}
     * @param live       whether an agent can use it now
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "An agent token, without its secret.")
    public record TokenView(
            @Schema(description = "The token's id.") @NotNull UUID id,
            @Schema(description = "The name.", example = "Claude Code on my laptop") @NotNull String name,
            @Schema(description = "What it may do.", allowableValues = {"read", "write"})
            @NotNull AgentTokenScope scope,
            @Schema(description = "The last four characters of the secret, to tell tokens apart.", example = "x9Qa")
            @NotNull String hint,
            @Schema(description = "When it was created.") @NotNull Instant createdAt,
            @Schema(description = "When it stops working; absent for never.") @Nullable Instant expiresAt,
            @Schema(description = "When an agent last used it, to the minute; absent for never.")
            @Nullable Instant lastUsedAt,
            @Schema(description = "When its person revoked it; absent while it is not revoked.")
            @Nullable Instant revokedAt,
            @Schema(description = "Whether an agent can use it now: not revoked and not expired.") boolean live) {

        /**
         * Checks the required components.
         *
         * @param id         the token's id
         * @param name       the name
         * @param scope      what it may do
         * @param hint       the last four characters of the secret
         * @param createdAt  when it was created
         * @param expiresAt  when it stops working, or {@code null} for never
         * @param lastUsedAt when an agent last used it, or {@code null}
         * @param revokedAt  when it was revoked, or {@code null}
         * @param live       whether an agent can use it now
         * @throws NullPointerException if a required component is {@code null}
         */
        public TokenView {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(hint, "hint");
            Objects.requireNonNull(createdAt, "createdAt");
        }

        /**
         * Shows a token as seen at a time.
         *
         * @param token the token
         * @param now   the time
         * @return the view
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        public static TokenView of(@NotNull final AgentToken token, @NotNull final Instant now) {
            return new TokenView(token.id(), token.name(), token.scope(), token.hint(), token.createdAt(),
                    token.expiresAt(), token.lastUsedAt(), token.revokedAt(), token.live(now));
        }
    }

    /**
     * A token just created, with its secret.
     *
     * @param token  the token
     * @param secret the secret, shown this once
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A token just created, with its secret, which is shown this once.")
    public record CreatedTokenView(
            @Schema(description = "The token.") @NotNull TokenView token,
            @Schema(description = "The secret an agent sends as \"Authorization: Bearer <secret>\" to /mcp. It is "
                    + "shown this once; only its hash is stored.", example = "apt_3q2-7wEk...")
            @NotNull String secret) {

        /**
         * Checks the components.
         *
         * @param token  the token
         * @param secret the secret, shown this once
         * @throws NullPointerException if a component is {@code null}
         */
        public CreatedTokenView {
            Objects.requireNonNull(token, "token");
            Objects.requireNonNull(secret, "secret");
        }

        /**
         * Shows a token just created.
         *
         * @param created the token and its secret
         * @param now     the time
         * @return the view
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        public static CreatedTokenView of(@NotNull final CreatedAgentToken created, @NotNull final Instant now) {
            return new CreatedTokenView(TokenView.of(created.token(), now), created.secret());
        }

        /**
         * Describes the view without its secret.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "CreatedTokenView[token=" + this.token + ", secret=(hidden)]";
        }
    }
}
