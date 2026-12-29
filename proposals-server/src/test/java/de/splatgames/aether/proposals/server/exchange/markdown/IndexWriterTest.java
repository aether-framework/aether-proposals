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

import de.splatgames.aether.proposals.server.exchange.XiniExchange;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the index table: written from the XINI proposals it equals the table in XINI's README, in any input order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IndexWriterTest {

    /**
     * The XINI layout.
     */
    private static final FileLayout LAYOUT = XiniExchange.layout();

    /**
     * Writes XINI's index.
     */
    private static final IndexWriter WRITER = new IndexWriter(new ProposalFileWriter(LAYOUT),
            Objects.requireNonNull(LAYOUT.format().index()));

    /**
     * Reads all XINI proposals as index entries.
     *
     * @return the entries, in file order
     */
    @NotNull
    private static List<IndexWriter.Entry> entries() {
        final ProposalFileReader reader = new ProposalFileReader(LAYOUT);
        final List<IndexWriter.Entry> entries = new ArrayList<>();
        for (final Map.Entry<String, byte[]> file : XiniExchange.proposals().entrySet()) {
            final ReadResult.Read read = (ReadResult.Read) reader.read(file.getKey(), file.getValue());
            entries.add(new IndexWriter.Entry(read.number(), read.state(), read.content()));
        }
        return entries;
    }

    @Test
    @DisplayName("the table written from the XINI proposals leaves XINI's README byte for byte as it is")
    void xiniReadmeUnchanged() {
        final String readme = new String(XiniExchange.file("README.md"), StandardCharsets.UTF_8);
        final List<IndexWriter.Entry> entries = entries();
        Collections.reverse(entries);
        assertThat(WRITER.merge(readme, "XINI", WRITER.table(entries))).isEqualTo(readme);
    }

    @Test
    @DisplayName("a changed state shows in the merged README, and nothing outside the table moves")
    void changedRowReplaced() {
        final String readme = new String(XiniExchange.file("README.md"), StandardCharsets.UTF_8);
        final List<IndexWriter.Entry> entries = new ArrayList<>(entries());
        final IndexWriter.Entry first = entries.getFirst();
        entries.set(0, new IndexWriter.Entry(first.number(), "implemented", first.content()));
        final String merged = WRITER.merge(readme, "XINI", WRITER.table(entries));
        assertThat(merged).contains("| Standard library | Bonsai | Implemented | 0.2.0 |");
        assertThat(merged.substring(0, merged.indexOf(WRITER.headerLine())))
                .isEqualTo(readme.substring(0, readme.indexOf(WRITER.headerLine())));
        assertThat(merged.lines().count()).isEqualTo(readme.lines().count());
    }

    @Test
    @DisplayName("without a README the index is a new file, and a README without the table gets it appended")
    void newAndAppended() {
        final ProposalContent content = new ProposalContent("Only", "kanji", Map.of(), Map.of(), null);
        final String table = WRITER.table(List.of(new IndexWriter.Entry(3, "draft", content)));
        assertThat(table).isEqualTo("""
                | XIP | Title | Project | Status | Target |
                |---|---|---|---|---|
                | [0003](XIP-0003-only.md) | Only | Kanji | Draft | unscheduled |
                """);
        assertThat(WRITER.merge(null, "XINI", table)).isEqualTo("# XINI\n\n## Index\n\n" + table);
        assertThat(WRITER.merge("# Notes", "XINI", table)).isEqualTo("# Notes\n\n## Index\n\n" + table);
        assertThat(WRITER.merge("", "XINI", table)).isEqualTo("## Index\n\n" + table);
    }

    @Test
    @DisplayName("a table of the person's own right after the index, and a line like the index header without a rule, "
            + "stay as they are")
    void ownTablesKept() {
        final ProposalContent content = new ProposalContent("Only", "kanji", Map.of(), Map.of(), null);
        final String table = WRITER.table(List.of(new IndexWriter.Entry(3, "draft", content)));
        final String own = """
                | Term | Meaning | Since | Owner | Note |
                |---|---|---|---|---|
                | XIP | proposal | 0.1.0 | all | five columns, like the index |
                """;
        final String same = WRITER.headerLine() + "\n|---|---|\n| not | ours |\n";
        final String readme = "# Notes\n\n" + WRITER.headerLine() + "\nwithout a rule\n\n" + same + "\n"
                + WRITER.headerLine() + "\n|---|---|---|---|---|\n| [0001](XIP-0001-old.md) | Old | Kanji | Draft | "
                + "unscheduled |\n" + own + "\nEnd.\n";
        final String merged = WRITER.merge(readme, "XINI", table);
        assertThat(merged).isEqualTo("# Notes\n\n" + WRITER.headerLine() + "\nwithout a rule\n\n" + same + "\n"
                + table + own + "\nEnd.\n");
        assertThat(WRITER.merge(merged, "XINI", table)).isEqualTo(merged);
    }

    @Test
    @DisplayName("a | in a cell is escaped, so the row keeps its columns")
    void pipeEscaped() {
        final ProposalContent content = new ProposalContent("A | B", "kanji", Map.of(), Map.of(), null);
        final String table = WRITER.table(List.of(new IndexWriter.Entry(3, "draft", content)));
        assertThat(table).contains("| A \\| B |");
        final String readme = "# Notes\n\n" + table + "| Own | table |\n";
        assertThat(WRITER.merge(readme, "XINI", table)).isEqualTo(readme);
    }

    @Test
    @DisplayName("a README in CRLF with a byte order mark keeps both when its table is written anew")
    void crlfAndBomKept() {
        final String readme = new String(XiniExchange.file("README.md"), StandardCharsets.UTF_8);
        final byte[] stored = ("\uFEFF" + readme.replace("\n", "\r\n")).getBytes(StandardCharsets.UTF_8);
        final FileText.Decoded decoded = FileText.decode(stored);
        final List<IndexWriter.Entry> entries = entries();
        Collections.reverse(entries);
        assertThat(decoded.encode(WRITER.merge(decoded.text(), "XINI", WRITER.table(entries)))).isEqualTo(stored);
    }
}
