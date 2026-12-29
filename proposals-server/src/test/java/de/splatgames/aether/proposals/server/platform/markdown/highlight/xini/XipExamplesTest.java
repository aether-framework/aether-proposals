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

import de.splatgames.aether.proposals.server.platform.markdown.MarkdownRenderer;
import de.splatgames.aether.proposals.server.platform.markdown.RenderedMarkdown;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeDiagnostic;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeHighlighting;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightedCode;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenRole;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs every {@code xini} example of the real XINI proposals through the renderer: each one must be colored, none
 * may fall back to plain text, and the check must fail on exactly the examples XINI's parser rejects.
 *
 * <p>The examples that fail show syntax that later XINI versions are to bring (mostly {@code #feature} lines, which
 * XINI 1.0 reserves), and a few that are wrong in the text; the list below names each one by file, the file line of
 * its first problem and the problem's code. A change to the proposals or to the XINI version shows up here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XipExamplesTest {

    /**
     * The examples XINI 0.1.1 rejects: file, file line of the first problem, code.
     */
    private static final String FAILING = """
            README:122 XINI0221
            TEMPLATE:25 XINI1211
            XIP-0001:341 XINI2004
            XIP-0001:359 XINI0029
            XIP-0001:391 XINI0029
            XIP-0001:443 XINI2004
            XIP-0001:491 XINI2004
            XIP-0001:1152 XINI1300
            XIP-0002:777 XINI0221
            XIP-0002:791 XINI0221
            XIP-0002:804 XINI0221
            XIP-0003:48 XINI0221
            XIP-0003:215 XINI0221
            XIP-0003:430 XINI0221
            XIP-0004:52 XINI0052
            XIP-0004:185 XINI0221
            XIP-0004:310 XINI0052
            XIP-0004:338 XINI0221
            XIP-0004:379 XINI0221
            XIP-0004:415 XINI0221
            XIP-0005:178 XINI0029
            XIP-0005:395 XINI0029
            XIP-0006:560 XINI0221
            XIP-0006:594 XINI0221
            XIP-0007:116 XINI0221
            XIP-0008:96 XINI0221
            XIP-0008:134 XINI0221
            XIP-0008:173 XINI0221
            XIP-0009:103 XINI0221
            XIP-0009:134 XINI0221
            XIP-0010:120 XINI0221
            XIP-0011:92 XINI0221
            XIP-0012:94 XINI0221
            XIP-0013:85 XINI0221
            XIP-0014:86 XINI0221
            XIP-0014:125 XINI0221
            XIP-0015:82 XINI0221
            XIP-0017:104 XINI0221
            XIP-0018:96 XINI0221
            XIP-0019:119 XINI0221
            XIP-0020:80 XINI0221
            XIP-0020:113 XINI0221
            XIP-0021:120 XINI0221
            XIP-0021:194 XINI0221
            XIP-0022:74 XINI0221
            XIP-0023:80 XINI0221
            XIP-0024:91 XINI0221
            XIP-0024:126 XINI0221
            XIP-0025:102 XINI0221
            XIP-0026:120 XINI0221
            XIP-0026:161 XINI0221
            XIP-0027:153 XINI0221
            XIP-0043:125 XINI0221
            XIP-0043:185 XINI0221
            XIP-0043:243 XINI0221
            XIP-0043:275 XINI0221
            """;

    /**
     * Renders with the XINI highlighter and limits a slow machine cannot exceed, so no example falls back for time.
     */
    private static final MarkdownRenderer RENDERER = new MarkdownRenderer(new CodeHighlighting(List.of(
            new XiniHighlighter()), Duration.ofSeconds(10), Duration.ofSeconds(60)));

    @Test
    @DisplayName("all 131 examples are colored and checked, and only the known ones fail")
    void examples() throws IOException, URISyntaxException {
        final Path folder = Path.of(Objects.requireNonNull(XipExamplesTest.class.getResource("/exchange/xini"))
                .toURI());
        final List<String> failing = new ArrayList<>();
        int blocks = 0;
        try (Stream<Path> files = Files.list(folder)) {
            for (final Path file : files.filter(path -> path.toString().endsWith(".md")).sorted().toList()) {
                final String text = Files.readString(file, StandardCharsets.UTF_8);
                final RenderedMarkdown rendered = RENDERER.renderDocument(text);
                int from = 0;
                for (final HighlightedCode block : rendered.blocks()) {
                    blocks++;
                    assertThat(block.checked()).as(file.getFileName() + " block " + blocks).isTrue();
                    assertThat(block.segments()).as(file.getFileName() + " block " + blocks)
                            .anyMatch(segment -> segment.role() != TokenRole.PLAIN);
                    final int at = text.indexOf(block.code(), from);
                    assertThat(at).isNotNegative();
                    from = at + block.code().length();
                    final CodeDiagnostic problem = block.problem();
                    if (problem != null) {
                        final long line = text.substring(0, at).chars().filter(c -> c == '\n').count()
                                + problem.line();
                        failing.add(name(file) + ":" + line + " " + problem.code());
                    }
                }
            }
        }

        assertThat(blocks).isEqualTo(131);
        assertThat(failing).containsExactlyElementsOf(FAILING.lines().toList());
    }

    /**
     * Shortens a file name for the list: the proposal number, or the name without its extension.
     *
     * @param file the file
     * @return the short name
     */
    @NotNull
    private static String name(@NotNull final Path file) {
        final String name = file.getFileName().toString().replace(".md", "");
        return name.startsWith("XIP-") ? name.substring(0, 8) : name;
    }
}
