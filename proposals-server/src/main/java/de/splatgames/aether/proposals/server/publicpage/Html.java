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

package de.splatgames.aether.proposals.server.publicpage;

import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.util.HtmlUtils;

/**
 * Writes the markup of a public page, escaping every text by construction.
 *
 * <p>Three ways put characters into the page, and only one of them takes words from people:
 * <ul>
 *   <li>{@link #text(String)} and {@link #attribute(String, String)} escape {@code & < > " '} and drop the control
 *       characters no page contains, so a title, a name or a reason can never become markup, open an attribute or end
 *       one; an attribute value is always written in double quotes.</li>
 *   <li>{@link #markup(String)} writes markup the page's own code spells out as a constant. It never receives text
 *       from a request or the database.</li>
 *   <li>{@link #sanitized(String)} writes the HTML the Markdown renderer produced, which escapes the HTML written in
 *       Markdown and drops unsafe link schemes.</li>
 * </ul>
 *
 * <p>The class is not thread-safe; a page is written by one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Html {

    /**
     * The control characters no page contains; a browser replaces or drops them.
     */
    @NotNull
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F\\uFFFE\\uFFFF]");

    /**
     * An attribute name the page's own code may use: lower-case letters, digits and hyphens.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9:-]*");

    /**
     * The markup written so far.
     */
    @NotNull
    private final StringBuilder out = new StringBuilder(4096);

    /**
     * Creates an empty page part.
     */
    Html() {
        super();
    }

    /**
     * Escapes a text for the content of an element or a double-quoted attribute value.
     *
     * @param text the text, any characters
     * @return the text with {@code & < > " '} as character references and control characters removed
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String escape(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return HtmlUtils.htmlEscape(CONTROL.matcher(text).replaceAll(""), "UTF-8");
    }

    /**
     * Appends markup the page's own code spells out.
     *
     * @param constant the markup; never text from a request or the database
     * @return this
     * @throws NullPointerException if {@code constant} is {@code null}
     */
    @NotNull
    Html markup(@NotNull final String constant) {
        this.out.append(Objects.requireNonNull(constant, "constant"));
        return this;
    }

    /**
     * Appends a text, escaped.
     *
     * @param text the text
     * @return this
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    Html text(@NotNull final String text) {
        this.out.append(escape(text));
        return this;
    }

    /**
     * Appends an attribute with a leading space, its value escaped and double-quoted.
     *
     * @param name  the attribute name, lower-case letters, digits, colons and hyphens
     * @param value the value
     * @return this
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is no such name
     */
    @NotNull
    Html attribute(@NotNull final String name, @NotNull final String value) {
        if (!NAME.matcher(Objects.requireNonNull(name, "name")).matches()) {
            throw new IllegalArgumentException("Not an attribute name: " + name);
        }
        this.out.append(' ').append(name).append("=\"").append(escape(value)).append('"');
        return this;
    }

    /**
     * Appends HTML the Markdown renderer produced.
     *
     * @param html the renderer's output, safe to show whoever wrote the Markdown
     * @return this
     * @throws NullPointerException if {@code html} is {@code null}
     */
    @NotNull
    Html sanitized(@NotNull final String html) {
        this.out.append(Objects.requireNonNull(html, "html"));
        return this;
    }

    /**
     * Appends another part.
     *
     * @param part the part
     * @return this
     * @throws NullPointerException if {@code part} is {@code null}
     */
    @NotNull
    Html append(@NotNull final Html part) {
        this.out.append(Objects.requireNonNull(part, "part").out);
        return this;
    }

    /**
     * Returns the markup written so far.
     *
     * @return the markup
     */
    @NotNull
    String html() {
        return this.out.toString();
    }
}
