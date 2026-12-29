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

package de.splatgames.aether.proposals.server.platform.markdown.highlight.xini;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeDiagnostic;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightDeadline;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.Highlighting;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenSpan;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;

/**
 * Feeds the XINI highlighter arbitrary text: it must never throw, its spans must cover the text exactly and in order,
 * and every problem must point into the text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniHighlighterFuzzTest {

    /**
     * The most input one run uses.
     */
    private static final int MAX_BYTES = 8_192;

    /**
     * The highlighter under test.
     */
    private static final XiniHighlighter HIGHLIGHTER = new XiniHighlighter();

    /**
     * Highlights fuzzed text and checks the cover.
     *
     * @param data the fuzzed bytes
     */
    @FuzzTest(maxDuration = "2m")
    void spansCoverTheCodeExactly(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String code = new String(bounded, StandardCharsets.UTF_8);
        final Highlighting result = HIGHLIGHTER.highlight(code, HighlightDeadline.never());

        int at = 0;
        for (final TokenSpan span : result.spans()) {
            assertThat(span.start()).isEqualTo(at);
            assertThat(span.end()).isGreaterThan(span.start());
            at = span.end();
        }
        assertThat(at).isEqualTo(code.length());
        final long lines = code.lines().count() + 1;
        for (final CodeDiagnostic problem : result.diagnostics()) {
            assertThat((long) problem.line()).isLessThanOrEqualTo(lines);
        }
    }
}
