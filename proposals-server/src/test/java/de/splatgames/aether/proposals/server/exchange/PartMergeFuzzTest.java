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


package de.splatgames.aether.proposals.server.exchange;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.proposals.server.exchange.markdown.FileLayout;
import de.splatgames.aether.proposals.server.exchange.markdown.FileText;
import de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileReader;
import de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileWriter;
import de.splatgames.aether.proposals.server.exchange.markdown.ReadResult;
import de.splatgames.aether.proposals.server.proposal.content.ContentRules;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes the merge of an imported file into a stored text: a file that shows the stored text as an export does
 * leaves it byte for byte as it is, however lossy the file is, and a file that changes one section changes that
 * section only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PartMergeFuzzTest {

    /**
     * The XINI layout.
     */
    private static final FileLayout LAYOUT = XiniExchange.layout();

    /**
     * Reads the written files back.
     */
    private static final ProposalFileReader READER = new ProposalFileReader(LAYOUT);

    /**
     * Writes the stored texts as an export does.
     */
    private static final ProposalFileWriter WRITER = new ProposalFileWriter(LAYOUT);

    /**
     * The groups of the template and none, to pick from.
     */
    private static final List<String> GROUPS = List.of("", "bonsai", "origami", "samurai", "kanji", "kabuki",
            "kanna", "kaizen");

    /**
     * The longest fuzzed section text.
     */
    private static final int MAX_CHARS = 200;

    @FuzzTest(maxDuration = "2m")
    void shownFileKeepsStoredText(@NotNull final FuzzedDataProvider data) {
        final Map<String, String> fields = new HashMap<>();
        fields.put("author", data.consumeString(40));
        fields.put("target", data.consumeString(20));
        fields.put("language-level", data.pickValue(List.of("", "none", "0.1", data.consumeString(10))));
        final Map<String, String> sections = new HashMap<>();
        final List<SectionDefinition> definitions = LAYOUT.template().sections();
        for (final SectionDefinition section : definitions) {
            if (data.consumeBoolean()) {
                sections.put(section.key(), data.consumeString(MAX_CHARS));
            }
        }
        final String group = data.pickValue(GROUPS);
        final ProposalContent stored = new ProposalContent(data.consumeString(60), group.isEmpty() ? null : group,
                fields, sections, null);
        if (!ContentRules.check(LAYOUT.template(), stored).isEmpty()) {
            return;
        }
        final String name = LAYOUT.fileName(6, stored.title());
        final String written = WRITER.write(6, "draft", stored);
        if (!(READER.read(name, written.getBytes(StandardCharsets.UTF_8)) instanceof final ReadResult.Read shown)) {
            return;
        }

        final PartMerge.Merged same = PartMerge.merge(LAYOUT, stored, shown.content(), shown.content());
        assertThat(same.content()).as("the stored text after importing its own export").isEqualTo(stored);
        assertThat(same.changed()).isEmpty();

        final String key = data.pickValue(definitions).key();
        final String edit = data.consumeString(MAX_CHARS);
        final Map<String, String> fileSections = new HashMap<>(shown.content().sections());
        fileSections.put(key, edit);
        final ProposalContent file = new ProposalContent(shown.content().title(), shown.content().group(),
                shown.content().fields(), fileSections, null);
        final PartMerge.Merged edited = PartMerge.merge(LAYOUT, stored, shown.content(), file);
        if (FileText.lineFeeds(edit).equals(FileText.lineFeeds(shown.content().section(key)))) {
            assertThat(edited.content()).isEqualTo(stored);
        } else {
            assertThat(edited.content().section(key)).isEqualTo(edit);
        }
        for (final SectionDefinition section : definitions) {
            if (!section.key().equals(key)) {
                assertThat(edited.content().section(section.key())).isEqualTo(stored.section(section.key()));
            }
        }
        assertThat(edited.content().fields()).isEqualTo(stored.fields());
        assertThat(edited.content().title()).isEqualTo(stored.title());
    }
}
