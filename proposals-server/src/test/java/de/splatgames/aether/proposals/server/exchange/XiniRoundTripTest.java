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
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Imports every real XINI proposal into a fresh project, exports it again and requires the same bytes, and runs
 * XINI's own proposal checker on the export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class XiniRoundTripTest {

    /**
     * The owner of the project, who imports.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * The rules of XINI's checker that concern the format rather than the content of a proposal. None of them may
     * fire on an export.
     */
    private static final List<String> FORMAT_RULES = List.of("file-name", "numbering", "title", "header",
            "sections", "index", "fences", "whitespace", "template", "research", "planning");

    /**
     * What XINI's checker prints for the copied source: content findings only, which the export keeps as they are.
     */
    private static final String SOURCE_FINDINGS = """
            proposals/XIP-0005-documentation-comments.md:232: [line-length] 163 characters, at most 120
            proposals/XIP-0035-language-server-completion.md:233: [line-length] 200 characters, at most 120
            proposals/XIP-0035-language-server-completion.md:15: [summary] 4 sentences, at most 3
            proposals/XIP-0036-language-server-editing-assistance.md:145: [line-length] 138 characters, at most 120
            proposals/XIP-0036-language-server-editing-assistance.md:149: [line-length] 122 characters, at most 120
            proposals/XIP-0036-language-server-editing-assistance.md:245: [line-length] 121 characters, at most 120
            proposals/XIP-0036-language-server-editing-assistance.md:301: [line-length] 121 characters, at most 120
            proposals/XIP-0036-language-server-editing-assistance.md:15: [summary] 4 sentences, at most 3
            8 problems in 43 proposals
            """;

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
     * A folder for the checker runs.
     */
    @TempDir
    private Path temp;

    @Test
    @DisplayName("all XINI proposals import with honest history, export byte for byte, re-import as unchanged, and "
            + "pass XINI's checker exactly as the originals do")
    void roundTrip() throws IOException, InterruptedException {
        final ExchangeRig x = new ExchangeRig(this.database, this.transactions, this.snapshot, OWNER);
        final Map<String, byte[]> files = XiniExchange.files();

        final ImportReport report = x.exchange.importArchive(OWNER, x.project.key(), ExchangeRig.zip(files), false,
                false);

        assertThat(report.applied()).isTrue();
        assertThat(report.count(FileOutcome.CREATED)).isEqualTo(XiniExchange.PROPOSALS);
        assertThat(report.count(FileOutcome.STORED)).isEqualTo(2);
        assertThat(report.files()).hasSize(files.size()).allSatisfy(file -> assertThat(file.notes()).isEmpty());
        this.assertHonestHistory(x);

        final byte[] archive = x.exchange.export(OWNER, x.project.key()).bytes();
        final Map<String, byte[]> exported = ExchangeRig.unzip(archive);
        assertThat(exported.keySet()).containsExactlyElementsOf(files.keySet());
        files.forEach((name, bytes) -> assertThat(exported.get(name)).as(name).isEqualTo(bytes));
        assertThat(x.exchange.export(OWNER, x.project.key()).bytes()).isEqualTo(archive);

        final List<Long> before = x.footprint();
        x.clock.advance(Duration.ofHours(1));
        final ImportReport again = x.exchange.importArchive(OWNER, x.project.key(), archive, false, false);
        assertThat(again.count(FileOutcome.UNCHANGED)).isEqualTo(files.size());
        assertThat(x.footprint()).isEqualTo(before);

        final Checked original = this.check("source", files);
        final Checked checked = this.check("export", exported);
        assertThat(original).isEqualTo(new Checked(1, SOURCE_FINDINGS));
        assertThat(checked).isEqualTo(original);
        for (final String rule : FORMAT_RULES) {
            assertThat(checked.output()).doesNotContain("[" + rule + "]");
        }

        final Map<String, byte[]> broken = new TreeMap<>(exported);
        final String six = "XIP-0006-traits-and-generic-bounds.md";
        broken.put(six, new String(exported.get(six), StandardCharsets.UTF_8).replace("| Status |", "| State |")
                .getBytes(StandardCharsets.UTF_8));
        final Checked caught = this.check("broken", broken);
        assertThat(caught.exit()).as("the checker is real: it finds a broken header").isEqualTo(1);
        assertThat(caught.output()).contains("proposals/" + six + ":").isNotEqualTo(original.output());
    }

    /**
     * Checks that every proposal has exactly the one version and trail entry the import wrote, in its file's state.
     *
     * @param x the rig
     */
    private void assertHonestHistory(@NotNull final ExchangeRig x) {
        final List<String> accepted = new ArrayList<>();
        for (int number = 1; number <= XiniExchange.PROPOSALS; number++) {
            final Proposal proposal = x.rig.proposalRows.find(x.project.id(), number).orElseThrow();
            final List<Revision> revisions = x.rig.revisionRows.list(proposal.id());
            assertThat(revisions).singleElement().satisfies(revision -> {
                assertThat(revision.number()).isEqualTo(1);
                assertThat(revision.message()).startsWith(ExchangeService.IMPORTED_FROM + "XIP-");
                assertThat(revision.author()).isEqualTo(OWNER);
            });
            final List<TrailEntry> trail = x.rig.trailRows.list(proposal.id());
            assertThat(trail).singleElement().satisfies(entry -> {
                assertThat(entry.kind()).isEqualTo(TrailKind.CREATED);
                assertThat(entry.to()).isEqualTo(proposal.state());
                assertThat(entry.reason()).isEqualTo(revisions.getFirst().message());
            });
            assertThat(proposal.headRevision()).isEqualTo(1);
            if (proposal.state().equals("accepted")) {
                accepted.add(String.valueOf(number));
            }
        }
        assertThat(accepted).containsExactly("1", "4", "5");
        assertThat(x.footprint().get(6)).isEqualTo(XiniExchange.PROPOSALS + 1);
    }

    /**
     * Runs XINI's checker on files laid out as a XINI repository, from a copy of the script outside any repository.
     *
     * @param name  the name of the folder to lay them out in
     * @param files the files of the proposals folder
     * @return the checker's exit code and what it printed, both streams together
     * @throws IOException          if a file cannot be written or the checker not started
     * @throws InterruptedException if the wait is interrupted
     */
    @NotNull
    private Checked check(@NotNull final String name, @NotNull final Map<String, byte[]> files)
            throws IOException, InterruptedException {
        final Path root = this.temp.resolve(name);
        final Path proposals = Files.createDirectories(root.resolve("proposals"));
        for (final Map.Entry<String, byte[]> file : files.entrySet()) {
            Files.write(proposals.resolve(file.getKey()), file.getValue());
        }
        final Path script = Files.createDirectories(this.temp.resolve("checker")).resolve("check-proposals.py");
        if (!Files.exists(script)) {
            try (InputStream in = Objects.requireNonNull(getClass().getResourceAsStream(
                    "/exchange/check-proposals.py"), "the checker")) {
                Files.write(script, in.readAllBytes());
            }
        }
        final Process process = new ProcessBuilder("python3", "-I", script.toString(), root.toString())
                .redirectErrorStream(true).start();
        final byte[] output = process.getInputStream().readAllBytes();
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("the checker ends").isTrue();
        return new Checked(process.exitValue(), new String(output, StandardCharsets.UTF_8).replace(root.toString(),
                "ROOT"));
    }

    /**
     * One run of the checker.
     *
     * @param exit   its exit code
     * @param output what it printed
     */
    private record Checked(int exit, @NotNull String output) {
    }
}
