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


package de.splatgames.aether.proposals.server.agent.token;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One agent token as its person sees it in the list: never the token itself, only its last characters.
 *
 * <p>Thread safety: immutable.
 *
 * @param id         the token's id
 * @param name       the name the person gave it; the trail shows it as the agent's name
 * @param scope      what it may do
 * @param hint       the last four characters of the token, to tell tokens apart
 * @param createdAt  when it was created
 * @param expiresAt  when it stops working, or {@code null} for never
 * @param lastUsedAt when an agent last used it, to the minute, or {@code null} for never
 * @param revokedAt  when its person revoked it, or {@code null} while it is not revoked
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AgentToken(@NotNull UUID id,
                         @NotNull String name,
                         @NotNull AgentTokenScope scope,
                         @NotNull String hint,
                         @NotNull Instant createdAt,
                         @Nullable Instant expiresAt,
                         @Nullable Instant lastUsedAt,
                         @Nullable Instant revokedAt) {

    /**
     * Checks the required components.
     *
     * @param id         the token's id
     * @param name       the name the person gave it; the trail shows it as the agent's name
     * @param scope      what it may do
     * @param hint       the last four characters of the token, to tell tokens apart
     * @param createdAt  when it was created
     * @param expiresAt  when it stops working, or {@code null} for never
     * @param lastUsedAt when an agent last used it, to the minute, or {@code null} for never
     * @param revokedAt  when its person revoked it, or {@code null} while it is not revoked
     * @throws NullPointerException if a required component is {@code null}
     */
    public AgentToken {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(hint, "hint");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    /**
     * Returns whether the token works at the given time: not revoked and not expired. A token expires at the instant
     * {@link #expiresAt()} names.
     *
     * @param now the time
     * @return whether an agent may use it
     * @throws NullPointerException if {@code now} is {@code null}
     */
    public boolean live(@NotNull final Instant now) {
        Objects.requireNonNull(now, "now");
        return this.revokedAt == null && (this.expiresAt == null || now.isBefore(this.expiresAt));
    }
}
