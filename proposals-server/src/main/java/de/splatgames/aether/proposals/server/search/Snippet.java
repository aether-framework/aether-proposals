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


package de.splatgames.aether.proposals.server.search;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The short stretch of a proposal's text around the first match of a search.
 *
 * @param text      the stretch as plain text; an ellipsis marks where it was cut
 * @param marks     where the searched words occur in {@code text}, in order and never overlapping
 * @param html      {@code text} with every character that HTML gives meaning escaped and each match wrapped in
 *                  {@code <mark>}
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "SearchSnippet", description = "The short stretch of a proposal's text around the first match.")
public record Snippet(
        @Schema(description = "The stretch as plain text; an ellipsis marks where it was cut.")
        @NotNull String text,
        @Schema(description = "Where the searched words occur in the text, in order and never overlapping.")
        @NotNull @Unmodifiable List<Mark> marks,
        @Schema(description = "The text with HTML escaped and every match wrapped in a mark element.",
                example = "&hellip; an <mark>exhaustive</mark> match &hellip;")
        @NotNull String html) {

    /**
     * Copies the marks.
     *
     * @param text  the stretch
     * @param marks where the searched words occur
     * @param html  the escaped text with marks
     * @throws NullPointerException if an argument or a mark is {@code null}
     */
    public Snippet {
        Objects.requireNonNull(text, "text");
        marks = List.copyOf(Objects.requireNonNull(marks, "marks"));
        Objects.requireNonNull(html, "html");
    }
}
