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


package de.splatgames.aether.proposals.server.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the marks and snippets of search results: they stand on word starts, never overlap, stay inside their text,
 * and the HTML form escapes everything but its own marks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SnippetsTest {

    @Test
    @DisplayName("a word marks whole words it starts, ignoring case; a phrase marks where it stands")
    void marks() {
        final String text = "Pattern matching: patterns, a spattered PATTERN.";
        final List<Mark> marks = Snippets.marks(text, List.of("patt"), List.of());
        assertThat(marks.stream().map(mark -> text.substring(mark.start(), mark.end())))
                .containsExactly("Pattern", "patterns", "PATTERN");
        final List<Mark> phrase = Snippets.marks(text, List.of(), List.of("pattern   matching"));
        assertThat(phrase).containsExactly(new Mark(0, 16));
    }

    @Test
    @DisplayName("the HTML escapes the text and marks only what was found")
    void html() {
        final String text = "<b>tags</b> & \"quotes\" 'too'";
        final String html = Snippets.html(text, Snippets.marks(text, List.of("tags"), List.of()));
        assertThat(html).isEqualTo("&lt;b&gt;<mark>tags</mark>&lt;/b&gt; &amp; &quot;quotes&quot; &#39;too&#39;");
    }

    @Test
    @DisplayName("a snippet starts at a word near the first match and says where it was cut")
    void snippet() {
        final String text = "word ".repeat(100) + "needle " + "tail ".repeat(100);
        final Snippet snippet = Snippets.snippet(text.strip(), List.of("needle"), List.of());
        assertThat(snippet).isNotNull();
        assertThat(snippet.text()).startsWith("\u2026 word").endsWith(" \u2026").contains("needle");
        final Mark mark = snippet.marks().getFirst();
        assertThat(snippet.text().substring(mark.start(), mark.end())).isEqualTo("needle");
        assertThat(Snippets.snippet("nothing here", List.of("needle"), List.of())).isNull();
    }

    @Test
    @DisplayName("on random texts marks are in range, on word starts, ordered, and the HTML reads back as the text")
    void randomTexts() {
        final Random random = new Random(7);
        final String alphabet = "abcAB <>&\"' \u00e9\ud83d\ude00.";
        for (int round = 0; round < 500; round++) {
            final String text = randomText(random, alphabet, random.nextInt(400));
            final String word = randomText(random, "abcAB", 1 + random.nextInt(3));
            final List<Mark> marks = Snippets.marks(text, List.of(word), List.of(word + " a"));
            int previous = -1;
            for (final Mark mark : marks) {
                assertThat(mark.start()).isGreaterThan(previous).isLessThan(mark.end());
                assertThat(mark.end()).isLessThanOrEqualTo(text.length());
                assertThat(text.substring(mark.start()).toLowerCase(Locale.ROOT))
                        .startsWith(word.toLowerCase(Locale.ROOT));
                previous = mark.end() - 1;
            }
            assertThat(unescape(Snippets.html(text, marks))).isEqualTo(text);
            final Snippet snippet = Snippets.snippet(text, List.of(word), List.of());
            if (snippet != null) {
                assertThat(unescape(snippet.html())).isEqualTo(snippet.text());
                snippet.marks().forEach(mark -> assertThat(mark.end()).isLessThanOrEqualTo(snippet.text().length()));
                assertThat(snippet.text().codePoints().noneMatch(point -> point >= Character.MIN_SURROGATE
                        && point <= Character.MAX_SURROGATE)).as("no half emoji").isTrue();
            }
        }
    }

    /**
     * Makes a random text.
     *
     * @param random   the randomness
     * @param alphabet the characters, a surrogate pair counted as two
     * @param length   about how many characters
     * @return the text
     */
    @NotNull
    private static String randomText(@NotNull final Random random, @NotNull final String alphabet,
                                     final int length) {
        final StringBuilder text = new StringBuilder();
        while (text.length() < length) {
            final int at = random.nextInt(alphabet.length());
            if (Character.isHighSurrogate(alphabet.charAt(at))) {
                text.append(alphabet, at, at + 2);
            } else if (!Character.isLowSurrogate(alphabet.charAt(at))) {
                text.append(alphabet.charAt(at));
            }
        }
        return text.toString();
    }

    /**
     * Reads HTML back as text, dropping the marks.
     *
     * @param html the HTML
     * @return the text
     */
    @NotNull
    private static String unescape(@NotNull final String html) {
        return html.replace("<mark>", "").replace("</mark>", "").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
    }
}
