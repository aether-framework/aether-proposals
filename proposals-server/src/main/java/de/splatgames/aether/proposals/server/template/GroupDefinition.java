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


package de.splatgames.aether.proposals.server.template;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A group proposals are sorted into, such as a line of work. A template with groups asks every proposal for exactly
 * one of them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key         the stable key, for example {@code bonsai}
 * @param name        the name readers see, for example {@code Bonsai}
 * @param description what belongs in the group; empty for none
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GroupDefinition(@NotNull String key, @NotNull String name, @NotNull String description) {

    /**
     * Checks the values and turns a missing description into an empty one.
     *
     * @param key         the key
     * @param name        the name
     * @param description the description, or {@code null} for none
     * @throws NullPointerException if {@code key} or {@code name} is {@code null}
     */
    public GroupDefinition(@NotNull final String key, @NotNull final String name, @Nullable final String description) {
        this.key = Objects.requireNonNull(key, "key");
        this.name = Objects.requireNonNull(name, "name");
        this.description = description == null ? "" : description;
    }
}
