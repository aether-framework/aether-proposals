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

import de.splatgames.aether.proposals.server.template.GroupDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * How a project's proposals are written as Markdown files: the file name, the title line, the header table, the
 * section headings, the names states and groups are written under, the generated index and the files kept verbatim.
 *
 * <p>A proposal file has this shape, every line ending in a line feed and the file in exactly one:
 * <pre>
 * # XIP-0007: Mutating methods          the title line
 *                                       a blank line
 * | Field | Value |                     the header table: the two header labels,
 * |---|---|                             the rule,
 * | XIP | 0007 |                        and one row per header mapping, in order
 * ...
 *                                       a blank line
 * ## Summary                            every section of the template, in its order,
 *                                       headed with the section prefix and its title,
 * The text, byte for byte.              a blank line, the text (left out when empty),
 *                                       and a blank line before the next heading
 * ## Motivation
 * </pre>
 * A format without header mappings has no table and no blank line after it.
 *
 * <p>The patterns know these placeholders: {@code {prefix}} (the project's number prefix), {@code {number}} (the
 * number with the project's width), {@code {slug}} (the title in lower case, parenthesized parts left out, every run
 * of other characters than {@code a-z} and {@code 0-9} turned into one hyphen; {@code proposal} if nothing is left)
 * and, in the title line only, {@code {title}}.
 *
 * <p>States, groups and sections are written under their names in the template unless {@link #stateNames()},
 * {@link #groupNames()} or {@link #sectionTitles()} give another one for their key.
 *
 * <h2>Example</h2>
 * The format of the XINI project:
 * {@snippet lang=java :
 * ExchangeFormat xini = new ExchangeFormat("{prefix}-{number}-{slug}.md", "# {prefix}-{number}: {title}",
 *         List.of("Field", "Value"),
 *         List.of(ValueMapping.of("XIP", ValueSource.NUMBER), ValueMapping.of("Title", ValueSource.TITLE),
 *                 ValueMapping.of("Project", ValueSource.GROUP), ValueMapping.field("Author", "author", null),
 *                 ValueMapping.of("Status", ValueSource.STATE),
 *                 ValueMapping.field("Target", "target", "unscheduled"),
 *                 ValueMapping.field("Language level", "language-level", "none"),
 *                 ValueMapping.field("Created", "created", null),
 *                 ValueMapping.field("Issues", "issues", "none yet")),
 *         "## ", null, null, null,
 *         new IndexFormat("README.md", List.of(ValueMapping.of("XIP", ValueSource.LINK),
 *                 ValueMapping.of("Title", ValueSource.TITLE), ValueMapping.of("Project", ValueSource.GROUP),
 *                 ValueMapping.of("Status", ValueSource.STATE),
 *                 ValueMapping.field("Target", "target", "unscheduled")), IndexOrder.GROUP_THEN_NUMBER),
 *         List.of("TEMPLATE.md"));
 * }
 *
 * <p>Instances are immutable and thread-safe; the maps are sorted by key, so equal formats serialize to the same
 * bytes. Whether a format fits a template is checked by {@link ExchangeFormatValidator}.
 *
 * @param fileName      the file name pattern, such as {@code {prefix}-{number}-{slug}.md}
 * @param titleLine     the pattern of the first line, such as {@code # {prefix}-{number}: {title}}
 * @param headerLabels  the two labels of the header table's header row, such as {@code Field} and {@code Value}
 * @param header        the rows of the header table, in order
 * @param sectionPrefix what starts a section heading, such as {@code ## }
 * @param stateNames    the names states are written under, by state key, where they differ from the template's
 * @param groupNames    the names groups are written under, by group key, where they differ from the template's
 * @param sectionTitles the headings of sections, by section key, where they differ from the template's titles
 * @param index         the generated index, or {@code null} for none
 * @param companions    the names of further files kept as they were imported and exported unchanged, such as
 *                      {@code TEMPLATE.md}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExchangeFormats#derive(TemplateDefinition, String)
 */
public record ExchangeFormat(@NotNull String fileName,
                             @NotNull String titleLine,
                             @NotNull @Unmodifiable List<String> headerLabels,
                             @NotNull @Unmodifiable List<ValueMapping> header,
                             @NotNull String sectionPrefix,
                             @NotNull @Unmodifiable Map<String, String> stateNames,
                             @NotNull @Unmodifiable Map<String, String> groupNames,
                             @NotNull @Unmodifiable Map<String, String> sectionTitles,
                             @Nullable IndexFormat index,
                             @NotNull @Unmodifiable List<String> companions) {

    /**
     * Checks the values, copies the lists and sorts the maps.
     *
     * @param fileName      the file name pattern
     * @param titleLine     the title line pattern
     * @param headerLabels  the two header labels, or {@code null} for {@code Field} and {@code Value}
     * @param header        the header rows, or {@code null} for none
     * @param sectionPrefix the heading prefix, or {@code null} for {@code ## }
     * @param stateNames    the state names, or {@code null} for the template's
     * @param groupNames    the group names, or {@code null} for the template's
     * @param sectionTitles the section headings, or {@code null} for the template's
     * @param index         the index, or {@code null}
     * @param companions    the verbatim files, or {@code null} for none
     * @throws NullPointerException if {@code fileName} or {@code titleLine} is {@code null}, or a list or map holds
     *                              {@code null}
     */
    public ExchangeFormat(@NotNull final String fileName,
                          @NotNull final String titleLine,
                          @Nullable final List<String> headerLabels,
                          @Nullable final List<ValueMapping> header,
                          @Nullable final String sectionPrefix,
                          @Nullable final Map<String, String> stateNames,
                          @Nullable final Map<String, String> groupNames,
                          @Nullable final Map<String, String> sectionTitles,
                          @Nullable final IndexFormat index,
                          @Nullable final List<String> companions) {
        this.fileName = Objects.requireNonNull(fileName, "fileName");
        this.titleLine = Objects.requireNonNull(titleLine, "titleLine");
        this.headerLabels = headerLabels == null ? List.of("Field", "Value") : List.copyOf(headerLabels);
        this.header = header == null ? List.of() : List.copyOf(header);
        this.sectionPrefix = sectionPrefix == null ? "## " : sectionPrefix;
        this.stateNames = sorted(stateNames);
        this.groupNames = sorted(groupNames);
        this.sectionTitles = sorted(sectionTitles);
        this.index = index;
        this.companions = companions == null ? List.of() : List.copyOf(companions);
    }

    /**
     * Returns the name a state is written under.
     *
     * @param state the state
     * @return the format's name for it, or the state's own name
     * @throws NullPointerException if {@code state} is {@code null}
     */
    @NotNull
    public String writtenName(@NotNull final StateDefinition state) {
        return this.stateNames.getOrDefault(state.key(), state.name());
    }

    /**
     * Returns the name a group is written under.
     *
     * @param group the group
     * @return the format's name for it, or the group's own name
     * @throws NullPointerException if {@code group} is {@code null}
     */
    @NotNull
    public String writtenName(@NotNull final GroupDefinition group) {
        return this.groupNames.getOrDefault(group.key(), group.name());
    }

    /**
     * Returns the heading text of a section, without the prefix.
     *
     * @param section the section
     * @return the format's heading for it, or the section's title
     * @throws NullPointerException if {@code section} is {@code null}
     */
    @NotNull
    public String writtenTitle(@NotNull final SectionDefinition section) {
        return this.sectionTitles.getOrDefault(section.key(), section.title());
    }

    /**
     * Finds the state written under a name.
     *
     * @param template the template
     * @param written  the name in a file
     * @return the state, or empty if no state is written so
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<StateDefinition> findState(@NotNull final TemplateDefinition template,
                                               @NotNull final String written) {
        Objects.requireNonNull(written, "written");
        return template.states().stream().filter(state -> this.writtenName(state).equals(written)).findFirst();
    }

    /**
     * Finds the group written under a name.
     *
     * @param template the template
     * @param written  the name in a file
     * @return the group, or empty if no group is written so
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<GroupDefinition> findGroup(@NotNull final TemplateDefinition template,
                                               @NotNull final String written) {
        Objects.requireNonNull(written, "written");
        return template.groups().stream().filter(group -> this.writtenName(group).equals(written)).findFirst();
    }

    /**
     * Returns a sorted copy of a map.
     *
     * @param map the map, or {@code null}
     * @return the copy, empty for {@code null}
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> sorted(@Nullable final Map<String, String> map) {
        if (map == null) {
            return Map.of();
        }
        final TreeMap<String, String> copy = new TreeMap<>();
        map.forEach((key, value) -> copy.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value,
                "value")));
        return Collections.unmodifiableSortedMap(copy);
    }
}
