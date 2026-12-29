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
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightDeadline;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.Highlighting;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenRole;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenSpan;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.xini.XiniHighlighter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Renderers for the highlighting tests: one with the XINI highlighter and a hostile one that marks every character
 * as a piece of its own, and the way back from colored HTML to plain HTML.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HighlightRig {

    /**
     * The colored pieces and the check marker, which are all that highlighting adds to plain HTML.
     */
    private static final Pattern ADDED = Pattern.compile("<span class=\"tok-[a-z]+\">|</span>"
            + "| class=\"code-invalid\" data-check-line=\"[0-9]+\" data-check-message=\"[^\"]*\"");

    /**
     * Renders without highlighters.
     */
    static final MarkdownRenderer PLAIN = new MarkdownRenderer();

    /**
     * Renders with the XINI highlighter and the hostile one, with time limits generous enough for a slow machine.
     */
    static final MarkdownRenderer COLORED = new MarkdownRenderer(new CodeHighlighting(List.of(new XiniHighlighter(),
            new EveryCharacter()), Duration.ofSeconds(10), Duration.ofSeconds(30)));

    /**
     * Not instantiable.
     */
    private HighlightRig() {
    }

    /**
     * Removes what highlighting adds, so colored HTML can be compared with plain HTML.
     *
     * @param html colored HTML
     * @return the HTML without spans and markers
     */
    @NotNull
    static String uncolored(@NotNull final String html) {
        return ADDED.matcher(html).replaceAll("");
    }

    /**
     * A highlighter for {@code hostile} that makes every character a piece of its own, alternating two roles.
     */
    static final class EveryCharacter implements CodeHighlighter {

        /**
         * Creates it.
         */
        EveryCharacter() {
            // Nothing to set up.
        }

        /**
         * {@inheritDoc}
         *
         * @return {@code hostile}
         */
        @NotNull
        @Override
        public Set<String> languages() {
            return Set.of("hostile");
        }

        /**
         * {@inheritDoc}
         *
         * @param code     the code
         * @param deadline unused
         * @return a piece per character
         */
        @NotNull
        @Override
        public Highlighting highlight(@NotNull final String code, @NotNull final HighlightDeadline deadline) {
            final List<TokenSpan> spans = new ArrayList<>();
            int at = 0;
            while (at < code.length()) {
                final int next = at + Character.charCount(code.codePointAt(at));
                spans.add(new TokenSpan(at, next, spans.size() % 2 == 0 ? TokenRole.STRING : TokenRole.NAME));
                at = next;
            }
            return Highlighting.of(spans);
        }
    }
}
