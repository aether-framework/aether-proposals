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

import de.splatgames.aether.proposals.server.exchange.archive.ArchiveLimits;
import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileReader;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.BodyLimitFilter;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.workflow.StateMove;
import de.splatgames.aether.proposals.server.proposal.workflow.StateMoveListener;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks the import against proposals that already exist: idempotence, new versions and states from changed files,
 * files older than their proposal, conflicts, refused files and the permission check under the lock. Each test
 * shows what was written, and that a refused import wrote nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ImportTest {

    /**
     * The owner of the project, who imports.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * Someone who takes a position.
     */
    private static final Actor MEMBER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * The first file of the tests.
     */
    private static final String XIP6 = "XIP-0006-traits-and-generic-bounds.md";

    /**
     * The second file of the tests.
     */
    private static final String XIP7 = "XIP-0007-mutating-methods.md";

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
     * The permissions; they can take an action away after a number of checks.
     */
    private Revoking permissions;

    /**
     * The services and the project.
     */
    private ExchangeRig x;

    /**
     * Builds a fresh project.
     */
    @BeforeEach
    void project() {
        this.permissions = new Revoking();
        this.x = new ExchangeRig(this.database, this.transactions, this.snapshot, OWNER, this.permissions);
    }

    /**
     * Returns the text of a copied XINI file.
     *
     * @param name the file name
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final String name) {
        return new String(XiniExchange.file(name), StandardCharsets.UTF_8);
    }

    /**
     * Zips files given as text.
     *
     * @param files alternating names and texts
     * @return the archive
     */
    @NotNull
    private static byte[] zip(@NotNull final String... files) {
        final Map<String, byte[]> map = new TreeMap<>();
        for (int index = 0; index < files.length; index += 2) {
            map.put(files[index], files[index + 1].getBytes(StandardCharsets.UTF_8));
        }
        return ExchangeRig.zip(map);
    }

    /**
     * Imports an archive as the owner.
     *
     * @param archive       the archive
     * @param skipConflicts whether to skip conflicts
     * @return the report
     */
    @NotNull
    private ImportReport run(@NotNull final byte[] archive, final boolean skipConflicts) {
        this.x.clock.advance(Duration.ofMinutes(1));
        return this.x.exchange.importArchive(OWNER, this.x.project.key(), archive, false, skipConflicts);
    }

    /**
     * Imports an archive that must be refused.
     *
     * @param archive the archive
     * @return the refusal
     */
    @NotNull
    private ApiException refused(@NotNull final byte[] archive) {
        final List<Long> before = this.x.footprint();
        try {
            this.run(archive, false);
        } catch (final ApiException refused) {
            assertThat(this.x.footprint()).as("a refused import writes nothing").isEqualTo(before);
            return refused;
        }
        throw new AssertionError("expected a refusal");
    }

    /**
     * Returns the outcome of one file in a report.
     *
     * @param report the report
     * @param name   the file name
     * @return its entry
     */
    @NotNull
    private static FileReport file(@NotNull final ImportReport report, @NotNull final String name) {
        return report.files().stream().filter(file -> file.name().equals(name)).findFirst().orElseThrow();
    }

    /**
     * Returns the report a refusal carries.
     *
     * @param refused the refusal
     * @return the report
     */
    @NotNull
    private static ImportReport report(@NotNull final ApiException refused) {
        return (ImportReport) refused.properties().get("report");
    }

    /**
     * Returns a stored proposal.
     *
     * @param number its number
     * @return the proposal
     */
    @NotNull
    private Proposal proposal(final int number) {
        return this.x.rig.proposalRows.find(this.x.project.id(), number).orElseThrow();
    }

    @Test
    @DisplayName("a second import of the same files writes nothing, not even a sync time")
    void idempotent() {
        final byte[] archive = zip(XIP6, text(XIP6), XIP7, text(XIP7));
        assertThat(this.run(archive, false).count(FileOutcome.CREATED)).isEqualTo(2);
        final List<Long> before = this.x.footprint();

        final ImportReport again = this.run(archive, false);

        assertThat(again.files()).extracting(FileReport::outcome).containsOnly(FileOutcome.UNCHANGED);
        assertThat(this.x.footprint()).isEqualTo(before);
        assertThat(this.x.footprint().get(6)).isEqualTo(8);
    }

    @Test
    @DisplayName("an import that sets states tells the state listeners once, with the project and its template, "
            + "and a refused or dry import tells nobody")
    void importSettlesStates() {
        final List<String> settled = new ArrayList<>();
        this.x.rig.stateListeners.add(new Recorder(settled));
        this.x.exchange.importArchive(OWNER, this.x.project.key(), zip(XIP6, text(XIP6)), true, false);
        assertThat(settled).as("a dry run sets nothing").isEmpty();
        this.run(zip(XIP6, text(XIP6).replace("| Status | Draft |", "| Status | Review |")), false);
        assertThat(settled).containsExactly(this.x.project.key() + " " + XiniExchange.template().name());
    }

    @Test
    @DisplayName("a changed file makes a new version with an honest message and moves the state through an "
            + "imported trail entry that records the held objection")
    void changedFileRevises() {
        this.run(zip(XIP6, text(XIP6)), false);
        this.x.rig.positions.set(MEMBER, this.x.project.key(), 6, 1, Stance.OBJECTION);
        final String changed = text(XIP6).replace("| Status | Draft |", "| Status | Review |")
                .replace("## Open questions\n", "## Open questions\n\nOne more question.\n");

        final ImportReport report = this.run(zip(XIP6, changed), false);

        assertThat(file(report, XIP6).outcome()).isEqualTo(FileOutcome.REVISED);
        final Proposal proposal = this.proposal(6);
        assertThat(proposal.state()).isEqualTo("review");
        assertThat(proposal.headRevision()).isEqualTo(2);
        final List<Revision> revisions = this.x.rig.revisionRows.list(proposal.id());
        assertThat(revisions).hasSize(2);
        assertThat(revisions.getLast().message()).isEqualTo("import:" + XIP6);
        assertThat(revisions.getLast().content().section("open-questions")).startsWith("One more question.\n\n1.");
        assertThat(proposal.draft()).isEqualTo(revisions.getLast().content());
        final List<TrailEntry> trail = this.x.rig.trailRows.list(proposal.id());
        assertThat(trail).extracting(TrailEntry::kind).containsExactly(TrailKind.CREATED, TrailKind.IMPORTED);
        final TrailEntry moved = trail.getLast();
        assertThat(moved.from()).isEqualTo("draft");
        assertThat(moved.to()).isEqualTo("review");
        assertThat(moved.revision()).isEqualTo(2);
        assertThat(moved.reason()).isEqualTo("import:" + XIP6);
        assertThat(moved.openPositions()).singleElement().satisfies(held -> {
            assertThat(held.person()).isEqualTo(MEMBER.person());
            assertThat(held.revision()).isEqualTo(1);
        });
        final byte[] exported = ExchangeRig.unzip(this.x.exchange.export(OWNER, this.x.project.key()).bytes())
                .get(XIP6);
        assertThat(new String(exported, StandardCharsets.UTF_8)).isEqualTo(changed);
    }

    /**
     * Saves a new summary into the draft of XIP-0006 as the owner.
     *
     * @param summary the summary
     * @return the new draft save count
     */
    private long editSummary(@NotNull final String summary) {
        final Proposal before = this.proposal(6);
        final Map<String, String> sections = new TreeMap<>(before.draft().sections());
        sections.put("summary", summary);
        return this.x.rig.proposals.saveDraft(OWNER, this.x.project.key(), 6, new DraftEdit(before.draftVersion(),
                1, before.draft().title(), before.draft().group(), before.draft().fields(), sections))
                .draftVersion();
    }

    @Test
    @DisplayName("a file unchanged since the last import of a proposal published anew since is kept as the older "
            + "side")
    void olderFileKept() {
        final byte[] archive = zip(XIP6, text(XIP6));
        this.run(archive, false);
        final long saved = this.editSummary("New.");
        this.x.rig.proposals.publish(OWNER, this.x.project.key(), 6, saved, "Shorter summary");
        final List<Long> footprint = this.x.footprint();

        final ImportReport report = this.run(archive, false);

        assertThat(file(report, XIP6).outcome()).isEqualTo(FileOutcome.KEPT);
        assertThat(file(report, XIP6).reason()).contains("Export");
        assertThat(this.x.footprint()).isEqualTo(footprint);
        assertThat(this.proposal(6).headRevision()).isEqualTo(2);
    }

    @Test
    @DisplayName("draft changes that are not published are never overwritten: the published text still matches, "
            + "a later changed file is a conflict, and the draft stays")
    void unpublishedDraftKept() {
        this.run(zip(XIP6, text(XIP6)), false);
        this.editSummary("Unpublished.");

        assertThat(file(this.run(zip(XIP6, text(XIP6)), false), XIP6).outcome()).isEqualTo(FileOutcome.UNCHANGED);
        final ApiException refused = this.refused(zip(XIP6, text(XIP6).replace("## Security\n",
                "## Security\n\nFile side.\n")));

        assertThat(file(report(refused), XIP6).reason()).contains("not published");
        assertThat(this.proposal(6).draft().section("summary")).isEqualTo("Unpublished.");
        assertThat(this.proposal(6).headRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("a proposal changed in the file and on the server is a conflict: nothing is written, and with "
            + "skipConflicts only the other files are")
    void conflictRefusedThenSkipped() {
        this.run(zip(XIP6, text(XIP6)), false);
        this.editSummary("Server side.");
        final byte[] archive = zip(XIP6, text(XIP6).replace("## Security\n", "## Security\n\nFile side.\n"), XIP7,
                text(XIP7));

        final ApiException refused = this.refused(archive);

        assertThat(refused.type()).isEqualTo(ProblemType.IMPORT_CONFLICT);
        assertThat(refused.status().value()).isEqualTo(409);
        assertThat(file(report(refused), XIP6).outcome()).isEqualTo(FileOutcome.CONFLICT);
        assertThat(file(report(refused), XIP7).outcome()).isEqualTo(FileOutcome.CREATED);
        assertThat(report(refused).applied()).isFalse();

        final ImportReport skipped = this.run(archive, true);

        assertThat(skipped.applied()).isTrue();
        assertThat(file(skipped, XIP6).outcome()).isEqualTo(FileOutcome.CONFLICT);
        assertThat(this.proposal(6).draft().section("summary")).isEqualTo("Server side.");
        assertThat(this.proposal(6).headRevision()).isEqualTo(1);
        assertThat(this.proposal(7).headRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("a proposal written in the tool takes its handed-out file back edited at once; a file it never "
            + "handed out is a conflict that shows the difference")
    void neverImported() {
        this.x.rig.proposals.create(OWNER, this.x.project.key(), "Written here", "kanji");
        final String name = "XIP-0001-written-here.md";
        final String unseen = new String(ExchangeRig.unzip(this.x.exchange.export(OWNER, this.x.project.key(), null,
                false).bytes()).get(name), StandardCharsets.UTF_8);

        final ApiException refused = this.refused(zip(name, unseen.replace("| Target | unscheduled |",
                "| Target | 0.9.0 |")));
        assertThat(file(report(refused), name).reason()).contains("never exported from or imported into");
        assertThat(file(report(refused), name).takeable()).isTrue();
        assertThat(file(report(refused), name).differences()).singleElement().satisfies(difference -> {
            assertThat(difference.part()).isEqualTo("Target");
            assertThat(difference.file()).isEqualTo("0.9.0");
        });

        final String exported = new String(ExchangeRig.unzip(this.x.exchange.export(OWNER, this.x.project.key())
                .bytes()).get(name), StandardCharsets.UTF_8);
        assertThat(exported).isEqualTo(unseen);
        final ImportReport changed = this.run(zip(name, exported.replace("| Target | unscheduled |",
                "| Target | 0.9.0 |")), false);
        assertThat(file(changed, name).outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.proposal(1).headRevision()).as("the draft never published stays as version 1")
                .isEqualTo(2);
        assertThat(this.x.rig.revisionRows.find(this.proposal(1).id(), 1).orElseThrow().message())
                .startsWith(ExchangeService.DRAFT_BEFORE);
        assertThat(this.x.footprint().get(3)).isEqualTo(1);
    }

    @Test
    @DisplayName("one malformed file refuses the whole import with a reason per file, and nothing is half imported")
    void malformedRefusesAll() {
        final String broken = text(XIP7).replace("| Status | Draft |", "| Status | Done |");

        final ApiException refused = this.refused(zip(XIP6, text(XIP6), XIP7, broken, "README.md", "# R\n"));

        assertThat(refused.type()).isEqualTo(ProblemType.IMPORT_REFUSED);
        assertThat(refused.status().value()).isEqualTo(422);
        final FileReport bad = file(report(refused), XIP7);
        assertThat(bad.outcome()).isEqualTo(FileOutcome.REFUSED);
        assertThat(bad.reason()).contains("Done");
        assertThat(bad.line()).isEqualTo(9);
        assertThat(file(report(refused), XIP6).outcome()).isEqualTo(FileOutcome.CREATED);
        assertThat(this.x.rig.proposalRows.find(this.x.project.id(), 6)).isEmpty();
    }

    @Test
    @DisplayName("two files with one number are both refused; other files are ignored with a reason")
    void duplicatesRefusedOthersIgnored() {
        final String renamed = text(XIP6).replace("Traits and generic bounds", "Traits");
        final ApiException refused = this.refused(zip(XIP6, text(XIP6), "XIP-0006-traits.md", renamed,
                "notes.txt", "x", "research/XIP-0006-traits.md", "y"));
        final ImportReport report = report(refused);
        assertThat(file(report, XIP6).reason()).contains("same number");
        assertThat(file(report, "XIP-0006-traits.md").outcome()).isEqualTo(FileOutcome.REFUSED);
        assertThat(file(report, "notes.txt").outcome()).isEqualTo(FileOutcome.IGNORED);
        assertThat(file(report, "research/XIP-0006-traits.md").reason()).contains("folders");
    }

    @Test
    @DisplayName("the text of a proposal in a frozen state is not changed by an import")
    void frozenTextRefused() {
        this.run(zip(XIP6, text(XIP6)), false);
        final String rejected = text(XIP6).replace("| Status | Draft |", "| Status | Rejected |");
        this.run(zip(XIP6, rejected), false);
        assertThat(this.proposal(6).state()).isEqualTo("rejected");

        final ApiException refused = this.refused(zip(XIP6, rejected.replace("## Security\n",
                "## Security\n\nLate.\n")));

        assertThat(file(report(refused), XIP6).reason()).contains("Rejected");
    }

    @Test
    @DisplayName("a dry run reports what an import would do and writes nothing, even with refused files")
    void dryRun() {
        final List<Long> before = this.x.footprint();
        final ImportReport report = this.x.exchange.importArchive(OWNER, this.x.project.key(), zip(XIP6, text(XIP6),
                "XIP-0009-x.md", "broken", "TEMPLATE.md", text("TEMPLATE.md")), true, false);
        assertThat(report.applied()).isFalse();
        assertThat(file(report, XIP6).outcome()).isEqualTo(FileOutcome.CREATED);
        assertThat(file(report, "XIP-0009-x.md").outcome()).isEqualTo(FileOutcome.REFUSED);
        assertThat(file(report, "TEMPLATE.md").outcome()).isEqualTo(FileOutcome.STORED);
        assertThat(this.x.footprint()).isEqualTo(before);
    }

    @Test
    @DisplayName("an archive that is not read answers 400 or 413 before anything is looked at")
    void archiveRefused() {
        assertThat(this.refused("no zip".getBytes(StandardCharsets.UTF_8)).type())
                .isEqualTo(ProblemType.ARCHIVE_INVALID);
        assertThat(this.refused(zip("../x.md", "x")).status().value()).isEqualTo(400);
        final ApiException large = this.refused(ExchangeRig.zip(Map.of(XIP6,
                new byte[ArchiveLimits.IMPORT.entryBytes() + 1])));
        assertThat(large.status().value()).isEqualTo(413);
        assertThat(large.type()).isEqualTo(ProblemType.ARCHIVE_INVALID);
        final Map<String, byte[]> many = new TreeMap<>();
        for (int index = 0; index <= ArchiveLimits.IMPORT.entries(); index++) {
            many.put("note-" + index + ".txt", new byte[0]);
        }
        assertThat(this.refused(ExchangeRig.zip(many)).status().value()).isEqualTo(413);
    }

    @Test
    @DisplayName("the right to import is checked before the archive is read, and a refused file outranks a "
            + "conflict")
    void refusalOrder() {
        this.permissions.revokeAfter(ProposalAction.CONFIGURE, 0);
        assertThat(this.refused("no zip".getBytes(StandardCharsets.UTF_8)).status().value()).isEqualTo(403);
        this.permissions.revokeAfter(ProposalAction.CONFIGURE, Integer.MAX_VALUE);

        this.run(zip(XIP6, text(XIP6)), false);
        this.editSummary("Server side.");
        final String conflicting = text(XIP6).replace("## Security\n", "## Security\n\nIn the file.\n");
        final String broken = text(XIP7).replace("| Status | Draft |", "| Status | Done |");

        final ApiException refused = this.refused(zip(XIP6, conflicting, XIP7, broken));

        assertThat(refused.status().value()).isEqualTo(422);
        assertThat(refused.type()).isEqualTo(ProblemType.IMPORT_REFUSED);
        assertThat(file(report(refused), XIP7).outcome()).isEqualTo(FileOutcome.REFUSED);
    }

    @Test
    @DisplayName("a name that starts like a proposal file but does not fit the pattern is ignored, a number above "
            + "the limit is refused, and an archive with no proposal file at all is refused")
    void namesAndNumbers() {
        final ImportReport report = this.run(zip(XIP6, text(XIP6), "XIP-notes.md", "x", "XIP-0006.txt", "y"),
                false);
        assertThat(file(report, "XIP-notes.md").outcome()).isEqualTo(FileOutcome.IGNORED);
        assertThat(file(report, "XIP-0006.txt").outcome()).isEqualTo(FileOutcome.IGNORED);
        assertThat(file(report, XIP6).outcome()).isEqualTo(FileOutcome.CREATED);

        final String huge = "XIP-1000000-huge.md";
        final ApiException tooHigh = this.refused(zip(huge, "# XIP-1000000: Huge\n"));
        assertThat(file(report(tooHigh), huge).reason()).contains(String.valueOf(ProposalFileReader.MAX_NUMBER));

        final ApiException none = this.refused(zip("notes.txt", "x", "XIP-notes.md", "y"));
        assertThat(none.type()).isEqualTo(ProblemType.IMPORT_REFUSED);
        assertThat(none.getMessage()).contains("No file").contains("XIP-0007-example.md");
    }

    @Test
    @DisplayName("files a Mac adds to a zipped folder are left out, so the folder is still taken apart; an archive "
            + "of nothing else is refused")
    void macFilesLeftOut() {
        final ImportReport report = this.run(ExchangeRig.zip(Map.of("proposals/" + XIP6, XiniExchange.file(XIP6),
                "__MACOSX/proposals/._" + XIP6, new byte[] {0, 5, 22, 7}, "proposals/.DS_Store", new byte[] {1})),
                false);
        assertThat(report.files()).singleElement().satisfies(entry -> {
            assertThat(entry.name()).isEqualTo(XIP6);
            assertThat(entry.outcome()).isEqualTo(FileOutcome.CREATED);
        });

        final ApiException only = this.refused(ExchangeRig.zip(Map.of("__MACOSX/._" + XIP7, new byte[] {0},
                "notes.txt", new byte[] {1})));
        assertThat(only.type()).isEqualTo(ProblemType.IMPORT_REFUSED);
    }

    @Test
    @DisplayName("the right to import is checked again under the project's lock, and a revoked import writes "
            + "nothing")
    void permissionCheckedAgain() {
        this.run(zip(XIP7, text(XIP7)), false);
        final List<Long> before = this.x.footprint();
        this.permissions.revokeAfter(ProposalAction.CONFIGURE, 1);
        final ApiException refused = this.refused(zip(XIP6, text(XIP6), XIP7, text(XIP7).replace(
                "| Status | Draft |", "| Status | Review |")));
        assertThat(refused.status().value()).isEqualTo(403);
        assertThat(this.permissions.checks()).isEqualTo(2);
        assertThat(this.x.footprint()).isEqualTo(before);
        assertThat(this.x.rig.proposalRows.find(this.x.project.id(), 6)).isEmpty();
        assertThat(this.proposal(7).state()).isEqualTo("draft");
    }

    @Test
    @DisplayName("an export that one import could not take back says so")
    void exportWarnsBeyondLimits() {
        final byte[] noise = new byte[ArchiveLimits.IMPORT.entryBytes() * 2 / 3];
        new Random(7).nextBytes(noise);
        final byte[] companion = Base64.getMimeEncoder().encode(noise);
        this.run(ExchangeRig.zip(Map.of(XIP6, XiniExchange.file(XIP6), "TEMPLATE.md", companion)), false);

        final ExportArchive archive = this.x.exchange.export(OWNER, this.x.project.key());

        assertThat((long) archive.bytes().length).isGreaterThan(BodyLimitFilter.LIMIT);
        assertThat(archive.warnings()).singleElement().asString().contains("in one request")
                .contains(String.valueOf(BodyLimitFilter.LIMIT));
    }

    @Test
    @DisplayName("an export of a selection holds only the selected proposal files, without index and companions")
    void exportSelection() {
        this.run(ExchangeRig.zip(Map.of(XIP6, XiniExchange.file(XIP6), XIP7, XiniExchange.file(XIP7))), false);

        final ExportArchive selection = this.x.exchange.export(OWNER, this.x.project.key(), List.of(7, 99));

        assertThat(ExchangeRig.unzip(selection.bytes())).containsOnlyKeys(XIP7);
        assertThat(selection.fileName()).endsWith("-selection.zip");
        assertThat(ExchangeRig.unzip(this.x.exchange.export(OWNER, this.x.project.key(), List.of()).bytes()))
                .containsKeys(XIP6, XIP7);
    }

    @Test
    @DisplayName("a format that does not fit the template is refused with its problems")
    void badFormatRefused() {
        final ExchangeFormat xini = XiniExchange.format();
        final ExchangeFormat bad = new ExchangeFormat(
                "{prefix}-{slug}.md", xini.titleLine(), null, xini.header(), null, null, null, null, xini.index(),
                xini.companions());
        try {
            this.x.exchange.saveFormat(OWNER, this.x.project.key(), bad);
        } catch (final ApiException refused) {
            assertThat(refused.type()).isEqualTo(ProblemType.EXCHANGE_FORMAT_INVALID);
            assertThat(this.x.exchange.format(OWNER, this.x.project.key()).format()).isEqualTo(xini);
            return;
        }
        throw new AssertionError("expected a refusal");
    }

    /**
     * Permissions that allow everything until an action is taken away after a number of checks.
     */
    private static final class Revoking implements ProposalPermissions {

        /**
         * The action to take away, or {@code null}.
         */
        @Nullable
        private volatile ProposalAction revoked;

        /**
         * After how many checks of the action it is taken away.
         */
        private volatile int after;

        /**
         * How many checks of the action ran.
         */
        private final AtomicInteger count = new AtomicInteger();

        /**
         * Takes an action away after a number of checks.
         *
         * @param action the action
         * @param checks the checks that still pass
         */
        void revokeAfter(@NotNull final ProposalAction action, final int checks) {
            this.count.set(0);
            this.after = checks;
            this.revoked = action;
        }

        /**
         * Returns how many checks of the revoked action ran.
         *
         * @return the count
         */
        int checks() {
            return this.count.get();
        }

        /**
         * Allows every project to be created.
         *
         * @param actor who asks
         * @return {@code true}
         */
        @Override
        public boolean mayCreateProject(@Nullable final Actor actor) {
            return true;
        }

        /**
         * Allows everything except the revoked action after its passing checks.
         *
         * @param actor   who asks
         * @param action  what
         * @param project where
         * @return whether it is allowed
         */
        @Override
        public boolean allows(@Nullable final Actor actor,
                              @NotNull final ProposalAction action,
                              @NotNull final Project project) {
            if (action != this.revoked) {
                return true;
            }
            return this.count.incrementAndGet() <= this.after;
        }
    }

    /**
     * A state listener that writes down what it is told: {@code moved} for a move, the project's key and the
     * template's name for a settling.
     *
     * @param told where it writes
     */
    private record Recorder(@NotNull List<String> told) implements StateMoveListener {

        /**
         * Writes down a move.
         *
         * @param move the move
         */
        @Override
        public void moved(@NotNull final StateMove move) {
            this.told.add("moved");
        }

        /**
         * Writes down that states were set without a move.
         *
         * @param project  the project
         * @param template its template
         */
        @Override
        public void settled(@NotNull final Project project, @NotNull final TemplateDefinition template) {
            this.told.add(project.key() + " " + template.name());
        }
    }
}
