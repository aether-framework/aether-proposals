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


package de.splatgames.aether.proposals.server.exchange.markdown;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.proposals.server.exchange.XiniExchange;
import de.splatgames.aether.proposals.server.exchange.format.ValueMapping;
import de.splatgames.aether.proposals.server.exchange.format.ValueSource;
import de.splatgames.aether.proposals.server.proposal.content.ContentRules;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Feeds arbitrary files and arbitrary proposals to the reader and the writer and checks that nothing is lost.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProposalFileReaderFuzzTest {

    /**
     * The XINI layout.
     */
    private static final FileLayout LAYOUT = XiniExchange.layout();

    /**
     * The reader under test.
     */
    private static final ProposalFileReader READER = new ProposalFileReader(LAYOUT);

    /**
     * The writer under test.
     */
    private static final ProposalFileWriter WRITER = new ProposalFileWriter(LAYOUT);

    /**
     * Finds the number and title in a title line, to name a fuzzed file so that it gets past the name check.
     */
    private static final Pattern TITLE = Pattern.compile("# XIP-([0-9]{4,9}): ([^\\n\\r]+)");

    /**
     * The states of the template, to pick from.
     */
    private static final List<String> STATES = List.of("draft", "review", "accepted", "implemented", "rejected",
            "withdrawn");

    /**
     * The groups of the template and none, to pick from.
     */
    private static final List<String> GROUPS = List.of("", "bonsai", "origami", "samurai", "kanji", "kabuki",
            "kanna", "kaizen");

    /**
     * The longest fuzzed text.
     */
    private static final int MAX_CHARS = 2_000;

    @FuzzTest(maxDuration = "2m")
    void readFileNeverLosesText(@NotNull final FuzzedDataProvider data) {
        final byte[] bytes = data.consumeRemainingAsBytes();
        final Matcher title = TITLE.matcher(new String(bytes, StandardCharsets.UTF_8));
        final String name = title.lookingAt() ? LAYOUT.fileName(Integer.parseInt(title.group(1)), title.group(2))
                : "XIP-0001-proposal.md";
        final ReadResult result = READER.read(name, bytes);
        switch (result) {
            case ReadResult.Refused refused -> {
                assertThat(refused.reason()).isNotBlank();
                assertThat(refused.line()).isNotNegative();
            }
            case ReadResult.Read read -> {
                assertThat(WRITER.write(read.number(), read.state(), read.content())).isEqualTo(read.text());
                assertThat(ContentRules.check(LAYOUT.template(), read.content())).isEmpty();
                final ReadResult again = READER.read(name, read.text().getBytes(StandardCharsets.UTF_8));
                assertThat(again).isInstanceOfSatisfying(ReadResult.Read.class, second -> {
                    assertThat(second.content()).isEqualTo(read.content());
                    assertThat(second.state()).isEqualTo(read.state());
                });
            }
        }
    }

    @FuzzTest(maxDuration = "2m")
    void writtenProposalReadsBack(@NotNull final FuzzedDataProvider data) {
        final int number = data.consumeInt(1, 99_999);
        final String state = data.pickValue(STATES);
        final String group = data.pickValue(GROUPS);
        final Map<String, String> fields = new HashMap<>();
        fields.put("author", data.consumeString(60));
        fields.put("target", data.consumeString(20));
        fields.put("issues", data.consumeString(40));
        fields.put("created", data.consumeBoolean() ? "2026-12-26" : "");
        final Map<String, String> sections = new HashMap<>();
        for (final SectionDefinition section : LAYOUT.template().sections()) {
            if (data.consumeBoolean()) {
                sections.put(section.key(), data.consumeString(MAX_CHARS / 10));
            }
        }
        final ProposalContent content = new ProposalContent(data.consumeString(80), group.isEmpty() ? null : group,
                fields, sections, null);
        if (!ContentRules.check(LAYOUT.template(), content).isEmpty()) {
            return;
        }
        final String text = WRITER.write(number, state, content);
        final ReadResult result = READER.read(LAYOUT.fileName(number, content.title()),
                text.getBytes(StandardCharsets.UTF_8));
        if (result instanceof final ReadResult.Read read) {
            assertThat(read.number()).isEqualTo(number);
            assertThat(read.state()).isEqualTo(state);
            assertThat(WRITER.write(number, read.state(), read.content())).isEqualTo(text);
            if (lossless(content)) {
                assertThat(read.content()).as("the text read back from %s", text).isEqualTo(content);
            }
        } else {
            final ReadResult.Refused refused = (ReadResult.Refused) result;
            assertThat(refused.reason()).as("a written proposal that does not read back: %s", text).isNull();
        }
    }

    /**
     * Tells whether a file can carry a text without changing it. It cannot when sections mix line endings or hold a
     * lone carriage return, when a code fence is never closed (the writer closes it), when the last section ends with
     * a line feed (the file ends with exactly one), when the title or a field holds a carriage return, and when a
     * field equals the text its row writes for no value.
     *
     * @param content the text
     * @return whether the text reads back unchanged
     */
    private static boolean lossless(@NotNull final ProposalContent content) {
        final boolean anyCr = content.sections().values().stream().anyMatch(text -> text.indexOf('\r') >= 0);
        if (anyCr && !ProposalFileWriter.crlf(content)) {
            return false;
        }
        if (content.sections().values().stream().anyMatch(text -> !fencesClosed(text))) {
            return false;
        }
        final List<SectionDefinition> sections = LAYOUT.template().sections();
        if (content.section(sections.getLast().key()).endsWith("\n")) {
            return false;
        }
        if (content.title().indexOf('\r') >= 0
                || content.fields().values().stream().anyMatch(value -> value.indexOf('\r') >= 0)) {
            return false;
        }
        for (final ValueMapping row : LAYOUT.format().header()) {
            if (row.source() == ValueSource.FIELD && !row.empty().isEmpty()
                    && content.field(Objects.requireNonNull(row.field())).equals(row.empty())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tells whether every code fence a section opens is closed again.
     *
     * @param text the section text
     * @return {@code true} if no fence is left open
     */
    private static boolean fencesClosed(@NotNull final String text) {
        String fence = null;
        for (final String raw : text.split("\n", -1)) {
            final String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (fence == null) {
                fence = Fences.opening(line);
            } else if (Fences.closes(line, fence)) {
                fence = null;
            }
        }
        return fence == null;
    }
}
