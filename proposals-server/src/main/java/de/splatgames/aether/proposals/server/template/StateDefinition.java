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
 * A state a proposal can be in: its key, the name the project shows, its fixed kind and what may happen to the text.
 *
 * <p>Instances are immutable and thread-safe. Whether the values are valid (key form, unique keys) is checked by
 * {@link TemplateValidator}, so a template read from a request can be reported on as a whole.
 *
 * @param key         the stable key, for example {@code review}; lower-case letters, digits and hyphens
 * @param name        the name readers see, for example {@code Final comment period}
 * @param kind        the fixed meaning
 * @param text        whether the text may change in this state
 * @param description what the state means, shown to readers; empty for none
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StateDefinition(@NotNull String key,
                              @NotNull String name,
                              @NotNull StateKind kind,
                              @NotNull TextPolicy text,
                              @NotNull String description) {

    /**
     * Checks the values and turns a missing description into an empty one.
     *
     * @param key         the key
     * @param name        the name
     * @param kind        the kind
     * @param text        the text policy
     * @param description the description, or {@code null} for none
     * @throws NullPointerException if {@code key}, {@code name}, {@code kind} or {@code text} is {@code null}
     */
    public StateDefinition(@NotNull final String key,
                           @NotNull final String name,
                           @NotNull final StateKind kind,
                           @NotNull final TextPolicy text,
                           @Nullable final String description) {
        this.key = Objects.requireNonNull(key, "key");
        this.name = Objects.requireNonNull(name, "name");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.text = Objects.requireNonNull(text, "text");
        this.description = description == null ? "" : description;
    }
}
