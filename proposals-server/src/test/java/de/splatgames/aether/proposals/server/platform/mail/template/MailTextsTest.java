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

package de.splatgames.aether.proposals.server.platform.mail.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

/**
 * Checks how mails are written from their templates: languages, escaping, links, subjects and the checks of the text
 * files at start.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MailTextsTest {

    /**
     * The texts of the class path: the server's and the test templates.
     */
    @NotNull
    private final MailTexts texts;

    /**
     * Where the tests of broken files write them.
     */
    @TempDir
    private Path folder;

    /**
     * Reads the texts of the class path.
     *
     * @throws IOException if a file cannot be read
     */
    MailTextsTest() throws IOException {
        this.texts = new MailTexts("https://proposals.example.org");
    }

    @Test
    @DisplayName("a mail is written in German with du, and in English for an unknown or missing language")
    void languages() {
        assertThat(this.texts.languages()).containsExactly("de", "en");
        assertThat(this.texts.language("de-AT")).isEqualTo("de");
        assertThat(this.texts.language("DE")).isEqualTo("de");
        assertThat(this.texts.language("fr")).isEqualTo("en");
        assertThat(this.texts.language(null)).isEqualTo("en");
        assertThat(this.texts.language(" ")).isEqualTo("en");

        final RenderedMail german = this.texts.render("digest", "de", Map.of("items", "Eins"));
        assertThat(german.language()).isEqualTo("de");
        assertThat(german.subject()).isEqualTo("Deine Zusammenfassung von Aether Proposals");
        assertThat(german.plain()).contains("Das ist seit deiner letzten Mail passiert:");
        assertThat(german.html()).startsWith("<!DOCTYPE html>\n<html lang=\"de\">");
        assertThat(this.texts.render("digest", "fr", Map.of("items", "One")).subject())
                .isEqualTo("Your digest from Aether Proposals");
    }

    @Test
    @DisplayName("every template of the server is written in every language")
    void everyTemplate() {
        for (final String language : this.texts.languages()) {
            for (final String template : this.texts.templates()) {
                final RenderedMail mail = this.texts.render(template, language, Map.ofEntries(Map.entry("name", "Ada"),
                        Map.entry("items", "x"), Map.entry("project", "Core"), Map.entry("item", "P-001 Title"),
                        Map.entry("actor", "Ada"), Map.entry("from", "review"), Map.entry("to", "accepted"),
                        Map.entry("count", "2"), Map.entry("version", "3")));
                assertThat(mail.subject()).as(template + " in " + language).isNotBlank();
                assertThat(mail.plain()).as(template + " in " + language).doesNotContain("{");
            }
        }
    }

    @Test
    @DisplayName("values are escaped in HTML, kept as they are in plain text, and never read as places")
    void escaping() {
        final String hostile = "<script>alert('x')</script> & \"{code}\"";

        final RenderedMail mail = this.texts.render("sample", "en", Map.of("name", hostile, "note", "<b>n</b>"));

        assertThat(mail.html()).doesNotContain("<script>", "<b>n</b>")
                .contains("Hi &lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;{code}&quot;, this is")
                .contains("&lt;b&gt;n&lt;/b&gt;");
        assertThat(mail.plain()).contains("Hi " + hostile + ", this is a sample mail.");
        assertThat(mail.subject()).isEqualTo("Hello " + hostile);
        assertThat(mail.html()).contains("<title>Hello &lt;script&gt;");
    }

    @Test
    @DisplayName("a value cannot break the subject into a second header line")
    void subjectStaysOneLine() {
        final RenderedMail mail = this.texts.render("sample", "en",
                Map.of("name", "Ada\r\nBcc: eve@example.org\u2028x\u0000"));

        assertThat(mail.subject()).isEqualTo("Hello Ada Bcc: eve@example.org x");
    }

    @Test
    @DisplayName("links must be absolute http or https addresses, and a link with a quote cannot leave its attribute")
    void links() {
        final RenderedMail mail = this.texts.render("sample", "en",
                Map.of("name", "Ada", "link", "https://proposals.example.org/a?b=1&c=2"));
        assertThat(mail.html()).contains("href=\"https://proposals.example.org/a?b=1&amp;c=2\"")
                .contains(">Open it</a>");
        assertThat(mail.plain()).contains("Open it:\nhttps://proposals.example.org/a?b=1&c=2\n");

        for (final String bad : List.of("javascript:alert(1)", "/relative", "https://x.example/\"onmouseover=x",
                "https://x.example/a b", "ftp://x.example/", "https:///nohost", "mailto:ada@example.org")) {
            assertThatThrownBy(() -> this.texts.render("sample", "en", Map.of("name", "Ada", "link", bad)))
                    .as(bad).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("'link'");
            assertThatThrownBy(() -> this.texts.render("sample", "en", Map.of("name", "Ada", "unsubscribe", bad)))
                    .as(bad).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("'unsubscribe'");
        }
    }

    @Test
    @DisplayName("a decision's mail names the outcome and quotes its reason in both languages")
    void decisionQuotesItsReason() {
        final Map<String, String> values = Map.of("project", "Glazz2D", "item", "GLA-0001 Smooth pans", "actor",
                "Dana Weber", "from", "Review", "to", "Accepted", "excerpt", "The benchmark shows a clear win.",
                "link", "https://proposals.example.org/p/GLA/1#post-4");
        final RenderedMail english = this.texts.render("notification.decision", "en", values);
        assertThat(english.subject()).isEqualTo("[Glazz2D] GLA-0001 Smooth pans: Accepted");
        assertThat(english.plain()).contains("Dana Weber decided GLA-0001 Smooth pans of Glazz2D: it went from Review "
                + "to Accepted.").contains("“The benchmark shows a clear win.”");
        assertThat(this.texts.render("notification.decision", "de", values).plain())
                .contains("„The benchmark shows a clear win.“");
        final Map<String, String> hidden = new HashMap<>(values);
        hidden.remove("excerpt");
        assertThat(this.texts.render("notification.decision", "en", hidden).plain())
                .as("a hidden reason leaves its line out").doesNotContain("“");
    }

    @Test
    @DisplayName("a paragraph whose value is missing is left out; a missing value of the subject is refused")
    void missingValues() {
        final RenderedMail mail = this.texts.render("sample", "en", Map.of("name", "Ada"));

        assertThat(mail.plain()).isEqualTo("""
                Hi Ada, this is a sample mail.

                --\s
                This mail was sent automatically by Aether Proposals. Replies to it are not read.
                https://proposals.example.org
                """);
        assertThatThrownBy(() -> this.texts.render("sample", "en", Map.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[name]");
        assertThatThrownBy(() -> this.texts.render("nothing-here", "en", Map.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("'nothing-here'");
    }

    @Test
    @DisplayName("a code is shown large, items become a list split on any line end, and unsubscribe a foot link")
    void specialParagraphs() {
        final RenderedMail sample = this.texts.render("sample", "en", Map.of("name", "Ada", "code", "0123 4567",
                "unsubscribe", "https://proposals.example.org/u/1"));
        assertThat(sample.html()).contains("letter-spacing:4px;color:#1c2200\">0123 4567</p>")
                .contains("<a href=\"https://proposals.example.org/u/1\" style=\"color:#607a06\">Stop these mails</a>");
        assertThat(sample.plain()).contains("\n0123 4567\n")
                .contains("Stop these mails: https://proposals.example.org/u/1");

        final RenderedMail digest = this.texts.render("digest", "en", Map.of("items", "One\r\nTwo <2>\rThree\n\n  \n"));
        assertThat(digest.plain()).contains("- One\n- Two <2>\n- Three\n");
        assertThat(digest.html()).contains("<li style=\"margin:0 0 6px\">Two &lt;2&gt;</li>")
                .doesNotContain("<li style=\"margin:0 0 6px\"></li>");
    }

    @Test
    @DisplayName("an unsubscribe link longer than 900 characters is refused, so its header stays within limits")
    void unsubscribeCapped() {
        final String base = "https://proposals.example.org/u/";
        final String longest = base + "x".repeat(900 - base.length());

        assertThat(this.texts.render("sample", "en", Map.of("name", "A", "unsubscribe", longest)).plain())
                .contains(longest);
        assertThatThrownBy(() -> this.texts.render("sample", "en", Map.of("name", "A", "unsubscribe", longest + "x")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("900");
    }

    @Test
    @DisplayName("without a public address the foot has no link, and a wrong one stops the start")
    void publicAddress() throws IOException {
        final MailTexts bare = new MailTexts("", this.files(Map.of("en.properties", english(""))));
        assertThat(bare.render("t", "en", Map.of()).plain()).endsWith("-- \nFoot.\n");

        assertThatThrownBy(() -> new MailTexts("proposals.example.org", List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("proposals.public-address");
    }

    @Test
    @DisplayName("another language must have every key of English with the same places, or the start stops")
    void languagesAgree() throws IOException {
        assertThatThrownBy(() -> new MailTexts("", this.files(Map.of("en.properties", english(""),
                "de.properties", "footer=Fuß.\nunsubscribe=Ab\nt.subject=Betreff {name}\n"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("mail/de.properties")
                .hasMessageContaining("[t.1, t.subject]");
        assertThatThrownBy(() -> new MailTexts("", this.files(Map.of("de.properties", english("")))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("mail/en.properties is missing");
        assertThatThrownBy(() -> new MailTexts("", this.files(Map.of("en.properties",
                "footer=F\nunsubscribe=U\nt.subject=S\nt.1={link}\n"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("[t.button]");
        assertThatThrownBy(() -> new MailTexts("", this.files(Map.of("english.properties", english("")))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not named after a language");
    }

    @Test
    @DisplayName("files of one language are merged, and a key in two of them stops the start")
    void merged() throws IOException {
        final Path first = Files.createDirectories(this.folder.resolve("a"));
        final Path second = Files.createDirectories(this.folder.resolve("b"));
        Files.writeString(first.resolve("en.properties"), english(""), StandardCharsets.UTF_8);
        Files.writeString(second.resolve("en.properties"), "u.subject=More\nu.1=Text\n", StandardCharsets.UTF_8);
        final MailTexts merged = new MailTexts("", List.of(new FileSystemResource(first.resolve("en.properties")),
                new FileSystemResource(second.resolve("en.properties"))));
        assertThat(merged.templates()).containsExactly("t", "u");

        Files.writeString(second.resolve("en.properties"), "t.1=Twice\n", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new MailTexts("", List.of(new FileSystemResource(first.resolve("en.properties")),
                new FileSystemResource(second.resolve("en.properties")))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("t.1 stands in two files");
    }

    /**
     * Writes a small English file.
     *
     * @param extra more lines
     * @return the text of the file
     */
    @NotNull
    private static String english(@NotNull final String extra) {
        return "footer=Foot.\nunsubscribe=Stop\nt.subject=Subject\nt.1=Text\n" + extra;
    }

    /**
     * Writes files into the temporary folder.
     *
     * @param contents the text of each file by name
     * @return the files
     * @throws IOException if one cannot be written
     */
    @NotNull
    private List<Resource> files(@NotNull final Map<String, String> contents) throws IOException {
        final List<Resource> files = new ArrayList<>();
        for (final Map.Entry<String, String> entry : contents.entrySet()) {
            final Path file = this.folder.resolve(entry.getKey());
            Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
            files.add(new FileSystemResource(file));
        }
        return files;
    }
}
