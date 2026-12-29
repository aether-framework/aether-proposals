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
import java.util.Locale;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Feeds arbitrary text to the Markdown renderer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkdownRendererFuzzTest {

    /**
     * The largest input one invocation looks at.
     */
    private static final int MAX_BYTES = 16_384;

    /**
     * An HTML tag the renderer does not produce itself.
     */
    private static final Pattern FOREIGN_TAG = Pattern.compile("<(?!/?(p|h[1-6]|ul|ol|li|blockquote|pre|code|em|"
            + "strong|a|img|hr|br|table|thead|tbody|tr|th|td|del|div|input|span)[\\s>/])", Pattern.CASE_INSENSITIVE);

    /**
     * The renderer under test.
     */
    private static final MarkdownRenderer RENDERER = new MarkdownRenderer();

    @FuzzTest(maxDuration = "2m")
    void rendersOnlyItsOwnTagsAndNoScriptLinks(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String html;
        try {
            html = RENDERER.render(new String(bounded, StandardCharsets.UTF_8));
        } catch (final UnrenderableMarkdownException refused) {
            return;
        }

        assertThat(FOREIGN_TAG.matcher(html).find()).as(html).isFalse();
        assertThat(html.toLowerCase(Locale.ROOT)).doesNotContain("href=\"javascript:")
                .doesNotContain("src=\"javascript:");
    }
}
