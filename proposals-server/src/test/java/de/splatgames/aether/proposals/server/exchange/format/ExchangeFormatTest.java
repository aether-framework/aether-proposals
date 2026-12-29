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


package de.splatgames.aether.proposals.server.exchange.format;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.exchange.XiniExchange;
import de.splatgames.aether.proposals.server.exchange.markdown.FileLayout;
import de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileReader;
import de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileWriter;
import de.splatgames.aether.proposals.server.exchange.markdown.ReadResult;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks exchange formats: the checks against a template, the derived default and the stored JSON.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExchangeFormatTest {

    /**
     * The XINI template.
     */
    private static final TemplateDefinition TEMPLATE = XiniExchange.template();

    /**
     * Copies the XINI format with other values.
     *
     * @param fileName   the file name pattern
     * @param titleLine  the title line pattern
     * @param header     the header rows
     * @param companions the companions
     * @return the format
     */
    @NotNull
    private static ExchangeFormat with(@NotNull final String fileName,
                                       @NotNull final String titleLine,
                                       @NotNull final List<ValueMapping> header,
                                       @NotNull final List<String> companions) {
        final ExchangeFormat xini = XiniExchange.format();
        return new ExchangeFormat(fileName, titleLine, xini.headerLabels(), header, xini.sectionPrefix(),
                xini.stateNames(), xini.groupNames(), xini.sectionTitles(), xini.index(), companions);
    }

    @Test
    @DisplayName("the XINI format fits the XINI template")
    void xiniFits() {
        assertThat(ExchangeFormatValidator.validate(XiniExchange.format(), TEMPLATE, "XIP")).isEmpty();
    }

    @Test
    @DisplayName("a format that loses a field, the number, the title or the state, or names a bad companion, is "
            + "refused with a reason each")
    void lossyFormatsRefused() {
        final ExchangeFormat xini = XiniExchange.format();
        final List<ValueMapping> withoutAuthor = xini.header().stream().filter(row -> !"author".equals(row.field()))
                .toList();
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), xini.titleLine(), withoutAuthor,
                xini.companions()), TEMPLATE, "XIP")).anyMatch(problem -> problem.contains("author"));
        assertThat(ExchangeFormatValidator.validate(with("{prefix}-{slug}.md", xini.titleLine(), xini.header(),
                xini.companions()), TEMPLATE, "XIP")).anyMatch(problem -> problem.contains("{number}"));
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), "# {prefix}-{number}", xini.header(),
                xini.companions()), TEMPLATE, "XIP")).anyMatch(problem -> problem.contains("{title}"));
        final List<ValueMapping> withoutState = xini.header().stream().filter(row -> row.source()
                != ValueSource.STATE).toList();
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), xini.titleLine(), withoutState,
                xini.companions()), TEMPLATE, "XIP")).isNotEmpty();
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), xini.titleLine(), xini.header(),
                List.of("../secret")), TEMPLATE, "XIP")).anyMatch(problem -> problem.contains("plain file name"));
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), xini.titleLine(), xini.header(),
                List.of("XIP-0001-x.md")), TEMPLATE, "XIP")).anyMatch(problem -> problem.contains("proposal file"));
    }

    @Test
    @DisplayName("an empty text that is also a group's name or a choice of the field is refused, since a file could "
            + "not tell that value from none")
    void emptyTextClashRefused() {
        final ExchangeFormat xini = XiniExchange.format();
        final List<ValueMapping> groupClash = xini.header().stream().map(row -> row.source() == ValueSource.GROUP
                ? new ValueMapping(row.label(), row.source(), null, "Bonsai") : row).toList();
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), xini.titleLine(), groupClash,
                xini.companions()), TEMPLATE, "XIP")).anyMatch(problem -> problem.contains("name of a group"));
        final List<ValueMapping> groupFree = xini.header().stream().map(row -> row.source() == ValueSource.GROUP
                ? new ValueMapping(row.label(), row.source(), null, "none") : row).toList();
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), xini.titleLine(), groupFree,
                xini.companions()), TEMPLATE, "XIP")).isEmpty();

        final List<FieldDefinition> fields = new ArrayList<>(TEMPLATE.fields());
        fields.add(new FieldDefinition("kind", "Kind", FieldType.CHOICE, List.of("feature", "none"), null, ""));
        final TemplateDefinition withChoice = new TemplateDefinition(TEMPLATE.name(), TEMPLATE.states(),
                TEMPLATE.transitions(), fields, TEMPLATE.sections(), TEMPLATE.groups());
        final List<ValueMapping> choiceClash = new ArrayList<>(xini.header());
        choiceClash.add(ValueMapping.field("Kind", "kind", "none"));
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), xini.titleLine(), choiceClash,
                xini.companions()), withChoice, "XIP")).anyMatch(problem -> problem.contains("choice"));
        final List<ValueMapping> choiceFree = new ArrayList<>(xini.header());
        choiceFree.add(ValueMapping.field("Kind", "kind", "unset"));
        assertThat(ExchangeFormatValidator.validate(with(xini.fileName(), xini.titleLine(), choiceFree,
                xini.companions()), withChoice, "XIP")).isEmpty();
    }

    @Test
    @DisplayName("the derived format fits its template, and a proposal written in it reads back unchanged")
    void derivedFormatRoundTrips() {
        final ExchangeFormat derived = ExchangeFormats.derive(TEMPLATE, "XIP");
        assertThat(ExchangeFormatValidator.validate(derived, TEMPLATE, "XIP")).isEmpty();
        final FileLayout layout = new FileLayout(derived, TEMPLATE, "XIP", 4);
        final ProposalContent content = new ProposalContent("Typed | sections", "kanji", Map.of("target", "0.3.0",
                "created", "2026-12-26"), Map.of("summary", "Short.", "design", "```\n## not a heading\n```"), null);
        final String text = new ProposalFileWriter(layout).write(12, "review", content);
        final ReadResult result = new ProposalFileReader(layout).read(layout.fileName(12, content.title()),
                text.getBytes(StandardCharsets.UTF_8));
        assertThat(result).as(result.toString()).isInstanceOfSatisfying(ReadResult.Read.class, read -> {
            assertThat(read.content()).isEqualTo(content);
            assertThat(read.state()).isEqualTo("review");
        });
    }

    @Test
    @DisplayName("a format survives its stored JSON unchanged")
    void codecRoundTrip() {
        final ExchangeFormat xini = XiniExchange.format();
        final String json = ExchangeFormatCodec.write(xini);
        assertThat(ExchangeFormatCodec.read(json, ExchangeFormatCodec.FORMAT.current())).isEqualTo(xini);
        assertThat(ExchangeFormatCodec.write(ExchangeFormatCodec.read(json, 1))).isEqualTo(json);
    }
}
