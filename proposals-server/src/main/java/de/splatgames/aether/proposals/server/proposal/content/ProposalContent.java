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

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The text of a proposal at one moment: the draft, or a published version.
 *
 * <p>Header field values and section texts are stored by key. A key the template does not have never appears here:
 * the server refuses it on save, and template changes move such text into {@link #retired()}. Line endings in section
 * texts are stored as typed; a missing value and an empty one mean the same, so empty values are not kept.
 *
 * <p>Instances are immutable and thread-safe; the maps are sorted by key, so equal texts are equal records and
 * serialize to the same bytes.
 *
 * @param title    the title, possibly empty in an early draft
 * @param group    the key of the group, or {@code null} if none is chosen or the template has no groups
 * @param fields   the header field values by key; empty values left out
 * @param sections the section texts (Markdown) by key; empty texts left out
 * @param retired  what template changes took out of the text
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProposalContent(@NotNull String title,
                              @Nullable String group,
                              @NotNull @Unmodifiable Map<String, String> fields,
                              @NotNull @Unmodifiable Map<String, String> sections,
                              @NotNull RetiredContent retired) {

    /**
     * Checks the values, sorts the maps and leaves out empty values.
     *
     * @param title    the title
     * @param group    the group, or {@code null}
     * @param fields   the field values, or {@code null} for none
     * @param sections the section texts, or {@code null} for none
     * @param retired  what was retired, or {@code null} for nothing
     * @throws NullPointerException if {@code title} is {@code null} or a map holds {@code null}
     */
    public ProposalContent(@NotNull final String title,
                           @Nullable final String group,
                           @Nullable final Map<String, String> fields,
                           @Nullable final Map<String, String> sections,
                           @Nullable final RetiredContent retired) {
        this.title = Objects.requireNonNull(title, "title");
        this.group = group == null || group.isEmpty() ? null : group;
        this.fields = withoutEmpty(fields);
        this.sections = withoutEmpty(sections);
        this.retired = retired == null ? RetiredContent.NONE : retired;
    }

    /**
     * Returns an empty text with a title.
     *
     * @param title the title
     * @return the text
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    public static ProposalContent titled(@NotNull final String title) {
        return new ProposalContent(title, null, null, null, null);
    }

    /**
     * Returns the text of a section.
     *
     * @param key the section key
     * @return the text, empty if the section is not filled
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public String section(@NotNull final String key) {
        return this.sections.getOrDefault(Objects.requireNonNull(key, "key"), "");
    }

    /**
     * Returns the value of a header field.
     *
     * @param key the field key
     * @return the value, empty if the field is not filled
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public String field(@NotNull final String key) {
        return this.fields.getOrDefault(Objects.requireNonNull(key, "key"), "");
    }

    /**
     * Returns a copy with other editable parts and the same retired part.
     *
     * @param title    the title
     * @param group    the group, or {@code null}
     * @param fields   the field values
     * @param sections the section texts
     * @return the copy
     * @throws NullPointerException if {@code title}, {@code fields} or {@code sections} is {@code null}
     */
    @NotNull
    public ProposalContent withEditable(@NotNull final String title,
                                        @Nullable final String group,
                                        @NotNull final Map<String, String> fields,
                                        @NotNull final Map<String, String> sections) {
        return new ProposalContent(title, group, Objects.requireNonNull(fields, "fields"),
                Objects.requireNonNull(sections, "sections"), this.retired);
    }

    /**
     * Returns a sorted copy of a map without its empty values.
     *
     * @param map the map, or {@code null}
     * @return the copy
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> withoutEmpty(@Nullable final Map<String, String> map) {
        if (map == null) {
            return Map.of();
        }
        final TreeMap<String, String> kept = new TreeMap<>();
        map.forEach((key, value) -> {
            Objects.requireNonNull(key, "key");
            if (!Objects.requireNonNull(value, "value").isEmpty()) {
                kept.put(key, value);
            }
        });
        return RetiredContent.sorted(kept);
    }

    /**
     * Returns the title and the number of filled parts, never the text itself.
     *
     * @return for example {@code ProposalContent[title=Standard library, fields=3, sections=10]}
     */
    @NotNull
    @Override
    public String toString() {
        final String shown = this.title.length() <= 80 ? this.title : this.title.substring(0, 80) + "...";
        return "ProposalContent[title=" + shown + ", fields=" + this.fields.size() + ", sections="
                + this.sections.size() + "]";
    }
}
