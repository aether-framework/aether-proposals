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

import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeHighlighter;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeHighlighting;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.FenceInfo;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightDeadline;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightedCode;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.alerts.AlertsExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.DefaultUrlSanitizer;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Turns Markdown into HTML that is safe to show, whoever wrote the Markdown.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>CommonMark with tables, strikethrough ({@code ~~text~~}) and notes ({@code > [!NOTE]}).</li>
 *   <li>HTML written in the Markdown, as a block or inline, is escaped and shows as text; it never becomes markup.</li>
 *   <li>Links and images keep only {@code http}, {@code https} and {@code mailto} addresses and addresses without a
 *       scheme; any other scheme ({@code javascript:}, {@code data:}, {@code vbscript:} ...) is dropped.</li>
 *   <li>Control characters that no page contains are removed before parsing.</li>
 *   <li>A fenced code block whose language a {@link CodeHighlighter} takes is colored: its code is cut into
 *       {@code <span class="tok-ROLE">} pieces with the fixed roles of {@link TokenRole}, every piece HTML-escaped,
 *       so a highlighter can never add markup. A block whose check failed carries {@code class="code-invalid"},
 *       {@code data-check-line} and {@code data-check-message} on its {@code <pre>}. Any other block renders as
 *       CommonMark renders it. See {@link CodeHighlighting} for the limits a highlighter runs within.</li>
 *   <li>The result is bounded: a text whose HTML would exceed {@value #HTML_LENGTH} characters, or that the parser
 *       cannot handle, is refused with {@link UnrenderableMarkdownException} instead of using up memory.</li>
 *   <li>The same Markdown always gives the same HTML.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * The renderer is stateless and thread-safe; the CommonMark parser and renderer it holds are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class MarkdownRenderer {

    /**
     * The most characters of HTML one text may become.
     */
    public static final int HTML_LENGTH = 4 << 20;

    /**
     * The characters no page contains; a browser replaces or drops them.
     */
    @NotNull
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F\\uFFFE\\uFFFF]");

    /**
     * The additions to CommonMark.
     */
    @NotNull
    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create(),
            StrikethroughExtension.builder().requireTwoTildes(true).build(), AlertsExtension.create());

    /**
     * Reads Markdown; the bound on open blocks keeps deeply nested input from exhausting the stack.
     */
    @NotNull
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).maxOpenBlockParsers(100).build();

    /**
     * Writes HTML with raw HTML escaped and unsafe addresses dropped.
     */
    @NotNull
    private static final HtmlRenderer RENDERER = HtmlRenderer.builder().extensions(EXTENSIONS).escapeHtml(true)
            .sanitizeUrls(true).urlSanitizer(new DefaultUrlSanitizer(List.of("http", "https", "mailto")))
            .nodeRendererFactory(HighlightedBlockRenderer::new).build();

    /**
     * The highlighters fenced code blocks are colored with.
     */
    @NotNull
    private final CodeHighlighting highlighting;

    /**
     * Creates a renderer without highlighters, under which every code block renders plain; for tests and tools.
     */
    public MarkdownRenderer() {
        this(CodeHighlighting.none());
    }

    /**
     * Creates the renderer; Spring calls it with the highlighting of every {@link CodeHighlighter} bean.
     *
     * @param highlighting the highlighters fenced code blocks are colored with
     * @throws NullPointerException if {@code highlighting} is {@code null}
     */
    @Autowired
    public MarkdownRenderer(@NotNull final CodeHighlighting highlighting) {
        this.highlighting = Objects.requireNonNull(highlighting, "highlighting");
    }

    /**
     * Turns Markdown into HTML.
     *
     * @param markdown the Markdown, any length the caller accepted
     * @return the HTML, empty for empty input
     * @throws NullPointerException          if {@code markdown} is {@code null}
     * @throws UnrenderableMarkdownException if the HTML would be too large or the parser fails on the text
     */
    @NotNull
    public String render(@NotNull final String markdown) {
        return this.convert(markdown, false).html();
    }

    /**
     * Turns Markdown into HTML and gives the colored code blocks with it, for callers that show the outcome of a
     * block's check, such as the editor of a draft.
     *
     * @param markdown the Markdown, any length the caller accepted
     * @return the HTML, and every fenced code block a highlighter took, in the order of the text
     * @throws NullPointerException          if {@code markdown} is {@code null}
     * @throws UnrenderableMarkdownException if the HTML would be too large or the parser fails on the text
     */
    @NotNull
    public RenderedMarkdown renderDocument(@NotNull final String markdown) {
        return this.convert(markdown, true);
    }

    /**
     * Turns Markdown into HTML and colors its code blocks.
     *
     * @param markdown the Markdown
     * @param checking whether the outcome of the blocks' checks is shown to the person waiting, so that checked blocks
     *                 get the budgets for checking
     * @return the HTML and the colored code blocks
     * @throws NullPointerException          if {@code markdown} is {@code null}
     * @throws UnrenderableMarkdownException if the HTML would be too large or the parser fails on the text
     */
    @NotNull
    private RenderedMarkdown convert(@NotNull final String markdown, final boolean checking) {
        Objects.requireNonNull(markdown, "markdown");
        final BoundedText html = new BoundedText();
        final List<HighlightedCode> blocks;
        try {
            final Node document = PARSER.parse(CONTROL.matcher(markdown).replaceAll(""));
            blocks = this.highlight(document, checking);
            RENDERER.render(document, html);
        } catch (final UnrenderableMarkdownException exception) {
            throw exception;
        } catch (final RuntimeException | StackOverflowError exception) {
            throw new UnrenderableMarkdownException("The Markdown cannot be rendered", exception);
        }
        return new RenderedMarkdown(html.text.toString(), blocks);
    }

    /**
     * Replaces every fenced code block a highlighter takes by its colored form.
     *
     * @param document the parsed text, changed in place
     * @param checking whether checked blocks get the budgets for checking
     * @return the colored blocks, in the order of the text
     */
    @NotNull
    @Unmodifiable
    private List<HighlightedCode> highlight(@NotNull final Node document, final boolean checking) {
        final FenceCollector collector = new FenceCollector();
        document.accept(collector);
        final List<FencedCodeBlock> fences = collector.fences;
        final List<HighlightedCode> blocks = new ArrayList<>();
        HighlightDeadline deadline = null;
        HighlightDeadline checkDeadline = null;
        for (final FencedCodeBlock fence : fences) {
            final FenceInfo info = FenceInfo.parse(fence.getInfo());
            if (!this.highlighting.handles(info.language())) {
                continue;
            }
            final String literal = fence.getLiteral() == null ? "" : fence.getLiteral();
            final boolean lineBreak = literal.endsWith("\n");
            final String code = lineBreak ? literal.substring(0, literal.length() - 1) : literal;
            final HighlightedCode block;
            if (checking && this.highlighting.checks(info)) {
                if (checkDeadline == null) {
                    checkDeadline = this.highlighting.startCheck();
                }
                block = this.highlighting.check(info, code, checkDeadline);
            } else {
                if (deadline == null) {
                    deadline = this.highlighting.startText();
                }
                block = this.highlighting.highlight(info, code, deadline);
            }
            blocks.add(block);
            final HighlightedBlock node = new HighlightedBlock(fence.getInfo(), block, lineBreak);
            fence.insertBefore(node);
            fence.unlink();
        }
        return List.copyOf(blocks);
    }

    /**
     * Collects the fenced code blocks of a text, also those inside quotes and lists.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FenceCollector extends AbstractVisitor {

        /**
         * The blocks found, in the order of the text.
         */
        @NotNull
        private final List<FencedCodeBlock> fences = new ArrayList<>();

        /**
         * Creates an empty collector.
         */
        FenceCollector() {
            // Nothing to set up.
        }

        /**
         * Notes a fenced code block.
         *
         * @param fence the block
         */
        @Override
        public void visit(@NotNull final FencedCodeBlock fence) {
            this.fences.add(fence);
        }
    }

    /**
     * A buffer that ends the rendering when it holds more than a text may become.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BoundedText implements Appendable {

        /**
         * What has been written.
         */
        @NotNull
        private final StringBuilder text = new StringBuilder();

        /**
         * Creates an empty buffer.
         */
        BoundedText() {
            // Nothing to set up.
        }

        /**
         * {@inheritDoc}
         *
         * @param part what to write
         * @return this buffer
         * @throws UnrenderableMarkdownException if the buffer holds too much
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence part) {
            this.text.append(part);
            return this.checked();
        }

        /**
         * {@inheritDoc}
         *
         * @param part  what holds the part to write
         * @param start where it begins
         * @param end   where it ends, exclusive
         * @return this buffer
         * @throws UnrenderableMarkdownException if the buffer holds too much
         */
        @NotNull
        @Override
        public Appendable append(@Nullable final CharSequence part, final int start, final int end) {
            this.text.append(part, start, end);
            return this.checked();
        }

        /**
         * {@inheritDoc}
         *
         * @param character what to write
         * @return this buffer
         * @throws UnrenderableMarkdownException if the buffer holds too much
         */
        @NotNull
        @Override
        public Appendable append(final char character) {
            this.text.append(character);
            return this.checked();
        }

        /**
         * Refuses to go on beyond the bound.
         *
         * @return this buffer
         * @throws UnrenderableMarkdownException if the buffer holds too much
         */
        @NotNull
        private Appendable checked() {
            if (this.text.length() > HTML_LENGTH) {
                throw new UnrenderableMarkdownException("The Markdown becomes more than " + HTML_LENGTH
                        + " characters of HTML", null);
            }
            return this;
        }
    }
}
