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

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The words of the public pages exist in English and German with the same keys, and the language follows the
 * browser's wish with English as the fallback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PublicPageTextsTest {

    @Test
    @DisplayName("English and German have the same keys, and every text formats")
    void sameKeys() throws IOException {
        final Properties english = load("texts.properties");
        final Properties german = load("texts_de.properties");
        assertThat(german.stringPropertyNames()).isEqualTo(english.stringPropertyNames());
        for (final String language : new String[] {"en", "de"}) {
            final PublicPageTexts texts = new PublicPageTexts(language);
            for (final String key : english.stringPropertyNames()) {
                final String text = "topics.posts".equals(key) || "entry.open".equals(key) ? texts.text(key, 3)
                        : texts.text(key, "A", "B", "C", 4);
                assertThat(text).as(language + " " + key).isNotBlank().doesNotContain("{").doesNotContain("'");
            }
        }
        assertThat(german.getProperty("proposal.discussion")).isEqualTo("Diskussion");
    }

    @Test
    @DisplayName("the language is the first one asked for that exists, English otherwise")
    void choose() {
        assertThat(PublicPageTexts.choose(Locale.LanguageRange.parse("de-AT,en;q=0.5")).language()).isEqualTo("de");
        assertThat(PublicPageTexts.choose(Locale.LanguageRange.parse("fr,de;q=0.4")).language()).isEqualTo("de");
        assertThat(PublicPageTexts.choose(Locale.LanguageRange.parse("fr")).language()).isEqualTo("en");
        assertThat(PublicPageTexts.choose(List.of()).language()).isEqualTo("en");
        assertThatThrownBy(() -> new PublicPageTexts("fr")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("counts, dates and preview locales are written per language")
    void formats() {
        final PublicPageTexts english = new PublicPageTexts("en");
        final PublicPageTexts german = new PublicPageTexts("de");
        assertThat(english.text("topics.posts", 0)).isEqualTo("no posts");
        assertThat(english.text("topics.posts", 1)).isEqualTo("1 post");
        assertThat(english.text("topics.posts", 1200)).isEqualTo("1,200 posts");
        assertThat(english.date(Instant.parse("2026-12-24T10:00:00Z"))).isEqualTo("Dec 24, 2026");
        assertThat(german.date(Instant.parse("2026-12-24T10:00:00Z"))).isEqualTo("24.12.2026");
        assertThat(english.previewLocale()).isEqualTo("en_US");
        assertThat(german.previewLocale()).isEqualTo("de_DE");
    }

    /**
     * Loads one translation file.
     *
     * @param name its name
     * @return its texts
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static Properties load(@NotNull final String name) throws IOException {
        final Properties properties = new Properties();
        try (InputStream in = PublicPageTextsTest.class.getResourceAsStream("/publicpage/" + name)) {
            assertThat(in).as(name).isNotNull();
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return properties;
    }
}
