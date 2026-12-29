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


package de.splatgames.aether.proposals.server.exchange.format;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Feeds arbitrary patterns and titles to the name patterns and checks that what is rendered is always matched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NamePatternFuzzTest {

    @FuzzTest(maxDuration = "1m")
    void renderedNamesMatch(@NotNull final FuzzedDataProvider data) {
        final String title = data.consumeString(100);
        final String text = data.consumeRemainingAsString();
        final NamePattern pattern;
        try {
            pattern = NamePattern.parse(text);
        } catch (final IllegalArgumentException refused) {
            assertThat(refused.getMessage()).isNotBlank();
            return;
        }
        assertThat(pattern.toString()).isEqualTo(text);
        final String slug = NamePattern.slug(title);
        assertThat(slug).matches("[a-z0-9]+(-[a-z0-9]+)*");
        final String rendered = pattern.render(Map.of(NamePattern.PREFIX, "P+", NamePattern.NUMBER, "0042",
                NamePattern.SLUG, slug, NamePattern.TITLE, title.isEmpty() ? "x" : title.replace('\n', ' ')
                        .replace('\r', ' ')));
        assertThat(pattern.regex("P+", 4).matcher(rendered).matches()).as(rendered).isTrue();
        assertThat(rendered).startsWith(pattern.literalStart("P+"));
    }
}
