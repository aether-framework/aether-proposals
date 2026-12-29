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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One row of a proposal file's header table, or one column of the index: its label and where its value comes from.
 *
 * <p>A proposal without a value is written with {@link #empty()}, and a file that holds exactly that text is read as
 * "no value". XINI writes a proposal without issues as {@code none yet} and one without a release as
 * {@code unscheduled}; both are stored as empty values and written back the same way.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param label  the label as the file writes it, such as {@code Language level}
 * @param source where the value comes from
 * @param field  the key of the template field for {@link ValueSource#FIELD}, otherwise {@code null}
 * @param empty  the text written for no value; empty for none
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ValueMapping(@NotNull String label,
                           @NotNull ValueSource source,
                           @Nullable String field,
                           @NotNull String empty) {

    /**
     * Checks the values; a missing empty text becomes the empty string.
     *
     * @param label  the label
     * @param source where the value comes from
     * @param field  the field key, or {@code null}
     * @param empty  the text for no value, or {@code null} for none
     * @throws NullPointerException if {@code label} or {@code source} is {@code null}
     */
    public ValueMapping(@NotNull final String label,
                        @NotNull final ValueSource source,
                        @Nullable final String field,
                        @Nullable final String empty) {
        this.label = Objects.requireNonNull(label, "label");
        this.source = Objects.requireNonNull(source, "source");
        this.field = field;
        this.empty = empty == null ? "" : empty;
    }

    /**
     * Returns a mapping without a field and without an empty text.
     *
     * @param label  the label
     * @param source where the value comes from
     * @return the mapping
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ValueMapping of(@NotNull final String label, @NotNull final ValueSource source) {
        return new ValueMapping(label, source, null, null);
    }

    /**
     * Returns a mapping of a template field.
     *
     * @param label the label
     * @param field the field key
     * @param empty the text for no value, or {@code null} for none
     * @return the mapping
     * @throws NullPointerException if {@code label} or {@code field} is {@code null}
     */
    @NotNull
    public static ValueMapping field(@NotNull final String label,
                                     @NotNull final String field,
                                     @Nullable final String empty) {
        return new ValueMapping(label, ValueSource.FIELD, Objects.requireNonNull(field, "field"), empty);
    }
}
