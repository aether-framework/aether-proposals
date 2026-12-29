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

import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.exchange.format.ValueMapping;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.change.ChangeKind;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks that an import never loses what the server holds and a file cannot show: text that template changes
 * retired, text written in the tool that the file format writes differently, and values that equal a format's empty
 * text. Each test goes the way a person does: export, change one thing in the file, import.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ImportKeepsServerTextTest {

    /**
     * The owner of the project, who imports.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * The file of the tests.
     */
    private static final String XIP6 = "XIP-0006-traits-and-generic-bounds.md";

    /**
     * The database of the test server.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Its transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

    /**
     * Its read snapshots.
     */
    @Autowired
    private ReadSnapshot snapshot;

    /**
     * The services and the project.
     */
    private ExchangeRig x;

    /**
     * Builds a fresh project and imports XIP-0006 into it.
     */
    @BeforeEach
    void project() {
        this.x = new ExchangeRig(this.database, this.transactions, this.snapshot, OWNER);
        this.run(XIP6, new String(XiniExchange.file(XIP6), StandardCharsets.UTF_8));
    }

    /**
     * Imports one file as the owner.
     *
     * @param name the file name
     * @param text the file's text
     * @return the file's report
     */
    @NotNull
    private FileReport run(@NotNull final String name, @NotNull final String text) {
        this.x.clock.advance(Duration.ofMinutes(1));
        final ImportReport report = this.x.exchange.importArchive(OWNER, this.x.project.key(), ExchangeRig.zip(
                Map.of(name, text.getBytes(StandardCharsets.UTF_8))), false, false);
        return report.files().stream().filter(file -> file.name().equals(name)).findFirst().orElseThrow();
    }

    /**
     * Exports the project and returns the text of XIP-0006.
     *
     * @return the file's text
     */
    @NotNull
    private String exported() {
        return new String(ExchangeRig.unzip(this.x.exchange.export(OWNER, this.x.project.key()).bytes()).get(XIP6),
                StandardCharsets.UTF_8);
    }

    /**
     * Returns XIP-0006 as stored.
     *
     * @return the proposal
     */
    @NotNull
    private Proposal proposal() {
        return this.x.rig.proposalRows.find(this.x.project.id(), 6).orElseThrow();
    }

    /**
     * Returns the newest version of XIP-0006.
     *
     * @return the version
     */
    @NotNull
    private Revision head() {
        final Proposal proposal = this.proposal();
        return this.x.rig.revisionRows.find(proposal.id(), proposal.headRevision()).orElseThrow();
    }

    /**
     * Writes text in the tool, as the browser does, and publishes it.
     *
     * @param fields   the field values to set
     * @param sections the section texts to set
     */
    private void writeInTool(@NotNull final Map<String, String> fields, @NotNull final Map<String, String> sections) {
        final Proposal before = this.proposal();
        final Map<String, String> allFields = new TreeMap<>(before.draft().fields());
        allFields.putAll(fields);
        final Map<String, String> allSections = new TreeMap<>(before.draft().sections());
        allSections.putAll(sections);
        final long saved = this.x.rig.proposals.saveDraft(OWNER, this.x.project.key(), 6, new DraftEdit(
                before.draftVersion(), before.draftTemplateVersion(), before.draft().title(), before.draft().group(),
                allFields, allSections)).draftVersion();
        this.x.rig.proposals.publish(OWNER, this.x.project.key(), 6, saved, "Written in the tool");
    }

    /**
     * Exports XIP-0006 and imports the export unchanged, so that the import knows the file came from the server's
     * newest version, as after any earlier round of export and import.
     *
     * @return the exported text
     */
    @NotNull
    private String exportAndSync() {
        final String file = this.exported();
        assertThat(this.run(XIP6, file).outcome()).isEqualTo(FileOutcome.UNCHANGED);
        return file;
    }

    /**
     * Retires the field {@code created} from the template and saves the format without its row.
     */
    private void retireCreated() {
        final TemplateDefinition base = XiniExchange.template();
        final List<FieldDefinition> fields = base.fields().stream().filter(field -> !field.key().equals("created"))
                .toList();
        final TemplateDefinition next = new TemplateDefinition(base.name(), base.states(), base.transitions(),
                fields, base.sections(), base.groups());
        this.x.rig.projects.publishTemplate(OWNER, this.x.project.key(), 1, next, List.of(TemplateChange.retire(
                ChangeKind.RETIRE_FIELD, "created")));
        final ExchangeFormat xini = XiniExchange.format();
        final List<ValueMapping> header = xini.header().stream().filter(row -> !"created".equals(row.field()))
                .toList();
        this.x.exchange.saveFormat(OWNER, this.x.project.key(), new ExchangeFormat(xini.fileName(),
                xini.titleLine(), null, header, null, null, null, null, xini.index(), xini.companions()));
    }

    @Test
    @DisplayName("retired text survives a file that only changes the state: no new version, no refusal")
    void retiredKeptOnStateChange() {
        this.retireCreated();
        final ProposalContent before = this.x.rig.proposals.draft(OWNER, this.x.project.key(), 6).content();
        assertThat(before.retired().fields()).containsEntry("created", "2026-12-17");
        final String file = this.exportAndSync();

        final FileReport report = this.run(XIP6, file.replace("| Status | Draft |", "| Status | Review |"));

        assertThat(report.outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.proposal().state()).isEqualTo("review");
        assertThat(this.proposal().headRevision()).isEqualTo(1);
        assertThat(this.x.rig.proposals.draft(OWNER, this.x.project.key(), 6).content()).isEqualTo(before);
    }

    @Test
    @DisplayName("retired text survives a file that changes the text: the new version keeps it")
    void retiredKeptOnTextChange() {
        this.retireCreated();
        final String file = this.exportAndSync();

        final FileReport report = this.run(XIP6, file.replace("## Security\n", "## Security\n\nOne more.\n"));

        assertThat(report.outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.proposal().headRevision()).isEqualTo(2);
        assertThat(this.head().content().retired().fields()).containsEntry("created", "2026-12-17");
        assertThat(this.head().content().section("security")).startsWith("One more.\n\n");
    }

    @Test
    @DisplayName("text written in the tool, with a section-level heading, CRLF and an open code block, survives "
            + "a file that only changes the state")
    void toolTextKeptOnStateChange() {
        final String summary = "Intro.\r\n\r\n## Sub\r\n\r\nBody.\r\n";
        final String security = "\n\n```java\nint x;";
        this.writeInTool(Map.of(), Map.of("summary", summary, "security", security));
        final ProposalContent written = this.head().content();
        final String file = this.exportAndSync();
        assertThat(file).contains("\n\\## Sub\n");

        final FileReport report = this.run(XIP6, file.replace("| Status | Draft |", "| Status | Review |"));

        assertThat(report.outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.proposal().state()).isEqualTo("review");
        assertThat(this.proposal().headRevision()).isEqualTo(2);
        assertThat(this.head().content()).isEqualTo(written);
        assertThat(this.head().content().section("summary")).isEqualTo(summary);
        assertThat(this.head().content().section("security")).isEqualTo(security);
    }

    @Test
    @DisplayName("text written in the tool survives a file that edits another section; only that section changes, "
            + "and the report says which")
    void toolTextKeptOnOtherEdit() {
        final String summary = "Intro.\r\n\r\n## Sub\r\n\r\nBody.\r\n";
        this.writeInTool(Map.of(), Map.of("summary", summary));
        final String file = this.exportAndSync();

        final FileReport report = this.run(XIP6, file.replace("## Security\n", "## Security\n\nOne more.\n"));

        assertThat(report.outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(report.notes()).anySatisfy(note -> assertThat(note).contains("Security"));
        assertThat(report.notes()).noneSatisfy(note -> assertThat(note).contains("Summary"));
        assertThat(this.head().content().section("summary")).isEqualTo(summary);
        assertThat(this.head().content().section("security")).startsWith("One more.\n\n");
    }

    @Test
    @DisplayName("a value that equals the format's empty text, set in the tool, survives an export and an edit of "
            + "another part, and the export warns about it")
    void emptyTextValueKept() {
        this.writeInTool(Map.of("language-level", "none"), Map.of());
        assertThat(this.head().content().field("language-level")).isEqualTo("none");
        assertThat(this.x.exchange.export(OWNER, this.x.project.key()).warnings())
                .anySatisfy(warning -> assertThat(warning).contains("XIP-0006").contains("Language level"));
        final String file = this.exportAndSync();

        final FileReport report = this.run(XIP6, file.replace("## Summary\n\n", "## Summary\n\nEdited. "));

        assertThat(report.outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.head().content().field("language-level")).isEqualTo("none");
        assertThat(this.head().content().section("summary")).startsWith("Edited. ");
    }

    @Test
    @DisplayName("a text change while the state takes only amendments needs a message, which the version keeps")
    void amendmentNeedsMessage() {
        this.run(XIP6, this.exported().replace("| Status | Draft |", "| Status | Accepted |"));
        assertThat(this.proposal().state()).isEqualTo("accepted");
        final String edited = this.exported().replace("## Security\n", "## Security\n\nAmended.\n");
        this.x.clock.advance(Duration.ofMinutes(1));
        final byte[] archive = ExchangeRig.zip(Map.of(XIP6, edited.getBytes(StandardCharsets.UTF_8)));
        final List<Long> before = this.x.footprint();

        try {
            this.x.exchange.importArchive(OWNER, this.x.project.key(), archive, false, false);
            throw new AssertionError("expected a refusal");
        } catch (final ApiException refused) {
            assertThat(refused.type()).isEqualTo(ProblemType.IMPORT_REFUSED);
            final ImportReport report = (ImportReport) refused.properties().get("report");
            assertThat(report.files().getFirst().reason()).contains("amend");
        }
        assertThat(this.x.footprint()).isEqualTo(before);

        final ImportReport report = this.x.exchange.importArchive(OWNER, this.x.project.key(), archive, false, false,
                "Clarify the security section");

        assertThat(report.files().getFirst().outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.head().message()).isEqualTo("Clarify the security section (" + ExchangeService.IMPORTED_FROM
                + XIP6 + ")");
    }
}
