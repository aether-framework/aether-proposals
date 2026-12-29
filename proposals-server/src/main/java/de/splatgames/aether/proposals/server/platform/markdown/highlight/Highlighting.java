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

package de.splatgames.aether.proposals.server.platform.markdown.highlight;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a {@link CodeHighlighter} says about one code block: the roles of its pieces and, if it checks the language,
 * the problems it found.
 *
 * <p>The spans are in order and do not overlap; together with the gaps between them they cover the code. A gap is
 * {@link TokenRole#PLAIN}, so a highlighter may leave out what it does not color, or name it {@code PLAIN}
 * explicitly. {@link CodeHighlighting} checks this and shows the block plain if the spans break it.
 *
 * @param spans       the colored pieces, in order, without overlaps; copied
 * @param diagnostics the problems the check found, in the order of the text; empty if the code is valid or the
 *                    highlighter does not check; copied
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeHighlighter
 */
public record Highlighting(@NotNull @Unmodifiable List<TokenSpan> spans,
                           @NotNull @Unmodifiable List<CodeDiagnostic> diagnostics) {

    /**
     * Copies the lists.
     *
     * @param spans       the colored pieces, in order, without overlaps; copied
     * @param diagnostics the problems the check found, in the order of the text; empty if the code is valid or the
     *                    highlighter does not check; copied
     * @throws NullPointerException if a list or an element is {@code null}
     */
    public Highlighting {
        spans = List.copyOf(Objects.requireNonNull(spans, "spans"));
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
    }

    /**
     * Creates a highlighting without a language check.
     *
     * @param spans the colored pieces, in order, without overlaps
     * @return the highlighting, without diagnostics
     * @throws NullPointerException if {@code spans} or an element is {@code null}
     */
    @NotNull
    public static Highlighting of(@NotNull final List<TokenSpan> spans) {
        return new Highlighting(spans, List.of());
    }
}
