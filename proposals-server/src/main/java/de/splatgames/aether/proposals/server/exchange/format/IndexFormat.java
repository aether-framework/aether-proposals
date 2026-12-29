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

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The generated index: a Markdown table of every proposal inside a file that people otherwise write themselves.
 *
 * <p>The export keeps the file's text as it was last imported and replaces only the table: the line that equals the
 * table's header, the rule below it and the rows that follow (every line starting with {@code |}). A file without that
 * header gets an {@code ## Index} heading and the table at its end; a project that never imported the file gets a short
 * one with the project's name.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param file    the file name, such as {@code README.md}
 * @param columns the columns, left to right
 * @param order   the order of the rows
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record IndexFormat(@NotNull String file,
                          @NotNull @Unmodifiable List<ValueMapping> columns,
                          @NotNull IndexOrder order) {

    /**
     * Checks the values and copies the columns.
     *
     * @param file    the file name
     * @param columns the columns, or {@code null} for none
     * @param order   the order, or {@code null} for {@link IndexOrder#NUMBER}
     * @throws NullPointerException if {@code file} is {@code null} or a column is {@code null}
     */
    public IndexFormat(@NotNull final String file,
                       @Nullable final List<ValueMapping> columns,
                       @Nullable final IndexOrder order) {
        this.file = Objects.requireNonNull(file, "file");
        this.columns = columns == null ? List.of() : List.copyOf(columns);
        this.order = order == null ? IndexOrder.NUMBER : order;
    }
}
