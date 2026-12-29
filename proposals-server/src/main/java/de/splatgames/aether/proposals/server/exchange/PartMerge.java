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


package de.splatgames.aether.proposals.server.exchange;

import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.exchange.format.ValueMapping;
import de.splatgames.aether.proposals.server.exchange.format.ValueSource;
import de.splatgames.aether.proposals.server.exchange.markdown.FileLayout;
import de.splatgames.aether.proposals.server.exchange.markdown.FileText;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Takes the parts a person really changed in a file into a proposal's stored text, and keeps every other part as
 * stored.
 *
 * <h2>Contract</h2>
 * A file cannot show everything the server stores: retired text is not in it at all, and some text written in the
 * tool comes out in the nearest form a file can hold (see the file writer), such as a value that equals its row's
 * empty text, which reads back as empty. So the file is compared part by part, title, group, every field and every
 * section, with the stored text as an export shows it, read back. A part that reads the same was not edited, and the
 * stored value stays, byte for byte; only a part that differs takes the file's value. Section texts that differ only in
 * line endings read the same. Retired text always stays.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PartMerge {

    /**
     * Not to be created: the class has only static methods.
     */
    private PartMerge() {
        throw new AssertionError("No instances");
    }

    /**
     * Merges a file into a stored text.
     *
     * @param layout  the project's layout
     * @param current the stored text, under the current template
     * @param shown   the stored text as an export shows it, read back; {@code null} if the export of it does not read
     *                back, in which case the stored text itself is compared
     * @param file    the file's text
     * @return the merged text, the parts the file changes and what both sides say in them
     */
    @NotNull
    static Merged merge(@NotNull final FileLayout layout,
                        @NotNull final ProposalContent current,
                        @Nullable final ProposalContent shown,
                        @NotNull final ProposalContent file) {
        final ProposalContent seen = shown == null ? current : shown;
        final ExchangeFormat format = layout.format();
        final List<String> changed = new ArrayList<>();
        final List<Difference> differences = new ArrayList<>();
        String title = current.title();
        if (!file.title().equals(seen.title())) {
            title = file.title();
            changed.add("the title");
            differences.add(new Difference("the title", file.title(), current.title()));
        }
        String group = current.group();
        if (!Objects.equals(file.group(), seen.group())) {
            group = file.group();
            final String part = label(format, ValueSource.GROUP, null, "the group");
            changed.add(part);
            differences.add(new Difference(part, Objects.toString(file.group(), ""),
                    Objects.toString(current.group(), "")));
        }
        final Map<String, String> fields = new TreeMap<>(current.fields());
        for (final FieldDefinition field : layout.template().fields()) {
            final String key = field.key();
            final String value = file.field(key);
            final String stored = current.field(key);
            final boolean keptEmpty = value.isEmpty() && stored.equals(empty(format, key));
            if (!value.equals(seen.field(key)) && !keptEmpty && !value.equals(stored)) {
                fields.put(key, value);
                final String part = label(format, ValueSource.FIELD, key, field.name());
                changed.add(part);
                differences.add(new Difference(part, value, stored));
            }
        }
        final Map<String, String> sections = new TreeMap<>(current.sections());
        for (final SectionDefinition section : layout.template().sections()) {
            final String key = section.key();
            final String value = file.section(key);
            if (!FileText.lineFeeds(value).equals(FileText.lineFeeds(seen.section(key)))
                    && !value.equals(current.section(key))) {
                sections.put(key, value);
                changed.add(format.writtenTitle(section));
                differences.add(new Difference(format.writtenTitle(section), value, current.section(key)));
            }
        }
        final ProposalContent merged = current.withEditable(title, group, fields, sections);
        return merged.equals(current) ? new Merged(merged, List.of(), List.of())
                : new Merged(merged, changed, differences);
    }

    /**
     * Returns the empty text of a field's header row.
     *
     * @param format the format
     * @param key    the field key
     * @return the empty text, or {@code null} if the field has no row or the row no empty text
     */
    @Nullable
    private static String empty(@NotNull final ExchangeFormat format, @NotNull final String key) {
        for (final ValueMapping row : format.header()) {
            if (row.source() == ValueSource.FIELD && key.equals(row.field()) && !row.empty().isEmpty()) {
                return row.empty();
            }
        }
        return null;
    }

    /**
     * Returns the label of a header row, for a report.
     *
     * @param format   the format
     * @param source   what the row shows
     * @param field    the field key for a field row, otherwise {@code null}
     * @param fallback the text when the header has no such row
     * @return the label
     */
    @NotNull
    private static String label(@NotNull final ExchangeFormat format,
                                @NotNull final ValueSource source,
                                @Nullable final String field,
                                @NotNull final String fallback) {
        for (final ValueMapping row : format.header()) {
            if (row.source() == source && Objects.equals(row.field(), field)) {
                return row.label();
            }
        }
        return fallback;
    }

    /**
     * A merged text.
     *
     * @param content the stored text with the file's changed parts
     * @param changed     the labels of the parts the file changes, in file order; empty if it changes none
     * @param differences per changed part, in the same order, what the file and the stored text say
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Merged(@NotNull ProposalContent content,
                  @NotNull @Unmodifiable List<String> changed,
                  @NotNull @Unmodifiable List<Difference> differences) {

        /**
         * Checks the values and copies the lists.
         *
         * @param content     the stored text with the file's changed parts
         * @param changed     the labels of the parts the file changes, in file order; empty if it changes none
         * @param differences per changed part, in the same order, what the file and the stored text say
         * @throws NullPointerException if a reference is {@code null}
         */
        Merged {
            Objects.requireNonNull(content, "content");
            changed = List.copyOf(changed);
            differences = List.copyOf(differences);
        }
    }
}
