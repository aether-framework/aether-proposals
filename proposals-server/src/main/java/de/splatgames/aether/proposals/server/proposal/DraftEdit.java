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


package de.splatgames.aether.proposals.server.proposal;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A change to a proposal's draft: the complete editable text, and the versions it was written against.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param draftVersion    the draft's save count the change started from
 * @param templateVersion the template version the change was written for
 * @param title           the title
 * @param group           the group key, or {@code null} for none
 * @param fields          every field value by field key; a missing or empty value clears the field
 * @param sections        every section text by section key; a missing or empty text clears the section
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DraftEdit(long draftVersion,
                        int templateVersion,
                        @NotNull String title,
                        @Nullable String group,
                        @NotNull @Unmodifiable Map<String, String> fields,
                        @NotNull @Unmodifiable Map<String, String> sections) {

    /**
     * Checks the values and copies the maps; missing maps become empty ones.
     *
     * @param draftVersion    the save count
     * @param templateVersion the template version
     * @param title           the title
     * @param group           the group, or {@code null}
     * @param fields          the field values, or {@code null}
     * @param sections        the section texts, or {@code null}
     * @throws NullPointerException if {@code title} is {@code null} or a map holds {@code null}
     */
    public DraftEdit {
        Objects.requireNonNull(title, "title");
        fields = copy(fields);
        sections = copy(sections);
    }

    /**
     * Copies a map into a sorted, unmodifiable one.
     *
     * @param map the map, or {@code null}
     * @return the copy
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> copy(@Nullable final Map<String, String> map) {
        final TreeMap<String, String> copy = new TreeMap<>();
        if (map != null) {
            map.forEach((key, value) -> copy.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value,
                    "value")));
        }
        return Collections.unmodifiableMap(copy);
    }
}
