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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks file name and title line patterns and the slug of a title.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NamePatternTest {

    @Test
    @DisplayName("the slug lower-cases, leaves parenthesized parts out and joins words with single hyphens")
    void slug() {
        assertThat(NamePattern.slug("Mutating methods (`mut self`)")).isEqualTo("mutating-methods");
        assertThat(NamePattern.slug("Collections: sets, ranges as values and lazy iterators"))
                .isEqualTo("collections-sets-ranges-as-values-and-lazy-iterators");
        assertThat(NamePattern.slug("API stability from 0.2.0")).isEqualTo("api-stability-from-0-2-0");
        assertThat(NamePattern.slug("  --Ünïcode!!  ")).isEqualTo("n-code");
        assertThat(NamePattern.slug("(only parentheses)")).isEqualTo(NamePattern.EMPTY_SLUG);
    }

    @Test
    @DisplayName("a pattern renders its placeholders and its regex reads them back")
    void renderAndMatch() {
        final NamePattern pattern = NamePattern.parse("{prefix}-{number}-{slug}.md");
        assertThat(pattern.placeholders()).containsExactly("prefix", "number", "slug");
        final String name = pattern.render(Map.of("prefix", "XIP", "number", "0042", "slug", "the-xip-process"));
        assertThat(name).isEqualTo("XIP-0042-the-xip-process.md");
        final Matcher matcher = pattern.regex("XIP", 4).matcher(name);
        assertThat(matcher.matches()).isTrue();
        assertThat(matcher.group("number")).isEqualTo("0042");
        assertThat(pattern.regex("XIP", 4).matcher("XIP-042-x.md").matches()).isFalse();
        assertThat(pattern.regex("XIP", 4).matcher("XIP-0042-Upper.md").matches()).isFalse();
        assertThat(pattern.literalStart("XIP")).isEqualTo("XIP-");
        assertThat(pattern.toString()).isEqualTo("{prefix}-{number}-{slug}.md");
    }

    @Test
    @DisplayName("regex metacharacters in literals and the prefix are matched literally")
    void literalsAreQuoted() {
        final NamePattern pattern = NamePattern.parse("[{prefix}].{number}.md");
        assertThat(pattern.regex("A+B", 2).matcher("[A+B].07.md").matches()).isTrue();
        assertThat(pattern.regex("A+B", 2).matcher("[AAB]x07.md").matches()).isFalse();
    }

    @Test
    @DisplayName("unknown placeholders and unbalanced braces are refused")
    void malformedPatterns() {
        for (final String bad : List.of("{name}.md", "{number.md", "number}.md")) {
            assertThatThrownBy(() -> NamePattern.parse(bad)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> NamePattern.parse("{number}").render(Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
