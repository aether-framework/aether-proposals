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

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Writes a public page into the browser application's own page, so both are one document on one address.
 *
 * <p>The application's page keeps everything it has: its scripts, its style sheet and its empty root element. Three
 * things change: the document's language, the head's title, which becomes the page's title and its link preview, and
 * the page's content, written right after the root element inside {@code <noscript>}. A browser that runs scripts
 * never shows that content and starts the application exactly as on any other address, so nothing flashes and nothing
 * is hydrated; a browser, a reader or a link preview without scripts gets the content as the page.
 *
 * <p>Inside {@code <noscript>} a browser that runs scripts reads the content as raw text up to the first
 * {@code </noscript>}. All text in the content is escaped, so it cannot hold that tag; the class removes the tag from
 * the content all the same before it writes it, so the content can never end the element early.
 *
 * <p>The class is thread-safe; it holds an immutable page.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PageShell {

    /**
     * The document's language attribute.
     */
    @NotNull
    private static final Pattern LANGUAGE = Pattern.compile("<html lang=\"[^\"]*\">");

    /**
     * The head's title.
     */
    @NotNull
    private static final Pattern TITLE = Pattern.compile("<title>[^<]*</title>");

    /**
     * The application's root element.
     */
    @NotNull
    private static final String ROOT = "<div id=\"root\"></div>";

    /**
     * The end of the element that holds the content, in any case.
     */
    @NotNull
    private static final Pattern NOSCRIPT_END = Pattern.compile("</noscript", Pattern.CASE_INSENSITIVE);

    /**
     * The application's page.
     */
    @NotNull
    private final String document;

    /**
     * Takes the application's page.
     *
     * @param document the page, with a language, a title and the root element
     * @throws NullPointerException     if {@code document} is {@code null}
     * @throws IllegalArgumentException if the page lacks one of them
     */
    PageShell(@NotNull final String document) {
        Objects.requireNonNull(document, "document");
        if (!LANGUAGE.matcher(document).find() || !TITLE.matcher(document).find() || !document.contains(ROOT)) {
            throw new IllegalArgumentException("The page lacks its language, title or root element");
        }
        this.document = document;
    }

    /**
     * Returns the application's page in a language, for an address the application draws alone.
     *
     * @param language the language code, such as {@code en}
     * @return the page with only the language changed
     * @throws NullPointerException if {@code language} is {@code null}
     */
    @NotNull
    String plain(@NotNull final String language) {
        return this.language(this.document, language);
    }

    /**
     * Returns a public page.
     *
     * @param language the language code, such as {@code en}
     * @param head     the title and the meta elements, replacing the application's title
     * @param content  the page's content, shown without scripts
     * @return the document
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    String page(@NotNull final String language, @NotNull final Html head, @NotNull final Html content) {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(content, "content");
        final String withHead = TITLE.matcher(this.language(this.document, language))
                .replaceFirst(Matcher.quoteReplacement(head.html()));
        final String safe = NOSCRIPT_END.matcher(content.html()).replaceAll("&lt;/noscript");
        final int root = withHead.indexOf(ROOT) + ROOT.length();
        return withHead.substring(0, root) + "<noscript>" + safe + "</noscript>" + withHead.substring(root);
    }

    /**
     * Sets a document's language.
     *
     * @param document the document
     * @param language the language code
     * @return the document with the language set
     */
    @NotNull
    private String language(@NotNull final String document, @NotNull final String language) {
        final String code = Objects.requireNonNull(language, "language").toLowerCase(Locale.ROOT);
        return LANGUAGE.matcher(document).replaceFirst(Matcher.quoteReplacement("<html lang=\""
                + Html.escape(code) + "\">"));
    }
}
