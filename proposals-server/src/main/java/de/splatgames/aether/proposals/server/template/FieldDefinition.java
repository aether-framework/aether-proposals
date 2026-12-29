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

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A header field of a proposal, shown as one input of a form: its key, label, type and from which state on it must be
 * filled.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key          the stable key, for example {@code target}; lower-case letters, digits and hyphens, never
 *                     {@code title} or {@code group}
 * @param name         the label, for example {@code Target}
 * @param type         what the value must look like
 * @param choices      the allowed values of a {@link FieldType#CHOICE} field in display order; empty for every other
 *                     type
 * @param requiredFrom the key of the first state in which the field must be filled, or {@code null} if it never must
 * @param help         what belongs in the field, shown beside it; empty for none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateDefinition#requiredIn(String, String)
 */
public record FieldDefinition(@NotNull String key,
                              @NotNull String name,
                              @NotNull FieldType type,
                              @NotNull @Unmodifiable List<String> choices,
                              @Nullable String requiredFrom,
                              @NotNull String help) {

    /**
     * Checks the values, copies the choices and turns missing lists and texts into empty ones.
     *
     * @param key          the key
     * @param name         the label
     * @param type         the type
     * @param choices      the choices, or {@code null} for none
     * @param requiredFrom the first state that requires the field, or {@code null}
     * @param help         the help text, or {@code null} for none
     * @throws NullPointerException if {@code key}, {@code name} or {@code type} is {@code null}, or a choice is
     *                              {@code null}
     */
    public FieldDefinition(@NotNull final String key,
                           @NotNull final String name,
                           @NotNull final FieldType type,
                           @Nullable final List<String> choices,
                           @Nullable final String requiredFrom,
                           @Nullable final String help) {
        this.key = Objects.requireNonNull(key, "key");
        this.name = Objects.requireNonNull(name, "name");
        this.type = Objects.requireNonNull(type, "type");
        this.choices = choices == null ? List.of() : List.copyOf(choices);
        this.requiredFrom = requiredFrom;
        this.help = help == null ? "" : help;
    }
}
