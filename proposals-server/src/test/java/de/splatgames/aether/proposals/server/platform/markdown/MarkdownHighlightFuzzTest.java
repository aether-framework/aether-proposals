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

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;

/**
 * Feeds Markdown with code blocks to the renderer with highlighters: without its spans and markers, the HTML must be
 * exactly the HTML of the renderer without highlighters, so highlighting can never add markup or lose code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkdownHighlightFuzzTest {

    /**
     * The most input one run uses.
     */
    private static final int MAX_BYTES = 8_192;

    /**
     * Renders fuzzed Markdown both ways and compares.
     *
     * @param data the fuzzed bytes
     */
    @FuzzTest(maxDuration = "2m")
    void coloringOnlyAddsSpans(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String text = new String(bounded, StandardCharsets.UTF_8);
        final String plain;
        try {
            plain = HighlightRig.PLAIN.render(text);
        } catch (final UnrenderableMarkdownException refused) {
            return;
        }
        final String colored;
        try {
            colored = HighlightRig.COLORED.render(text);
        } catch (final UnrenderableMarkdownException longer) {
            return;
        }

        assertThat(HighlightRig.uncolored(colored)).isEqualTo(plain);
    }
}
