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


package de.splatgames.aether.proposals.server.project;

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a new project is created with.
 *
 * <p>Instances are immutable and thread-safe. {@link ProjectService#create} checks the values.
 *
 * @param key          the key in addresses: 2 to 40 lower-case letters, digits and hyphens, starting with a letter
 * @param name         the name readers see, 1 to 120 characters
 * @param visibility   who can read the project
 * @param numberPrefix what proposal numbers start with: an upper-case letter and up to 9 more letters or digits
 * @param numberWidth  how many digits a number shows at least, 1 to 8
 * @param deciders     the people who decide on its proposals, at most {@value ProjectService#DECIDERS}
 * @param template     the first template version
 * @param description  what the project is about, up to {@value ProjectService#DESCRIPTION} characters; {@code null}
 *                     when not given
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record NewProject(@NotNull String key,
                         @NotNull String name,
                         @NotNull Visibility visibility,
                         @NotNull String numberPrefix,
                         int numberWidth,
                         @NotNull @Unmodifiable Set<PersonId> deciders,
                         @NotNull TemplateDefinition template,
                         @Nullable String description) {

    /**
     * Checks that no reference is missing and copies the deciders in order.
     *
     * @param key          the key
     * @param name         the name
     * @param visibility   the visibility
     * @param numberPrefix the number prefix
     * @param numberWidth  the number width
     * @param deciders     the deciders
     * @param template     the template
     * @param description  the description, or {@code null}
     * @throws NullPointerException if a non-null argument is {@code null} or {@code deciders} holds {@code null}
     */
    public NewProject {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(numberPrefix, "numberPrefix");
        Objects.requireNonNull(template, "template");
        final LinkedHashSet<PersonId> copy = new LinkedHashSet<>();
        Objects.requireNonNull(deciders, "deciders").forEach(decider -> copy.add(Objects.requireNonNull(decider,
                "decider")));
        deciders = Collections.unmodifiableSet(copy);
    }

    /**
     * Creates a new project without a description.
     *
     * @param key          the key
     * @param name         the name
     * @param visibility   the visibility
     * @param numberPrefix the number prefix
     * @param numberWidth  the number width
     * @param deciders     the deciders
     * @param template     the template
     * @throws NullPointerException if an argument is {@code null} or {@code deciders} holds {@code null}
     */
    public NewProject(@NotNull final String key, @NotNull final String name, @NotNull final Visibility visibility,
                      @NotNull final String numberPrefix, final int numberWidth,
                      @NotNull final Set<PersonId> deciders, @NotNull final TemplateDefinition template) {
        this(key, name, visibility, numberPrefix, numberWidth, deciders, template, null);
    }
}
