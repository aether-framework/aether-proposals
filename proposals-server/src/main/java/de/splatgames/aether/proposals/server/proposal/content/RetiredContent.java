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

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What template changes took out of a proposal's text: kept, visible and never deleted, so a renamed or removed
 * section loses nobody's words.
 *
 * <p>Instances are immutable and thread-safe; the maps are sorted by key.
 *
 * @param fields   values of retired header fields by their old key (a second retirement of the same key gets
 *                 {@code key~2} and so on)
 * @param sections texts of retired sections by their old key, numbered the same way
 * @param groups   the keys of retired groups the proposal was in, oldest first
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProposalContent
 */
public record RetiredContent(@NotNull @Unmodifiable Map<String, String> fields,
                             @NotNull @Unmodifiable Map<String, String> sections,
                             @NotNull @Unmodifiable List<String> groups) {

    /**
     * Nothing retired.
     */
    @NotNull
    public static final RetiredContent NONE = new RetiredContent(Map.of(), Map.of(), List.of());

    /**
     * Copies the values, sorting the maps by key and turning missing ones into empty ones.
     *
     * @param fields   the retired field values, or {@code null} for none
     * @param sections the retired section texts, or {@code null} for none
     * @param groups   the retired groups, or {@code null} for none
     * @throws NullPointerException if a map or the list holds {@code null}
     */
    public RetiredContent(@Nullable final Map<String, String> fields,
                          @Nullable final Map<String, String> sections,
                          @Nullable final List<String> groups) {
        this.fields = sorted(fields);
        this.sections = sorted(sections);
        this.groups = groups == null ? List.of() : List.copyOf(groups);
    }

    /**
     * Tells whether nothing was retired.
     *
     * @return {@code true} if all three parts are empty
     */
    public boolean isEmpty() {
        return this.fields.isEmpty() && this.sections.isEmpty() && this.groups.isEmpty();
    }

    /**
     * Returns a sorted, unmodifiable copy of a map.
     *
     * @param map the map, or {@code null}
     * @return the copy, empty for {@code null}
     */
    @NotNull
    @Unmodifiable
    static Map<String, String> sorted(@Nullable final Map<String, String> map) {
        if (map == null || map.isEmpty()) {
            return Map.of();
        }
        final TreeMap<String, String> copy = new TreeMap<>();
        map.forEach((key, value) -> copy.put(Objects.requireNonNull(key, "key"),
                Objects.requireNonNull(value, "value")));
        return Collections.unmodifiableMap(copy);
    }
}
