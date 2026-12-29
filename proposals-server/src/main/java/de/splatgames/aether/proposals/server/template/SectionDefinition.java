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
 * A section of a proposal's text: one Markdown field with a title and help, in the order the template lists them.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key          the stable key, for example {@code motivation}; lower-case letters, digits and hyphens. Texts
 *                     are stored under the key, so renaming the title never touches them
 * @param title        the heading readers see, for example {@code Motivation}
 * @param help         what belongs in the section, shown to writers; empty for none
 * @param requiredFrom the key of the first state in which the section must be filled, or {@code null} if it never
 *                     must
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateDefinition#requiredIn(String, String)
 */
public record SectionDefinition(@NotNull String key,
                                @NotNull String title,
                                @NotNull String help,
                                @Nullable String requiredFrom) {

    /**
     * Checks the values and turns a missing help text into an empty one.
     *
     * @param key          the key
     * @param title        the heading
     * @param help         the help text, or {@code null} for none
     * @param requiredFrom the first state that requires the section, or {@code null}
     * @throws NullPointerException if {@code key} or {@code title} is {@code null}
     */
    public SectionDefinition(@NotNull final String key,
                             @NotNull final String title,
                             @Nullable final String help,
                             @Nullable final String requiredFrom) {
        this.key = Objects.requireNonNull(key, "key");
        this.title = Objects.requireNonNull(title, "title");
        this.help = help == null ? "" : help;
        this.requiredFrom = requiredFrom;
    }
}
