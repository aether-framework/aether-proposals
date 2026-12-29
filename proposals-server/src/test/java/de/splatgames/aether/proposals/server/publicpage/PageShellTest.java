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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.platform.web.ClientShell;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how a public page is written into the browser application's page: the application keeps its scripts and its
 * root element, the content sits in {@code <noscript>} and can never end it early.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PageShellTest {

    @Test
    @DisplayName("a page keeps the application's script, style sheet and root element and adds title, meta and content")
    void page() throws IOException {
        final String built = built();
        final String page = new PageShell(built).page("de", new Html().markup("<title>").text("A & B").markup(
                "</title><meta name=\"description\" content=\"x\">"), new Html().markup("<p>").text("Hello").markup(
                "</p>"));

        assertThat(page).contains("<html lang=\"de\">")
                .contains("<title>A &amp; B</title><meta name=\"description\" content=\"x\">")
                .doesNotContain("<title>Aether Proposals</title>")
                .contains("<div id=\"root\"></div><noscript><p>Hello</p></noscript>")
                .contains("<script type=\"module\" crossorigin src=\"/assets/index-BhlMBDYQ.js\"></script>")
                .contains("<link rel=\"stylesheet\" crossorigin href=\"/assets/index-CvZ8l9Lz.css\">")
                .contains("window.localStorage.getItem(\"aether-proposals.theme\")");
    }

    @Test
    @DisplayName("the content can never close the noscript element, in any case")
    void noscriptCannotEnd() {
        final String page = new PageShell(ClientShell.STAND_IN).page("en", new Html().markup("<title>t</title>"),
                new Html().sanitized("<pre>a</noscript><script>alert(1)</script></NoScRiPt >b</pre>"));

        assertThat(page).contains("<noscript><pre>a&lt;/noscript><script>alert(1)</script>&lt;/noscript >b</pre>"
                + "</noscript>");
        assertThat(page.toLowerCase(Locale.ROOT).split("</noscript", -1)).hasSize(2);
    }

    @Test
    @DisplayName("the plain page only changes the language, which is escaped")
    void plain() throws IOException {
        final String built = built();

        assertThat(new PageShell(built).plain("EN")).isEqualTo(built);
        assertThat(new PageShell(built).plain("de\"><script>")).startsWith("<!doctype html>\n<html lang=\"de&quot;"
                + "&gt;&lt;script&gt;\">");
    }

    @Test
    @DisplayName("a page without language, title or root element is refused")
    void incomplete() {
        assertThatThrownBy(() -> new PageShell("<html lang=\"en\"><title>t</title>"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PageShell("<title>t</title><div id=\"root\"></div>"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PageShell("<html lang=\"en\"><div id=\"root\"></div>"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the application's page yields the hash of its theme script; the stand-in has none")
    void hashes() throws IOException {
        final ClientShell shell = new ClientShell(built());

        assertThat(shell.scriptHashes()).hasSize(1).first().asString().matches("'sha256-[A-Za-z0-9+/]{43}='");
        assertThat(new ClientShell(ClientShell.STAND_IN).scriptHashes()).isEmpty();
        assertThat(new ClientShell("<p>no page</p>").document()).isEqualTo(ClientShell.STAND_IN);
        assertThat(new ClientShell("<html lang=\"en\"><title>t</title><div id=\"root\"></div><script>a</script>")
                .scriptHashes()).containsExactly("'sha256-ypeBEsobvcr6wjGzmiPcTaeG7/gUfE5yuYB3ha/uSLs='");
    }

    /**
     * Reads a copy of the page the browser application's build writes.
     *
     * @return the page
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static String built() throws IOException {
        try (InputStream in = PageShellTest.class.getResourceAsStream("/publicpage/built-index.html")) {
            return new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
