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

package de.splatgames.aether.proposals.server.platform.markdown;

import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightedCode;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Markdown turned into HTML, with the fenced code blocks a highlighter took.
 *
 * @param html   the HTML, safe to show
 * @param blocks every fenced code block a highlighter took, in the order of the text; empty if there is none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MarkdownRenderer#renderDocument(String)
 */
public record RenderedMarkdown(@NotNull String html, @NotNull @Unmodifiable List<HighlightedCode> blocks) {

    /**
     * Checks the values.
     *
     * @param html   the HTML, safe to show
     * @param blocks every fenced code block a highlighter took, in the order of the text
     * @throws NullPointerException if an argument or a block is {@code null}
     */
    public RenderedMarkdown {
        Objects.requireNonNull(html, "html");
        blocks = List.copyOf(Objects.requireNonNull(blocks, "blocks"));
    }
}
