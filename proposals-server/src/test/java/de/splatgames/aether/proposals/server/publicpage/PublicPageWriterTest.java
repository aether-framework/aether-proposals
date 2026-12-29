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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.platform.markdown.MarkdownRenderer;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.listing.ListedProject;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The description of a link preview is the plain text of rendered Markdown, short and cut at a word.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PublicPageWriterTest {

    @Test
    @DisplayName("tags are dropped, entities read and white space collapsed")
    void plainText() {
        assertThat(PublicPageWriter.describe("<p>Saves are <strong>atomic</strong> &amp; fast.</p>\n<ul><li>one"
                + "</li></ul>")).isEqualTo("Saves are atomic & fast. one");
        assertThat(PublicPageWriter.describe("<p>&lt;script&gt;</p>")).isEqualTo("<script>");
    }

    @Test
    @DisplayName("a long text is cut at a word to at most 200 characters with an ellipsis")
    void cut() {
        final String text = "word ".repeat(100);
        final String description = PublicPageWriter.describe("<p>" + text + "</p>");
        assertThat(description).hasSizeLessThanOrEqualTo(200).endsWith("word…");
        final String unbroken = "x".repeat(300);
        assertThat(PublicPageWriter.describe(unbroken)).isEqualTo("x".repeat(199) + "…");
        final String emoji = "x".repeat(198) + "\uD83D\uDE00" + "x".repeat(10);
        assertThat(PublicPageWriter.describe(emoji)).isEqualTo("x".repeat(198) + "…");
    }

    @Test
    @DisplayName("a field value is a person only when it is one")
    void uuid() {
        assertThat(PublicPageWriter.uuid("6f1c2c4e-1d1e-4b8a-9a55-0b8f2a3d4e5f")).isPresent();
        assertThat(PublicPageWriter.uuid("not a person")).isEmpty();
    }

    @Test
    @DisplayName("a field value written as code shows as code, escaped, and any other value as text")
    void plain() {
        assertThat(PublicPageWriter.plain("`#xini 1.1`").html()).isEqualTo("<code>#xini 1.1</code>");
        assertThat(PublicPageWriter.plain("`<b>`").html()).isEqualTo("<code>&lt;b&gt;</code>");
        assertThat(PublicPageWriter.plain("0.2.0").html()).isEqualTo("0.2.0");
        assertThat(PublicPageWriter.plain("`a` and `b`").html()).isEqualTo("`a` and `b`");
        assertThat(PublicPageWriter.plain("``").html()).isEqualTo("``");
    }

    @Test
    @DisplayName("an entry page names the instance, lists only public projects escaped and says signing in needs "
            + "scripts")
    void entry() {
        final String attack = "<script>alert(1)</script>\"><img src=x onerror=alert(1)>";
        final List<ListedProject> projects = List.of(
                new ListedProject("glass", "Glass " + attack, "Saves " + attack, Visibility.PUBLIC, 2, 1),
                new ListedProject("secret", "Secret engine", null, Visibility.PRIVATE, 0, 0));
        final PublicPageWriter writer = new PublicPageWriter(new MarkdownRenderer());
        final PublicPageTexts texts = new PublicPageTexts("en");
        final PublicPageWriter.Written start = writer.entry(EntryPage.START, "XINI " + attack, projects,
                "glass", texts, Optional.empty());
        final String content = start.content().html();
        assertThat(content).contains("<h1 class=\"pp-title\">XINI &lt;script&gt;")
                .contains("href=\"/p/glass\"").contains("Glass &lt;script&gt;").contains("Saves &lt;script&gt;")
                .contains("href=\"/projects?after=glass\"").doesNotContain("Secret").doesNotContain("<script>")
                .doesNotContain("<img src=x").contains(texts.text("entry.scripts"));
        assertThat(start.head().html()).contains("<title>XINI &lt;script&gt;");

        final PublicPageWriter.Written signIn = writer.entry(EntryPage.SIGN_IN, "XINI", List.of(), null,
                new PublicPageTexts("de"), Optional.of(URI.create("https://proposals.example.org")));
        assertThat(signIn.content().html()).contains("JavaScript").contains(new PublicPageTexts("de")
                .text("entry.empty")).doesNotContain("?after=");
        assertThat(signIn.head().html()).contains("<link rel=\"canonical\" href=\"https://proposals.example.org"
                + "/sign-in\">");
    }
}
