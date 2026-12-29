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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeDiagnostic;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeHighlighter;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeHighlighting;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightDeadline;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightSettings;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.Highlighting;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * Checks that a slow check keeps its answer where an author waits for it, while coloring stays tightly bounded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HighlightBudgetTest {

    /**
     * A block the slow highlighter takes.
     */
    private static final String BLOCK = "```slow\nx\n```\n";

    @Test
    @DisplayName("a check slower than the coloring budget is still named to the author, but not waited for elsewhere")
    void slowCheck() {
        final HighlightSettings settings = new HighlightSettings(Duration.ofMillis(50), Duration.ofMillis(50),
                Duration.ofMinutes(10), Duration.ofMinutes(10));
        try (CodeHighlighting highlighting = new CodeHighlighting(List.of(new Slow()), settings)) {
            final MarkdownRenderer renderer = new MarkdownRenderer(highlighting);

            assertThat(renderer.renderDocument(BLOCK).blocks()).singleElement().satisfies(block -> {
                assertThat(block.checked()).isTrue();
                assertThat(block.problem()).isNotNull();
            });
            assertThat(renderer.render(BLOCK)).doesNotContain("code-invalid");
        }
    }

    @Test
    @DisplayName("the budgets have defaults, and a budget that is not positive is refused")
    void settings() {
        final HighlightSettings defaults = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("proposals.highlight", HighlightSettings.class);

        assertThat(defaults).isEqualTo(new HighlightSettings(Duration.ofMillis(250), Duration.ofSeconds(2),
                Duration.ofSeconds(5), Duration.ofSeconds(10)));
        assertThatIllegalArgumentException().isThrownBy(() -> new HighlightSettings(Duration.ZERO,
                defaults.textBudget(), defaults.checkBlockBudget(), defaults.checkTextBudget()));
    }

    /**
     * A highlighter that checks its language and takes half a second to do it.
     */
    private static final class Slow implements CodeHighlighter {

        /**
         * Creates it.
         */
        Slow() {
            // Nothing to set up.
        }

        /**
         * {@inheritDoc}
         *
         * @return {@code slow}
         */
        @NotNull
        @Override
        public Set<String> languages() {
            return Set.of("slow");
        }

        /**
         * {@inheritDoc}
         *
         * @return {@code true}
         */
        @Override
        public boolean checks() {
            return true;
        }

        /**
         * {@inheritDoc}
         *
         * @param code     the code
         * @param deadline unused
         * @return one problem, after half a second
         */
        @NotNull
        @Override
        public Highlighting highlight(@NotNull final String code, @NotNull final HighlightDeadline deadline) {
            try {
                new CountDownLatch(1).await(500, TimeUnit.MILLISECONDS);
            } catch (final InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
            return new Highlighting(List.of(), List.of(new CodeDiagnostic(1, 1, "SLOW1", "slow")));
        }
    }
}
