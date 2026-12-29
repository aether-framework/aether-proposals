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

import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Colors, and optionally checks, the fenced code blocks of one or more languages in the Markdown people write.
 *
 * <p>This is the extension point for code in proposals, discussions and every other text the server renders. A
 * highlighter is a Spring bean: any bean of this type in the application context is found at start and used for the
 * fence names it lists in {@link #languages()}. Blocks of other languages are shown as plain code.
 *
 * <h2>Usage</h2>
 * A highlighter maps its language's tokens onto the fixed {@link TokenRole roles}; the server turns them into
 * escaped HTML and into spans in the API, so a highlighter never writes markup and cannot break a page.
 *
 * {@snippet lang=java :
 * @Component
 * public final class CsvHighlighter implements CodeHighlighter {
 *
 *     @Override
 *     public Set<String> languages() {
 *         return Set.of("csv");
 *     }
 *
 *     @Override
 *     public Highlighting highlight(final String code, final HighlightDeadline deadline) {
 *         final List<TokenSpan> spans = new ArrayList<>();
 *         for (int at = code.indexOf(','); at >= 0 && !deadline.expired(); at = code.indexOf(',', at + 1)) {
 *             spans.add(new TokenSpan(at, at + 1, TokenRole.PUNCTUATION));
 *         }
 *         return Highlighting.of(spans);
 *     }
 * }
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #languages()} names the fence names the highlighter takes, lower case, letters, digits and
 *       {@code + # . _ -}, starting with a letter or digit, never empty. Two highlighters naming the same language stop
 *       the application at start with an {@link IllegalStateException}.</li>
 *   <li>{@link #highlight(String, HighlightDeadline)} receives the code of one block, never more than
 *       {@link CodeHighlighting#MAX_CODE_LENGTH} characters; longer blocks are shown plain without asking. The code
 *       is the block's content as written, with line ends normalized to {@code \n} and a final {@code \n}.</li>
 *   <li>The spans are in order, do not overlap, lie within the code and never split a surrogate pair; gaps are
 *       plain. A result that breaks this is discarded as a whole.</li>
 *   <li>A highlighter that checks its language says so with {@link #checks()} and reports diagnostics for a block
 *       whose code the language does not accept. The first one becomes the quiet "does not parse" marker on the
 *       block and is given to the editor through the API; a block marked {@code invalid}, {@code no-check},
 *       {@code ignore} or {@code fails=...} (see {@link FenceInfo}) is shown without it. Diagnostics of a
 *       highlighter that does not check are ignored.</li>
 *   <li>Failures are contained: an exception, an error such as {@link StackOverflowError}, or a result after the
 *       deadline (the budgets of {@link HighlightSettings}, per block and per text) shows the block plain and without
 *       a marker. The first failure of each highlighter is logged as a warning, later ones only at debug level, so a
 *       broken highlighter cannot flood the log.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * A highlighter is called from many threads at once, each call on its own virtual thread; implementations are
 * stateless or thread-safe. A call that passes its deadline is interrupted and abandoned, so a highlighter looks at
 * {@link HighlightDeadline#expired()} in long loops to stop working once nobody waits for it.
 *
 * <h2>Performance</h2>
 * Rendering waits for the highlighter, so it is linear in the code and does no input or output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeHighlighting
 * @see TokenRole
 */
@ApiStatus.OverrideOnly
public interface CodeHighlighter {

    /**
     * Returns the fence names this highlighter takes, for example {@code xini}.
     *
     * @return the names in lower case, at least one; asked once, at start
     */
    @NotNull
    @Unmodifiable
    Set<String> languages();

    /**
     * Colors one code block and, if the highlighter checks its language, reports what is wrong with it.
     *
     * @param code     the code of the block, at most {@link CodeHighlighting#MAX_CODE_LENGTH} characters
     * @param deadline when the result is no longer wanted
     * @return the colored pieces and the problems found
     */
    @NotNull
    Highlighting highlight(@NotNull final String code, @NotNull final HighlightDeadline deadline);

    /**
     * Tells whether the highlighter checks its language, so that a block without diagnostics is known to be valid.
     *
     * @return {@code true} if {@link #highlight} reports the problems of invalid code; {@code false} by default
     */
    default boolean checks() {
        return false;
    }
}
