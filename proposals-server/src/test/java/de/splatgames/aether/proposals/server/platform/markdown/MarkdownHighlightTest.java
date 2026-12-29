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

import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightedCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that colored code blocks stay safe, render exactly like plain ones apart from their spans, and carry the
 * check marker only when a check really failed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MarkdownHighlightTest {

    @Test
    @DisplayName("hostile code in a colored block is escaped inside every span")
    void hostileCode() {
        final String markdown = "```hostile\n<script>alert(\"x\")</script> & <img onerror=1>\n```\n";
        final String html = HighlightRig.COLORED.render(markdown);

        assertThat(html).doesNotContain("<script").doesNotContain("<img").contains("<span class=\"tok-string\">&lt;")
                .contains("&amp;").contains("&quot;");
        assertThat(HighlightRig.uncolored(html)).isEqualTo(HighlightRig.PLAIN.render(markdown));
    }

    @Test
    @DisplayName("a block in a language without highlighter renders exactly as before")
    void unknownLanguage() {
        final String markdown = "```java\nint x = 1;\n```\n\n```\nplain\n```\n";

        assertThat(HighlightRig.COLORED.render(markdown)).isEqualTo(HighlightRig.PLAIN.render(markdown))
                .contains("<pre><code class=\"language-java\">int x = 1;\n</code></pre>");
        assertThat(HighlightRig.COLORED.renderDocument(markdown).blocks()).isEmpty();
    }

    @Test
    @DisplayName("a valid XINI block is colored, checked and unmarked")
    void validXini() {
        final String markdown = "Text\n\n```xini\n#xini 1\n[a]\nkey = 1\n```\n";
        final RenderedMarkdown rendered = HighlightRig.COLORED.renderDocument(markdown);

        assertThat(rendered.html()).contains("<pre><code class=\"language-xini\">").contains("tok-name")
                .doesNotContain("code-invalid");
        assertThat(rendered.blocks()).singleElement().satisfies(block -> {
            assertThat(block.checked()).isTrue();
            assertThat(block.problem()).isNull();
            assertThat(block.code()).isEqualTo("#xini 1\n[a]\nkey = 1");
        });
        assertThat(HighlightRig.uncolored(rendered.html())).isEqualTo(HighlightRig.PLAIN.render(markdown));
    }

    @Test
    @DisplayName("a failing XINI block carries the marker with line and escaped message; an opted-out one does not")
    void failingXini() {
        final String failing = "#xini 1.1\n#feature preview syntax.relative_sections for 0.4\n[.a]\n";
        final String markdown = "```xini\n" + failing + "```\n\n> ```xini no-check\n> " + failing.replace("\n",
                "\n> ") + "```\n";
        final RenderedMarkdown rendered = HighlightRig.COLORED.renderDocument(markdown);

        assertThat(rendered.blocks()).hasSize(2);
        final HighlightedCode marked = rendered.blocks().getFirst();
        assertThat(marked.invalid()).isTrue();
        assertThat(rendered.html()).contains("<pre class=\"code-invalid\" data-check-line=\"2\" data-check-message=\"")
                .containsOnlyOnce("code-invalid").contains("<code class=\"language-xini\">");
        assertThat(rendered.blocks().get(1).checked()).isFalse();
        assertThat(rendered.blocks().get(1).problem()).isNull();
        assertThat(HighlightRig.uncolored(rendered.html())).isEqualTo(HighlightRig.PLAIN.render(markdown));
    }

    @Test
    @DisplayName("an unclosed and an empty colored block keep CommonMark's exact output")
    void edges() {
        for (final String markdown : new String[] {"```hostile\n```\n", "```hostile\nopen", "~~~hostile x y\na\n~~~",
            "- item\n\n  ```xini\n  [a]\n  ```\n"}) {
            assertThat(HighlightRig.uncolored(HighlightRig.COLORED.render(markdown))).as(markdown)
                    .isEqualTo(HighlightRig.PLAIN.render(markdown));
        }
    }
}
