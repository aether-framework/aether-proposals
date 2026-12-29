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

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks the round trip of a proposal written in the tool: exported, edited as a file and imported back. An edit
 * made on the text the server handed out becomes a new version; a file that may undo a change made here since is a
 * clash that shows both sides and changes nothing until the person takes the file; importing twice writes once; a
 * file from another instance never replaces a proposal silently. A seeded model run checks that no import without
 * the person's choice ever replaces a text the file never saw.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ImportRoundTripTest {

    /**
     * How many seeds a normal build runs.
     */
    private static final int DEFAULT_SEEDS = 3;

    /**
     * How many seeds the long run takes.
     */
    private static final int ALL_SEEDS = 40;

    /**
     * The owner of the project, who imports.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * The sections the tests change, by key, with their titles in the file.
     */
    private static final Map<String, String> SECTIONS = new LinkedHashMap<>(Map.of("summary", "Summary",
            "motivation", "Motivation", "security", "Security"));

    /**
     * The file of the proposal written in the tool.
     */
    private static final String FILE = "XIP-0001-written-here.md";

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
     * Returns the seeds to run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    /**
     * Builds a fresh project with proposal 1 written and published in the tool, never exported.
     */
    @BeforeEach
    void project() {
        this.x = new ExchangeRig(this.database, this.transactions, this.snapshot, OWNER);
        this.x.rig.proposals.create(OWNER, this.x.project.key(), "Written here", "kanji");
        this.writeInTool(Map.of("summary", "S0.", "motivation", "M0.", "security", "X0."));
    }

    /**
     * Saves sections in the tool and publishes them as a new version.
     *
     * @param sections the new section texts by key
     */
    private void writeInTool(@NotNull final Map<String, String> sections) {
        final Proposal before = this.proposal();
        final Map<String, String> all = new TreeMap<>(before.draft().sections());
        all.putAll(sections);
        final long saved = this.x.rig.proposals.saveDraft(OWNER, this.x.project.key(), 1, new DraftEdit(
                before.draftVersion(), before.draftTemplateVersion(), before.draft().title(), before.draft().group(),
                before.draft().fields(), all)).draftVersion();
        this.x.clock.advance(Duration.ofMinutes(1));
        this.x.rig.proposals.publish(OWNER, this.x.project.key(), 1, saved, "Written in the tool");
    }

    /**
     * Returns proposal 1.
     *
     * @return the proposal
     */
    @NotNull
    private Proposal proposal() {
        return this.x.rig.proposalRows.find(this.x.project.id(), 1).orElseThrow();
    }

    /**
     * Returns the published text of a section of proposal 1.
     *
     * @param key the section key
     * @return the text
     */
    @NotNull
    private String published(@NotNull final String key) {
        final Proposal proposal = this.proposal();
        final Revision head = this.x.rig.revisionRows.find(proposal.id(), proposal.headRevision()).orElseThrow();
        return head.content().section(key);
    }

    /**
     * Exports proposal 1 alone, as "Download the selection" does.
     *
     * @return the file text
     */
    @NotNull
    private String export() {
        this.x.clock.advance(Duration.ofMinutes(1));
        final Map<String, byte[]> files = ExchangeRig.unzip(this.x.exchange.export(OWNER, this.x.project.key(),
                List.of(1)).bytes());
        return new String(files.get(FILE), StandardCharsets.UTF_8);
    }

    /**
     * Replaces the text of one section in a file.
     *
     * @param text  the file text
     * @param key   the section key
     * @param from  its text now
     * @param to    the new text
     * @return the changed file text
     */
    @NotNull
    private static String edit(@NotNull final String text,
                               @NotNull final String key,
                               @NotNull final String from,
                               @NotNull final String to) {
        final String before = "## " + SECTIONS.get(key) + "\n\n" + from + "\n";
        assertThat(text).as("the file holds the section " + key).contains(before);
        return text.replace(before, "## " + SECTIONS.get(key) + "\n\n" + to + "\n");
    }

    /**
     * Imports one file as the owner.
     *
     * @param name the file name
     * @param text the file text
     * @param take the files whose text the person takes over the server's in a clash
     * @return the report
     */
    @NotNull
    private ImportReport run(@NotNull final String name, @NotNull final String text, @NotNull final Set<String> take) {
        this.x.clock.advance(Duration.ofMinutes(1));
        return this.x.exchange.importArchive(OWNER, this.x.project.key(), ExchangeRig.zip(Map.of(name,
                text.getBytes(StandardCharsets.UTF_8))), false, false, null, take);
    }

    /**
     * Imports one file that must clash, and checks that nothing was written.
     *
     * @param name the file name
     * @param text the file text
     * @return its entry in the report the refusal carries
     */
    @NotNull
    private FileReport clash(@NotNull final String name, @NotNull final String text) {
        final List<Long> before = this.x.footprint();
        try {
            this.run(name, text, Set.of());
        } catch (final ApiException refused) {
            assertThat(refused.type()).isEqualTo(ProblemType.IMPORT_CONFLICT);
            assertThat(this.x.footprint()).as("a clash writes nothing").isEqualTo(before);
            final ImportReport report = (ImportReport) refused.properties().get("report");
            final FileReport file = report.files().stream().filter(entry -> entry.name().equals(name)).findFirst()
                    .orElseThrow();
            assertThat(file.outcome()).isEqualTo(FileOutcome.CONFLICT);
            return file;
        }
        throw new AssertionError("expected a clash");
    }

    /**
     * Returns the only entry of a report.
     *
     * @param report the report
     * @return the entry
     */
    @NotNull
    private static FileReport only(@NotNull final ImportReport report) {
        assertThat(report.files()).hasSize(1);
        return report.files().getFirst();
    }

    @Test
    @DisplayName("export, edit, import: the edited section becomes a new version when nobody changed the proposal "
            + "here in between")
    void roundTripWithoutOtherChange() {
        final String file = edit(this.export(), "summary", "S0.", "S1 from the file.");

        final FileReport report = only(this.run(FILE, file, Set.of()));

        assertThat(report.outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.proposal().headRevision()).isEqualTo(2);
        assertThat(this.published("summary")).isEqualTo("S1 from the file.");
        assertThat(this.published("motivation")).isEqualTo("M0.");
        assertThat(this.export()).isEqualTo(file);
    }

    @Test
    @DisplayName("a second edit of the same file after its import also goes in, on another section")
    void secondEditOfTheSameFile() {
        final String first = edit(this.export(), "summary", "S0.", "S1.");
        assertThat(only(this.run(FILE, first, Set.of())).outcome()).isEqualTo(FileOutcome.REVISED);
        final String second = edit(first, "security", "X0.", "X1.");

        assertThat(only(this.run(FILE, second, Set.of())).outcome()).isEqualTo(FileOutcome.REVISED);

        assertThat(this.published("summary")).isEqualTo("S1.");
        assertThat(this.published("security")).isEqualTo("X1.");
    }

    @Test
    @DisplayName("importing the same edited file twice writes one version; the second import writes nothing")
    void importTwice() {
        final String file = edit(this.export(), "summary", "S0.", "S1.");
        assertThat(only(this.run(FILE, file, Set.of())).outcome()).isEqualTo(FileOutcome.REVISED);
        final List<Long> before = this.x.footprint();

        assertThat(only(this.run(FILE, file, Set.of())).outcome()).isEqualTo(FileOutcome.UNCHANGED);

        assertThat(this.x.footprint()).isEqualTo(before);
        assertThat(this.proposal().headRevision()).isEqualTo(2);
    }

    @Test
    @DisplayName("both sides changed the same section: a clash that shows both texts and writes nothing; taking the "
            + "file makes a new version and keeps the server's text as the version before")
    void bothChanged() {
        final String file = edit(this.export(), "summary", "S0.", "S1 from the file.");
        this.writeInTool(Map.of("summary", "S1 from the tool."));

        final FileReport clash = this.clash(FILE, file);

        assertThat(clash.takeable()).isTrue();
        assertThat(clash.differences()).singleElement().satisfies(difference -> {
            assertThat(difference.part()).isEqualTo("Summary");
            assertThat(difference.file()).isEqualTo("S1 from the file.");
            assertThat(difference.server()).isEqualTo("S1 from the tool.");
        });
        assertThat(this.published("summary")).isEqualTo("S1 from the tool.");

        final FileReport taken = only(this.run(FILE, file, Set.of(FILE)));

        assertThat(taken.outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.published("summary")).isEqualTo("S1 from the file.");
        final Proposal proposal = this.proposal();
        assertThat(this.x.rig.revisionRows.find(proposal.id(), proposal.headRevision() - 1).orElseThrow().content()
                .section("summary")).isEqualTo("S1 from the tool.");
    }

    @Test
    @DisplayName("a file made before a change here never undoes it: the untouched stale section is a clash even "
            + "though the file's own edit lies elsewhere")
    void staleSectionClashes() {
        final String file = edit(this.export(), "summary", "S0.", "S1 from the file.");
        this.writeInTool(Map.of("motivation", "M1 from the tool."));

        final FileReport clash = this.clash(FILE, file);

        assertThat(clash.differences()).extracting(Difference::part).contains("Motivation");
        assertThat(this.published("motivation")).isEqualTo("M1 from the tool.");
        assertThat(this.published("summary")).isEqualTo("S0.");
    }

    @Test
    @DisplayName("a file from another instance for a proposal never exported or imported here is a clash with both "
            + "texts, and taking it keeps the old text as a version")
    void fromAnotherInstance() {
        final ExchangeRig other = new ExchangeRig(this.database, this.transactions, this.snapshot, OWNER);
        other.rig.proposals.create(OWNER, other.project.key(), "Written elsewhere", "kanji");
        final String name = "XIP-0001-written-elsewhere.md";
        final String foreign = new String(ExchangeRig.unzip(other.exchange.export(OWNER, other.project.key())
                .bytes()).get(name), StandardCharsets.UTF_8);

        final FileReport clash = this.clash(name, foreign);

        assertThat(clash.takeable()).isTrue();
        assertThat(clash.differences()).extracting(Difference::part).contains("the title");
        assertThat(this.proposal().title()).isEqualTo("Written here");

        assertThat(only(this.run(name, foreign, Set.of(name))).outcome()).isEqualTo(FileOutcome.REVISED);
        assertThat(this.proposal().title()).isEqualTo("Written elsewhere");
        assertThat(this.x.rig.revisionRows.list(this.proposal().id())).hasSize(2);
    }

    @Test
    @DisplayName("unpublished draft changes are never overwritten, not even when the person takes the file")
    void draftNeverTaken() {
        final String file = edit(this.export(), "summary", "S0.", "S1 from the file.");
        final Proposal before = this.proposal();
        final Map<String, String> sections = new TreeMap<>(before.draft().sections());
        sections.put("security", "Unpublished.");
        this.x.rig.proposals.saveDraft(OWNER, this.x.project.key(), 1, new DraftEdit(before.draftVersion(),
                before.draftTemplateVersion(), before.draft().title(), before.draft().group(),
                before.draft().fields(), sections));

        assertThat(this.clash(FILE, file).takeable()).isFalse();
        final List<Long> footprint = this.x.footprint();
        try {
            this.run(FILE, file, Set.of(FILE));
            throw new AssertionError("expected a clash");
        } catch (final ApiException refused) {
            assertThat(refused.type()).isEqualTo(ProblemType.IMPORT_CONFLICT);
        }
        assertThat(this.x.footprint()).isEqualTo(footprint);
        assertThat(this.proposal().draft().section("security")).isEqualTo("Unpublished.");
    }

    /**
     * The file of proposal 2, written in the tool and never published.
     */
    private static final String DRAFT_FILE = "XIP-0002-draft-only.md";

    /**
     * Creates proposal 2 and saves sections in its draft without ever publishing it.
     *
     * @param sections the section texts by key
     */
    private void draftOnly(@NotNull final Map<String, String> sections) {
        this.x.rig.proposals.create(OWNER, this.x.project.key(), "Draft only", "kanji");
        this.writeDraft(sections);
    }

    /**
     * Saves sections in the draft of proposal 2 without publishing them.
     *
     * @param sections the new section texts by key
     */
    private void writeDraft(@NotNull final Map<String, String> sections) {
        final Proposal before = this.draftProposal();
        final Map<String, String> all = new TreeMap<>(before.draft().sections());
        all.putAll(sections);
        this.x.rig.proposals.saveDraft(OWNER, this.x.project.key(), 2, new DraftEdit(before.draftVersion(),
                before.draftTemplateVersion(), before.draft().title(), before.draft().group(), before.draft().fields(),
                all));
        this.x.clock.advance(Duration.ofMinutes(1));
    }

    /**
     * Returns proposal 2.
     *
     * @return the proposal
     */
    @NotNull
    private Proposal draftProposal() {
        return this.x.rig.proposalRows.find(this.x.project.id(), 2).orElseThrow();
    }

    /**
     * Exports proposal 2 alone.
     *
     * @return the file text
     */
    @NotNull
    private String exportDraft() {
        this.x.clock.advance(Duration.ofMinutes(1));
        return new String(ExchangeRig.unzip(this.x.exchange.export(OWNER, this.x.project.key(), List.of(2))
                .bytes()).get(DRAFT_FILE), StandardCharsets.UTF_8);
    }

    /**
     * Tells whether a section text of proposal 2 can still be read, in its draft or in one of its versions.
     *
     * @param key  the section key
     * @param text the section text
     * @return whether it is still there
     */
    private boolean readable(@NotNull final String key, @NotNull final String text) {
        final Proposal proposal = this.draftProposal();
        return text.equals(proposal.draft().section(key)) || this.x.rig.revisionRows.list(proposal.id()).stream()
                .anyMatch(revision -> text.equals(revision.content().section(key)));
    }

    /**
     * Returns a file numbered 2 written on another instance, with other sections than proposal 2 here.
     *
     * @return the file text
     */
    @NotNull
    private String fileNumberedTwoFromElsewhere() {
        final ExchangeRig other = new ExchangeRig(this.database, this.transactions, this.snapshot, OWNER);
        other.rig.proposals.create(OWNER, other.project.key(), "First elsewhere", "kanji");
        other.rig.proposals.create(OWNER, other.project.key(), "Draft only", "kanji");
        final Proposal draft = other.rig.proposalRows.find(other.project.id(), 2).orElseThrow();
        final Map<String, String> sections = new TreeMap<>(draft.draft().sections());
        SECTIONS.keySet().forEach(key -> sections.put(key, "S from elsewhere."));
        other.rig.proposals.saveDraft(OWNER, other.project.key(), 2, new DraftEdit(draft.draftVersion(),
                draft.draftTemplateVersion(), draft.draft().title(), draft.draft().group(), draft.draft().fields(),
                sections));
        return new String(ExchangeRig.unzip(other.exchange.export(OWNER, other.project.key(), List.of(2))
                .bytes()).get(DRAFT_FILE), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("taking a file over a proposal that was never published keeps its draft as a version, so the "
            + "author's text is never lost")
    void neverPublishedDraftKeptWhenTaken() {
        this.draftOnly(Map.of("summary", "Unpublished summary.", "motivation", "Unpublished motivation."));
        final String foreign = this.fileNumberedTwoFromElsewhere();

        final FileReport clash = this.clash(DRAFT_FILE, foreign);
        assertThat(clash.takeable()).isTrue();

        final FileReport taken = only(this.run(DRAFT_FILE, foreign, Set.of(DRAFT_FILE)));

        assertThat(taken.outcome()).isEqualTo(FileOutcome.REVISED);
        final Proposal proposal = this.draftProposal();
        assertThat(proposal.headRevision()).isEqualTo(2);
        final Revision kept = this.x.rig.revisionRows.find(proposal.id(), 1).orElseThrow();
        assertThat(kept.content().section("summary")).isEqualTo("Unpublished summary.");
        assertThat(kept.content().section("motivation")).isEqualTo("Unpublished motivation.");
        assertThat(this.x.rig.revisionRows.find(proposal.id(), 2).orElseThrow().content().section("summary"))
                .isEqualTo("S from elsewhere.");
        assertThat(taken.notes()).anyMatch(note -> note.contains("version 1"));
    }

    @Test
    @DisplayName("an exported draft edited as a file goes in on top of the draft, which stays as the version "
            + "before")
    void draftRoundTrip() {
        this.draftOnly(Map.of("summary", "D0.", "motivation", "M0."));
        final String file = edit(this.exportDraft(), "summary", "D0.", "D1 from the file.");

        assertThat(only(this.run(DRAFT_FILE, file, Set.of())).outcome()).isEqualTo(FileOutcome.REVISED);

        final Proposal proposal = this.draftProposal();
        assertThat(proposal.headRevision()).isEqualTo(2);
        assertThat(this.x.rig.revisionRows.find(proposal.id(), 1).orElseThrow().content().section("summary"))
                .isEqualTo("D0.");
        final Revision head = this.x.rig.revisionRows.find(proposal.id(), 2).orElseThrow();
        assertThat(head.content().section("summary")).isEqualTo("D1 from the file.");
        assertThat(head.content().section("motivation")).isEqualTo("M0.");
        assertThat(this.exportDraft()).isEqualTo(file);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random draft edits, exports, file edits and imports with and without taking the file never lose "
            + "a section text the draft held before an import, also while the proposal was never published")
    void randomDraftSequences(final long seed) {
        final Random random = new Random(seed);
        final List<String> keys = List.copyOf(SECTIONS.keySet());
        this.draftOnly(Map.of("summary", "D" + seed + ".", "motivation", "M" + seed + "."));
        final List<String> files = new ArrayList<>();
        files.add(this.fileNumberedTwoFromElsewhere());
        int counter = 0;
        for (int step = 0; step < 30; step++) {
            final int action = random.nextInt(4);
            if (action == 0) {
                files.add(this.exportDraft());
            } else if (action == 1) {
                final int index = random.nextInt(files.size());
                final String key = keys.get(random.nextInt(keys.size()));
                final String text = files.get(index);
                final String heading = "## " + SECTIONS.get(key) + "\n\n";
                files.set(index, text.replace(heading, heading + "File " + seed + "." + counter++ + ".\n\n"));
            } else if (action == 2) {
                this.writeDraft(Map.of(keys.get(random.nextInt(keys.size())), "Tool " + seed + "." + counter++
                        + "."));
            } else {
                final String file = files.get(random.nextInt(files.size()));
                final Map<String, String> before = new TreeMap<>(this.draftProposal().draft().sections());
                final List<Long> footprint = this.x.footprint();
                try {
                    this.run(DRAFT_FILE, file, random.nextBoolean() ? Set.of(DRAFT_FILE) : Set.of());
                } catch (final ApiException refused) {
                    assertThat(refused.type()).as("seed %d step %d", seed, step).isEqualTo(
                            ProblemType.IMPORT_CONFLICT);
                    assertThat(this.x.footprint()).as("seed %d step %d: a clash writes nothing", seed, step)
                            .isEqualTo(footprint);
                }
                for (final Map.Entry<String, String> section : before.entrySet()) {
                    assertThat(this.readable(section.getKey(), section.getValue())).as("seed %d step %d: the draft's "
                            + "%s \"%s\" is still readable", seed, step, section.getKey(), section.getValue()).isTrue();
                }
            }
        }
    }

    /**
     * A file a person holds: its text, and the section texts of the export it was made from.
     *
     * @param text the file text now
     * @param base the section texts of the export it came from, by key
     */
    private record Held(@NotNull String text, @NotNull Map<String, String> base) {
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random exports, file edits, edits in the tool and imports never replace a section with a text "
            + "the file did not make on the section it saw, and an edit on the newest export always goes in")
    void randomSequences(final long seed) {
        final Random random = new Random(seed);
        final List<String> keys = List.copyOf(SECTIONS.keySet());
        final List<Held> files = new ArrayList<>();
        int counter = 0;
        boolean changedSinceFirstExport = false;
        for (int step = 0; step < 30; step++) {
            final int action = random.nextInt(4);
            if (action == 0 || files.isEmpty()) {
                final Map<String, String> base = new TreeMap<>();
                keys.forEach(key -> base.put(key, this.published(key)));
                files.add(new Held(this.export(), base));
            } else if (action == 1) {
                final int index = random.nextInt(files.size());
                final Held held = files.get(index);
                final String key = keys.get(random.nextInt(keys.size()));
                final String now = sectionOf(held.text(), key);
                files.set(index, new Held(edit(held.text(), key, now, "File " + seed + "." + counter++ + "."),
                        held.base()));
            } else if (action == 2) {
                this.writeInTool(Map.of(keys.get(random.nextInt(keys.size())), "Tool " + seed + "." + counter++ + "."));
                changedSinceFirstExport = true;
            } else {
                final Held held = files.get(random.nextInt(files.size()));
                final Map<String, String> before = new TreeMap<>();
                keys.forEach(key -> before.put(key, this.published(key)));
                final boolean fresh = !changedSinceFirstExport;
                FileReport report;
                try {
                    report = only(this.run(FILE, held.text(), Set.of()));
                } catch (final ApiException refused) {
                    assertThat(refused.type()).as("seed %d step %d", seed, step).isEqualTo(
                            ProblemType.IMPORT_CONFLICT);
                    report = null;
                }
                for (final String key : keys) {
                    final String after = this.published(key);
                    if (!after.equals(before.get(key))) {
                        assertThat(after).as("seed %d step %d: %s comes from the file", seed, step, key)
                                .isEqualTo(sectionOf(held.text(), key));
                        assertThat(held.base().get(key)).as("seed %d step %d: the file saw the text it replaced in "
                                + "%s", seed, step, key).isEqualTo(before.get(key));
                    }
                }
                if (fresh) {
                    assertThat(report).as("seed %d step %d: nothing changed here since the first export", seed,
                            step).isNotNull();
                    assertThat(report.outcome()).isIn(FileOutcome.REVISED, FileOutcome.UNCHANGED);
                    keys.forEach(key -> assertThat(this.published(key)).isEqualTo(sectionOf(held.text(), key)));
                }
                if (report != null && report.outcome() == FileOutcome.REVISED) {
                    changedSinceFirstExport = true;
                }
            }
        }
    }

    /**
     * Returns the text of one section of a file whose sections hold one line each.
     *
     * @param text the file text
     * @param key  the section key
     * @return the section text
     */
    @NotNull
    private static String sectionOf(@NotNull final String text, @NotNull final String key) {
        final String heading = "## " + SECTIONS.get(key) + "\n\n";
        final int start = text.indexOf(heading) + heading.length();
        return text.substring(start, text.indexOf('\n', start));
    }
}
