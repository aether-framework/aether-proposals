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

package de.splatgames.aether.proposals.server.platform.markdown.highlight.xini;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeDiagnostic;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightDeadline;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.Highlighting;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenRole;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenSpan;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks how XINI code is colored and how its parse errors are reported.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniHighlighterTest {

    /**
     * The highlighter under test.
     */
    private final XiniHighlighter highlighter = new XiniHighlighter();

    /**
     * A valid file with each kind of piece once.
     */
    private static final String VALID = """
            #xini 1
            ; tuning for the edge
            [server.http]
            port = 8080
            host = "localhost"
            enabled = true
            timeout = 30s
            """;

    /**
     * Finds the role of the piece where a text first occurs.
     *
     * @param result what the highlighter returned
     * @param code   the code
     * @param text   the text to look for
     * @return the role of the piece at its first character
     */
    @NotNull
    private static TokenRole roleOf(@NotNull final Highlighting result, @NotNull final String code,
                                    @NotNull final String text) {
        final int at = code.indexOf(text);
        assertThat(at).as(text).isNotNegative();
        return result.spans().stream().filter(span -> span.start() <= at && at < span.end()).findFirst()
                .map(TokenSpan::role).orElse(TokenRole.PLAIN);
    }

    /**
     * Asserts that spans cover a code exactly, in order.
     *
     * @param result the highlighter's result
     * @param code   the code
     */
    private static void assertCovers(@NotNull final Highlighting result, @NotNull final String code) {
        int at = 0;
        for (final TokenSpan span : result.spans()) {
            assertThat(span.start()).isEqualTo(at);
            at = span.end();
        }
        assertThat(at).isEqualTo(code.length());
    }

    @Test
    @DisplayName("a valid file is covered exactly, has no problem and colors each kind of piece")
    void valid() {
        final Highlighting result = this.highlighter.highlight(VALID, HighlightDeadline.never());

        assertCovers(result, VALID);
        assertThat(result.diagnostics()).isEmpty();
        assertThat(roleOf(result, VALID, "xini 1")).isEqualTo(TokenRole.KEYWORD);
        assertThat(roleOf(result, VALID, "; tuning")).isEqualTo(TokenRole.COMMENT);
        assertThat(roleOf(result, VALID, "[server")).isEqualTo(TokenRole.PUNCTUATION);
        assertThat(roleOf(result, VALID, "server.http")).isEqualTo(TokenRole.TYPE);
        assertThat(roleOf(result, VALID, "port")).isEqualTo(TokenRole.NAME);
        assertThat(roleOf(result, VALID, "= 8080")).isEqualTo(TokenRole.OPERATOR);
        assertThat(roleOf(result, VALID, "8080")).isEqualTo(TokenRole.NUMBER);
        assertThat(roleOf(result, VALID, "\"localhost\"")).isEqualTo(TokenRole.STRING);
        assertThat(roleOf(result, VALID, "true")).isEqualTo(TokenRole.KEYWORD);
        assertThat(roleOf(result, VALID, "30s")).isEqualTo(TokenRole.NUMBER);
    }

    @Test
    @DisplayName("a construct of a later XINI version is reported with its code, line and column, also after CRLF")
    void laterVersion() {
        final String code = "#xini 1.1\r\n#feature preview syntax.relative_sections for 0.4\r\n[a]\r\nb = 1\r\n";
        final Highlighting result = this.highlighter.highlight(code, HighlightDeadline.never());

        assertCovers(result, code);
        assertThat(result.diagnostics()).isNotEmpty();
        final CodeDiagnostic first = result.diagnostics().getFirst();
        assertThat(first.code()).isEqualTo("XINI0221");
        assertThat(first.line()).isEqualTo(2);
        assertThat(first.column()).isEqualTo(1);
        assertThat(first.message()).isNotBlank();
    }

    @Test
    @DisplayName("broken code is still covered exactly, and a stray character is an error piece")
    void broken() {
        final String code = "[a\nkey = \"open\nother ` = §\n\uD83D\uDE00 = 1";
        final Highlighting result = this.highlighter.highlight(code, HighlightDeadline.never());

        assertCovers(result, code);
        assertThat(result.diagnostics()).isNotEmpty();
        assertThat(result.diagnostics()).allSatisfy(problem -> assertThat(problem.line()).isBetween(1, 4));
    }

    @Test
    @DisplayName("empty code has no pieces and no problem, and the language is xini, checked")
    void emptyAndName() {
        assertThat(this.highlighter.highlight("", HighlightDeadline.never()).spans()).isEmpty();
        assertThat(this.highlighter.languages()).isEqualTo(Set.of("xini"));
        assertThat(this.highlighter.checks()).isTrue();
    }
}
