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

package de.splatgames.aether.proposals.server.discussion.event;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Code;
import org.commonmark.node.Node;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Finds the {@code @username} mentions in a post's Markdown.
 *
 * <p>Only plain text counts: names in code spans, code blocks and link targets are not mentions, and neither is a name
 * glued to a word before it, so {@code mail@example.org} names nobody. A name is 2 to 32 letters, digits, {@code _}
 * and {@code -}, starting with a letter or digit, and is compared in lower case.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Mentions {

    /**
     * A mention in plain text.
     */
    private static final Pattern MENTION = Pattern.compile(
            "(?<![\\p{L}\\p{N}_@.-])@([\\p{Alnum}][\\p{Alnum}_-]{1,31})(?![\\p{Alnum}_-])",
            Pattern.UNICODE_CHARACTER_CLASS);

    /**
     * The Markdown parser.
     */
    private static final Parser PARSER = Parser.builder().build();

    /**
     * Not to be created: the class has only static methods.
     */
    private Mentions() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the names a text mentions.
     *
     * @param markdown the post's words
     * @return the names in lower case, in the order they first appear
     * @throws NullPointerException if {@code markdown} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static Set<String> in(@NotNull final String markdown) {
        final Node document = PARSER.parse(Objects.requireNonNull(markdown, "markdown"));
        final Collector collector = new Collector();
        document.accept(collector);
        return Collections.unmodifiableSet(collector.names);
    }

    /**
     * Walks a Markdown tree and collects the names in its plain text.
     *
     * <p>Not thread-safe; one instance serves one call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Collector extends AbstractVisitor {

        /**
         * The names found, in the order they first appear.
         */
        @NotNull
        private final Set<String> names = new LinkedHashSet<>();

        /**
         * Creates an empty collector.
         */
        Collector() {
            super();
        }

        /**
         * Collects the names in a piece of plain text.
         *
         * @param text the text
         */
        @Override
        public void visit(@NotNull final Text text) {
            final Matcher matcher = MENTION.matcher(text.getLiteral());
            while (matcher.find()) {
                this.names.add(matcher.group(1).toLowerCase(Locale.ROOT));
            }
        }

        /**
         * Skips a code span: code is quoted, not addressed to anyone.
         *
         * @param code the code span
         */
        @Override
        public void visit(@NotNull final Code code) {
            // Nothing to collect.
        }
    }
}
