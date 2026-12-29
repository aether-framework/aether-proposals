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

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.util.HtmlUtils;

/**
 * Feeds the page writer's escaping arbitrary text: no escaped text or attribute may hold a character that opens a
 * tag, ends an attribute or starts an entity of its own, and unescaping gives the text back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HtmlFuzzTest {

    /**
     * The most input one run uses.
     */
    private static final int MAX_BYTES = 4_096;

    /**
     * Escapes fuzzed text as content and as an attribute and checks what came out.
     *
     * @param data the fuzzed bytes
     */
    @FuzzTest(maxDuration = "2m")
    void escapedTextStaysText(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String text = new String(bounded, StandardCharsets.UTF_8);
        final String content = new Html().text(text).html();
        final String attribute = new Html().attribute("content", text).html();
        assertThat(content).doesNotContain("<", ">", "\"", "'");
        assertThat(attribute).startsWith(" content=\"").endsWith("\"");
        assertThat(attribute.substring(10, attribute.length() - 1)).doesNotContain("<", ">", "\"", "'");
        assertThat(HtmlUtils.htmlUnescape(content)).isEqualTo(text.replaceAll(
                "[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F\\uFFFE\\uFFFF]", ""));
    }
}
