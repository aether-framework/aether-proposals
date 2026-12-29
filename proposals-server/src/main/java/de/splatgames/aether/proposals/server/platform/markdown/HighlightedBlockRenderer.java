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

import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeDiagnostic;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightedCode;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenSpan;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.commonmark.node.Node;
import org.commonmark.renderer.NodeRenderer;
import org.commonmark.renderer.html.HtmlNodeRendererContext;
import org.commonmark.renderer.html.HtmlWriter;
import org.jetbrains.annotations.NotNull;

/**
 * Writes a {@link HighlightedBlock} as CommonMark writes a fenced code block, with its code cut into role spans.
 *
 * <p>The {@code <pre>} and {@code <code>} tags and the {@code language-} class are the ones CommonMark writes, so a
 * colored block differs from a plain one only by the spans and, for a block whose check failed, by the marker
 * attributes on {@code <pre>}. The class names come from the fixed {@code TokenRole} values; every piece of code and
 * every attribute value is escaped by the writer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HighlightedBlockRenderer implements NodeRenderer {

    /**
     * Where the HTML goes and how attributes are extended.
     */
    @NotNull
    private final HtmlNodeRendererContext context;

    /**
     * The writer of the context.
     */
    @NotNull
    private final HtmlWriter html;

    /**
     * Creates the renderer for one rendering.
     *
     * @param context the context of the rendering
     * @throws NullPointerException if {@code context} is {@code null}
     */
    HighlightedBlockRenderer(@NotNull final HtmlNodeRendererContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.html = context.getWriter();
    }

    /**
     * {@inheritDoc}
     *
     * @return the highlighted block
     */
    @NotNull
    @Override
    public Set<Class<? extends Node>> getNodeTypes() {
        return Set.of(HighlightedBlock.class);
    }

    /**
     * {@inheritDoc}
     *
     * @param node a {@link HighlightedBlock}
     */
    @Override
    public void render(@NotNull final Node node) {
        final HighlightedBlock block = (HighlightedBlock) node;
        final HighlightedCode code = block.code();
        final Map<String, String> preAttributes = new LinkedHashMap<>();
        final CodeDiagnostic problem = code.problem();
        if (problem != null) {
            preAttributes.put("class", "code-invalid");
            preAttributes.put("data-check-line", Integer.toString(problem.line()));
            preAttributes.put("data-check-message", problem.message());
        }
        final Map<String, String> codeAttributes = new LinkedHashMap<>();
        final String info = block.info();
        if (info != null && !info.isEmpty()) {
            final int space = info.indexOf(' ');
            codeAttributes.put("class", "language-" + (space == -1 ? info : info.substring(0, space)));
        }
        this.html.line();
        this.html.tag("pre", this.context.extendAttributes(node, "pre", preAttributes));
        this.html.tag("code", this.context.extendAttributes(node, "code", codeAttributes));
        final String text = code.code();
        for (final TokenSpan segment : code.segments()) {
            final String cssClass = segment.role().cssClass();
            if (cssClass == null) {
                this.html.text(text.substring(segment.start(), segment.end()));
            } else {
                this.html.raw("<span class=\"" + cssClass + "\">");
                this.html.text(text.substring(segment.start(), segment.end()));
                this.html.raw("</span>");
            }
        }
        if (block.lineBreak()) {
            this.html.text("\n");
        }
        this.html.tag("/code");
        this.html.tag("/pre");
        this.html.line();
    }
}
