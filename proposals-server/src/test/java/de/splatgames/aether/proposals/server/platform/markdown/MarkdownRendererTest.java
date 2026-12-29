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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that Markdown renders to safe HTML.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MarkdownRendererTest {

    /**
     * The renderer under test.
     */
    private final MarkdownRenderer renderer = new MarkdownRenderer();

    @Test
    @DisplayName("a script block is escaped, not passed through")
    void scriptBlock() {
        final String html = this.renderer.render("<script>alert(1)</script>");

        assertThat(html).doesNotContain("<script").contains("&lt;script&gt;alert(1)&lt;/script&gt;");
    }

    @Test
    @DisplayName("inline HTML and event attributes are escaped")
    void inlineHtml() {
        final String html = this.renderer.render("Hello <img src=x onerror=alert(1)> world");

        assertThat(html).doesNotContain("<img").contains("&lt;img src=x onerror=alert(1)&gt;");
    }

    @Test
    @DisplayName("javascript and data links lose their target; http, https and mailto keep it")
    void links() {
        assertThat(this.renderer.render("[x](javascript:alert(1))")).doesNotContain("javascript:");
        assertThat(this.renderer.render("[x](data:text/html,hi)")).doesNotContain("data:");
        assertThat(this.renderer.render("[x](https://example.org/a)")).contains("href=\"https://example.org/a\"");
        assertThat(this.renderer.render("[x](mailto:a@example.org)")).contains("href=\"mailto:a@example.org\"");
    }

    @Test
    @DisplayName("an image with a javascript source loses it")
    void imageSource() {
        assertThat(this.renderer.render("![x](javascript:alert(1))")).doesNotContain("javascript:");
    }

    @Test
    @DisplayName("tables, strikethrough, code and headings render")
    void features() {
        final String html = this.renderer.render("""
                # Title

                | a | b |
                |---|---|
                | 1 | 2 |

                ~~gone~~ and `code`

                ```xini
                key = <value>
                ```
                """);

        assertThat(html).contains("<h1>Title</h1>").contains("<table>").contains("<del>gone</del>")
                .contains("<code>code</code>").contains("key = &lt;value&gt;");
    }

    @Test
    @DisplayName("control characters are dropped, line breaks and tabs kept")
    void controlCharacters() {
        assertThat(this.renderer.render("a\u0007b\tc")).contains("ab\tc");
    }

    @Test
    @DisplayName("an empty text renders to nothing")
    void empty() {
        assertThat(this.renderer.render("")).isEmpty();
    }

    @Test
    @DisplayName("deeply nested block quotes render without failing")
    void deepNesting() {
        assertThat(this.renderer.render(">".repeat(10_000) + " deep")).contains("deep");
    }

    @Test
    @DisplayName("null is rejected")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> this.renderer.render(null));
    }
}
