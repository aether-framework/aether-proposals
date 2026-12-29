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
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks reading and writing proposal files: every real XINI file reads and writes back byte for byte, and every
 * kind of broken file is refused with a line and a reason.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProposalFileReaderTest {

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
     * The name of the file most edge cases start from.
     */
    private static final String XIP6 = "XIP-0006-traits-and-generic-bounds.md";

    /**
     * Reads a file that must be accepted.
     *
     * @param name  the file name
     * @param bytes the bytes
     * @return the proposal
     */
    @NotNull
    static ReadResult.Read accepted(@NotNull final String name, @NotNull final byte[] bytes) {
        final ReadResult result = READER.read(name, bytes);
        assertThat(result).as(result.toString()).isInstanceOf(ReadResult.Read.class);
        return (ReadResult.Read) result;
    }

    /**
     * Reads a file that must be refused.
     *
     * @param name the file name
     * @param text the text
     * @return the refusal
     */
    @NotNull
    static ReadResult.Refused refused(@NotNull final String name, @NotNull final String text) {
        final ReadResult result = READER.read(name, text.getBytes(StandardCharsets.UTF_8));
        assertThat(result).as(result.toString()).isInstanceOf(ReadResult.Refused.class);
        return (ReadResult.Refused) result;
    }

    /**
     * Returns the text of XIP-0006.
     *
     * @return the text
     */
    @NotNull
    private static String xip6() {
        return new String(XiniExchange.file(XIP6), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("every real XINI proposal reads and writes back byte for byte")
    void everyXiniFileRoundTrips() {
        final Map<String, byte[]> files = XiniExchange.proposals();
        assertThat(files).hasSize(XiniExchange.PROPOSALS);
        files.forEach((name, bytes) -> {
            final ReadResult.Read read = accepted(name, bytes);
            assertThat(read.notes()).isEmpty();
            assertThat(WRITER.write(read.number(), read.state(), read.content()).getBytes(StandardCharsets.UTF_8))
                    .as(name).isEqualTo(bytes);
            assertThat(LAYOUT.fileName(read.number(), read.content().title())).isEqualTo(name);
        });
    }

    @Test
    @DisplayName("header values map to fields, the status to the state, the project to the group, and empty "
            + "markers to empty fields")
    void headerMapsToFields() {
        final ReadResult.Read read = accepted(XIP6, XiniExchange.file(XIP6));
        final ProposalContent content = read.content();
        assertThat(read.number()).isEqualTo(6);
        assertThat(read.state()).isEqualTo("draft");
        assertThat(content.title()).isEqualTo("Traits and generic bounds");
        assertThat(content.group()).isEqualTo("origami");
        assertThat(content.field("author")).isEqualTo("Erik Pförtner");
        assertThat(content.field("target")).isEqualTo("0.3.0");
        assertThat(content.field("language-level")).isEqualTo("`#xini 1.1`");
        assertThat(content.field("created")).isEqualTo("2026-12-17");
        assertThat(content.field("issues")).isEmpty();
        assertThat(content.sections()).hasSize(10);
    }

    @Test
    @DisplayName("a link defined in Prior art and used in Alternatives stays in both sections as written")
    void crossSectionLinksStay() {
        final ProposalContent content = accepted(XIP6, XiniExchange.file(XIP6)).content();
        assertThat(content.section("prior-art")).contains("[extensions]:");
        assertThat(content.section("alternatives")).contains("[extensions]");
    }

    @Test
    @DisplayName("an accepted proposal with long lines and tables keeps them")
    void longLinesAndTablesStay() {
        final String name = "XIP-0005-documentation-comments.md";
        final byte[] bytes = XiniExchange.file(name);
        final ReadResult.Read read = accepted(name, bytes);
        assertThat(read.state()).isEqualTo("accepted");
        final String text = new String(bytes, StandardCharsets.UTF_8);
        assertThat(text.lines().anyMatch(line -> line.length() > 120)).isTrue();
        assertThat(String.join("\n", read.content().sections().values())).contains("|---|");
    }

    @Test
    @DisplayName("a section heading inside a code fence is text, not a section")
    void headingInFenceIsText() {
        final String text = xip6().replace("## Motivation\n", "## Motivation\n\n```\n## Design\n```\n");
        final ReadResult.Read read = accepted(XIP6, text.getBytes(StandardCharsets.UTF_8));
        assertThat(read.content().section("motivation")).startsWith("```\n## Design\n```\n");
    }

    @Test
    @DisplayName("an unclosed code fence is refused with its line")
    void unclosedFenceRefused() {
        final String text = xip6().replace("## Open questions\n", "## Open questions\n\n~~~\n");
        final ReadResult.Refused refused = refused(XIP6, text);
        assertThat(refused.reason()).contains("never closed");
        assertThat(refused.line()).isPositive();
    }

    @Test
    @DisplayName("CRLF line endings and a byte order mark are taken with a note; the text is the same")
    void crlfAndBomNoted() {
        final String text = xip6();
        final byte[] crlf = ("\uFEFF" + text.replace("\n", "\r\n")).getBytes(StandardCharsets.UTF_8);
        final ReadResult.Read read = accepted(XIP6, crlf);
        assertThat(read.text()).isEqualTo(text);
        assertThat(read.notes()).singleElement().asString().contains("byte order mark");
        assertThat(read.content().section("summary")).contains("\r\n").doesNotContain("\r\r");
        assertThat(WRITER.write(read.number(), read.state(), read.content()))
                .isEqualTo(text.replace("\n", "\r\n"));
    }

    @Test
    @DisplayName("a file in CRLF whose sections break no line is read as LF and noted")
    void crlfWithoutBreaksNoted() {
        final ReadResult.Read read = accepted(XIP6, XiniExchange.file(XIP6));
        final Map<String, String> sections = new TreeMap<>();
        read.content().sections().forEach((key, value) -> sections.put(key, "One line."));
        final ProposalContent flat = new ProposalContent(read.content().title(), read.content().group(),
                read.content().fields(), sections, null);
        final String written = WRITER.write(6, "draft", flat);
        final ReadResult.Read back = accepted(XIP6, written.replace("\n", "\r\n")
                .getBytes(StandardCharsets.UTF_8));
        assertThat(back.content()).isEqualTo(flat);
        assertThat(back.notes()).singleElement().asString().contains("CRLF");
    }

    @Test
    @DisplayName("a lone carriage return, invalid UTF-8 and NUL are refused")
    void brokenBytesRefused() {
        refused(XIP6, xip6().replaceFirst("\n", "\r"));
        refused(XIP6, xip6().replace("Traits and generic bounds\n", "Traits\u0000\n"));
        final byte[] invalid = XiniExchange.file(XIP6);
        invalid[invalid.length - 3] = (byte) 0xC3;
        assertThat(READER.read(XIP6, invalid)).isInstanceOf(ReadResult.Refused.class);
    }

    @Test
    @DisplayName("a missing final line feed and trailing blank lines are refused")
    void trailingNewlinesExact() {
        final String text = xip6();
        assertThat(refused(XIP6, text.substring(0, text.length() - 1)).reason()).contains("line feed");
        assertThat(refused(XIP6, text + "\n").reason()).contains("blank lines");
    }

    @Test
    @DisplayName("a file name that does not fit the title or the number is refused")
    void fileNameMustFit() {
        assertThat(refused("XIP-0006-traits.md", xip6()).reason()).contains(XIP6);
        assertThat(refused("XIP-0007-traits-and-generic-bounds.md", xip6()).reason()).contains("0006");
        assertThat(refused("notes.md", xip6()).reason()).contains("file name");
    }

    @Test
    @DisplayName("an unknown status or project and a header row out of order are refused")
    void headerRefusals() {
        assertThat(refused(XIP6, xip6().replace("| Status | Draft |", "| Status | Done |")).reason())
                .contains("not a state");
        assertThat(refused(XIP6, xip6().replace("| Project | Origami |", "| Project | Moon |")).reason())
                .contains("not a group");
        assertThat(refused(XIP6, xip6().replace("| Author | Erik Pförtner |\n| Status | Draft |",
                "| Status | Draft |\n| Author | Erik Pförtner |")).line()).isEqualTo(8);
        assertThat(refused(XIP6, xip6().replace("| Created | 2026-12-17 |", "| Created | yesterday |")).reason())
                .contains("date");
    }

    @Test
    @DisplayName("a missing, repeated, unknown or misplaced section is refused")
    void sectionRefusals() {
        final String text = xip6();
        assertThat(refused(XIP6, text.replace("## Security\n", "## Safety\n")).reason()).contains("not a section");
        assertThat(refused(XIP6, text.replace("## Security\n", "### Security\n")).reason()).contains("missing");
        final int design = text.indexOf("## Design\n");
        final int versioning = text.indexOf("## Versioning\n");
        final String swapped = text.substring(0, design) + text.substring(versioning, text.indexOf("## Compat"))
                + text.substring(design, versioning) + text.substring(text.indexOf("## Compat"));
        assertThat(refused(XIP6, swapped).reason()).contains("missing");
    }

    @Test
    @DisplayName("a missing blank line under a heading and a padded header cell are refused with the line where the "
            + "file differs")
    void extraBlankLineRefused() {
        final ReadResult.Refused refused = refused(XIP6, xip6().replace("\n## Motivation\n\n", "\n## Motivation\n"));
        assertThat(refused.reason()).contains("byte for byte");
        assertThat(refused.line()).isPositive();
        final ReadResult.Refused header = refused(XIP6, xip6().replace("| Status | Draft |",
                "| Status  | Draft |"));
        assertThat(header.line()).isEqualTo(9);
    }

    @Test
    @DisplayName("blank lines at the edges of a section are part of its text and read back")
    void edgeBlankLinesKept() {
        final ReadResult.Read read = accepted(XIP6, XiniExchange.file(XIP6));
        final Map<String, String> sections = new TreeMap<>(read.content().sections());
        sections.put("security", "\n\nPadded.\n\n");
        final ProposalContent padded = new ProposalContent(read.content().title(), read.content().group(),
                read.content().fields(), sections, null);
        final String written = WRITER.write(6, "draft", padded);
        assertThat(accepted(XIP6, written.getBytes(StandardCharsets.UTF_8)).content()).isEqualTo(padded);
    }

    @Test
    @DisplayName("an empty section is written as its heading alone and reads back empty")
    void emptySectionRoundTrips() {
        final ReadResult.Read read = accepted(XIP6, XiniExchange.file(XIP6));
        final Map<String, String> sections = new TreeMap<>(read.content().sections());
        sections.remove("security");
        final ProposalContent emptied = new ProposalContent(read.content().title(), read.content().group(),
                read.content().fields(), sections, null);
        final String written = WRITER.write(6, "draft", emptied);
        assertThat(written).contains("## Security\n\n## Conformance");
        final ReadResult.Read back = accepted(XIP6, written.getBytes(StandardCharsets.UTF_8));
        assertThat(back.content()).isEqualTo(emptied);
    }

    @Test
    @DisplayName("a section text with a heading of the section level is written escaped, so it reads back as one "
            + "section with its text unchanged")
    void sectionLevelHeadingIsEscaped() {
        final ReadResult.Read read = accepted(XIP6, XiniExchange.file(XIP6));
        final Map<String, String> sections = new TreeMap<>(read.content().sections());
        sections.put("security", "## Inner\n\nText");
        final String written = WRITER.write(6, "draft", new ProposalContent(read.content().title(),
                read.content().group(), read.content().fields(), sections, null));
        final ReadResult.Read back = accepted(XIP6, written.getBytes(StandardCharsets.UTF_8));
        assertThat(written).contains("\n\\## Inner\n");
        assertThat(back.content().section("security")).isEqualTo("## Inner\n\nText");
        sections.put("security", "\\## Already escaped\n\n```\n## In a fence\n```");
        final ProposalContent tricky = new ProposalContent(read.content().title(), read.content().group(),
                read.content().fields(), sections, null);
        final String again = WRITER.write(6, "draft", tricky);
        assertThat(accepted(XIP6, again.getBytes(StandardCharsets.UTF_8)).content()).isEqualTo(tricky);
    }
}
