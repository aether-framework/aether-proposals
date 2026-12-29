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


package de.splatgames.aether.proposals.server.exchange.format;

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The format a project uses until its owner stores one of their own.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExchangeFormat
 */
public final class ExchangeFormats {

    /**
     * Not to be created: the class has only static methods.
     */
    private ExchangeFormats() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the format derived from a template: files named {@code {prefix}-{number}-{slug}.md}, the title line
     * {@code # {prefix}-{number}: {title}}, a header table with the number (labeled with the prefix), the title, the
     * group (if the template has groups), the state as {@code Status} and every field under its name, sections headed
     * {@code ## }, and an index table in {@code README.md}. Every state, group and section is written under its name.
     *
     * @param template the template
     * @param prefix   the project's number prefix, such as {@code XIP}
     * @return the format; it passes
     *         {@link ExchangeFormatValidator#validate(ExchangeFormat, TemplateDefinition, String)} for this template
     *         unless two of its names collide or a field name holds {@code |}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ExchangeFormat derive(@NotNull final TemplateDefinition template, @NotNull final String prefix) {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(prefix, "prefix");
        final boolean groups = !template.groups().isEmpty();
        final List<ValueMapping> header = new ArrayList<>();
        header.add(ValueMapping.of(prefix, ValueSource.NUMBER));
        header.add(ValueMapping.of("Title", ValueSource.TITLE));
        if (groups) {
            header.add(ValueMapping.of("Group", ValueSource.GROUP));
        }
        header.add(ValueMapping.of("Status", ValueSource.STATE));
        for (final FieldDefinition field : template.fields()) {
            header.add(ValueMapping.field(field.name(), field.key(), null));
        }
        final List<ValueMapping> columns = new ArrayList<>(List.of(ValueMapping.of(prefix, ValueSource.LINK),
                ValueMapping.of("Title", ValueSource.TITLE)));
        if (groups) {
            columns.add(ValueMapping.of("Group", ValueSource.GROUP));
        }
        columns.add(ValueMapping.of("Status", ValueSource.STATE));
        return new ExchangeFormat("{prefix}-{number}-{slug}.md", "# {prefix}-{number}: {title}", null, header, null,
                null, null, null, new IndexFormat("README.md", columns,
                        groups ? IndexOrder.GROUP_THEN_NUMBER : IndexOrder.NUMBER), null);
    }
}
