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


package de.splatgames.aether.proposals.server.search.index;

import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Turns the stored text of a proposal into the plain text the search index holds and shows in snippets.
 *
 * <p>Markdown marks that carry no words ({@code **}, backticks, heading and quote marks, link targets) go, runs of
 * white space become one space, and the result is capped, so a very long proposal can never make a write fail: the
 * database refuses a text vector above one megabyte, and a section may hold far more text than that.
 *
 * <p>Thread safety: stateless; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IndexText {

    /**
     * The most characters of section text the index holds per proposal; words beyond it are not found.
     */
    public static final int BODY_LENGTH = 150_000;

    /**
     * The most characters of the leading section shown in a preview.
     */
    public static final int LEAD_LENGTH = 600;

    /**
     * Link and image targets: {@code ](https://…)}.
     */
    @NotNull
    private static final Pattern LINK_TARGET = Pattern.compile("\\]\\([^)\\s]*\\)");

    /**
     * Marks at the start of a line: headings, quotes, list bullets.
     */
    @NotNull
    private static final Pattern LINE_MARKS = Pattern.compile("(?m)^[ \\t]*(?:#{1,6}|>+|[-*+]|[0-9]{1,9}[.)])[ \\t]+");

    /**
     * Emphasis, code and fence marks.
     */
    @NotNull
    private static final Pattern INLINE_MARKS = Pattern.compile("\\*{1,3}|`{1,3}|~~|!?\\[|\\]");

    /**
     * Runs of white space.
     */
    @NotNull
    private static final Pattern SPACE = Pattern.compile("\\s+");

    /**
     * Prevents instances.
     */
    private IndexText() {
        throw new AssertionError("No instances");
    }

    /**
     * Turns Markdown into plain text.
     *
     * @param markdown the stored text
     * @return the plain text, white space collapsed and trimmed
     * @throws NullPointerException if {@code markdown} is {@code null}
     */
    @NotNull
    public static String plain(@NotNull final String markdown) {
        Objects.requireNonNull(markdown, "markdown");
        String text = LINK_TARGET.matcher(markdown).replaceAll("]");
        text = LINE_MARKS.matcher(text).replaceAll("");
        text = INLINE_MARKS.matcher(text).replaceAll("");
        return SPACE.matcher(text).replaceAll(" ").strip();
    }

    /**
     * Cuts a text to at most a number of characters without splitting a surrogate pair.
     *
     * @param text  the text
     * @param limit the most characters, at least 1
     * @return the text, or its start if it is longer
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String cap(@NotNull final String text, final int limit) {
        if (text.length() <= limit) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
        return text.substring(0, end);
    }
}
