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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A token just created, with the secret its person sees this once and never again.
 *
 * <p>{@link #toString()} leaves the secret out, so a created token written to a log never carries it.
 *
 * <p>Thread safety: immutable.
 *
 * @param token  the stored token
 * @param secret the token an agent sends as {@code Authorization: Bearer <secret>}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CreatedAgentToken(@NotNull AgentToken token, @NotNull String secret) {

    /**
     * Checks the components.
     *
     * @param token  the stored token
     * @param secret the token an agent sends as {@code Authorization: Bearer <secret>}
     * @throws NullPointerException if a component is {@code null}
     */
    public CreatedAgentToken {
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(secret, "secret");
    }

    /**
     * Describes the token without its secret.
     *
     * @return the token's description
     */
    @NotNull
    @Override
    public String toString() {
        return "CreatedAgentToken[token=" + this.token + ", secret=(hidden)]";
    }
}
