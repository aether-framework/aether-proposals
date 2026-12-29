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

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/**
 * What an agent token may do: read only, or read and change.
 *
 * <p>The scope narrows the person's rights and never widens them: a write token can change exactly what its person
 * may change, and a read token nothing at all.
 *
 * <p>Thread safety: immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum AgentTokenScope {

    /**
     * Reads what the person may read; every change is refused.
     */
    READ,

    /**
     * Reads and changes what the person may read and change.
     */
    WRITE;

    /**
     * Returns the word the API uses for the scope.
     *
     * @return {@code read} or {@code write}
     */
    @NotNull
    @JsonValue
    public String code() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns whether the scope allows changes.
     *
     * @return {@code true} for {@link #WRITE}
     */
    public boolean writes() {
        return this == WRITE;
    }
}
