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


package de.splatgames.aether.proposals.server.proposal.content;

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Finds the header field values a template definition refuses, so that a template change never leaves a draft its
 * authors can no longer save.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FieldValues {

    /**
     * Not to be created: the class has only static methods.
     */
    private FieldValues() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the fields among the given ones whose non-blank value in a text the template refuses.
     *
     * @param content  the text, already in the template's shape
     * @param template the template
     * @param fields   the keys of the fields to look at
     * @return the keys whose value is refused, in the given order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<String> refused(@NotNull final ProposalContent content,
                                       @NotNull final TemplateDefinition template,
                                       @NotNull final Collection<String> fields) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(template, "template");
        return fields.stream().filter(key -> {
            final String value = content.fields().get(key);
            if (value == null || value.isBlank()) {
                return false;
            }
            final FieldDefinition field = template.findField(key).orElse(null);
            return field != null && ContentRules.fieldProblem(field, value).isPresent();
        }).toList();
    }
}
