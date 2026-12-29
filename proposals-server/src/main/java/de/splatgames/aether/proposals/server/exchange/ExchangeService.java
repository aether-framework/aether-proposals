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

import de.splatgames.aether.proposals.server.exchange.archive.ArchiveEntry;
import de.splatgames.aether.proposals.server.exchange.archive.ArchiveLimits;
import de.splatgames.aether.proposals.server.exchange.archive.ArchiveReader;
import de.splatgames.aether.proposals.server.exchange.archive.ArchiveRefusedException;
import de.splatgames.aether.proposals.server.exchange.archive.ArchiveWriter;
import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormatValidator;
import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormats;
import de.splatgames.aether.proposals.server.exchange.format.ValueMapping;
import de.splatgames.aether.proposals.server.exchange.format.ValueSource;
import de.splatgames.aether.proposals.server.exchange.markdown.FileLayout;
import de.splatgames.aether.proposals.server.exchange.markdown.FileProblem;
import de.splatgames.aether.proposals.server.exchange.markdown.FileText;
import de.splatgames.aether.proposals.server.exchange.markdown.IndexWriter;
import de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileReader;
import de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileWriter;
import de.splatgames.aether.proposals.server.exchange.markdown.ReadResult;
import de.splatgames.aether.proposals.server.exchange.store.ExchangeRepository;
import de.splatgames.aether.proposals.server.exchange.store.KnownText;
import de.splatgames.aether.proposals.server.exchange.store.SyncPoint;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.BodyLimitFilter;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.DraftSight;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalRepository;
import de.splatgames.aether.proposals.server.proposal.ProposalService;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.position.PositionRepository;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.revision.RevisionRepository;
import de.splatgames.aether.proposals.server.proposal.workflow.HeldPosition;
import de.splatgames.aether.proposals.server.proposal.workflow.StateRenames;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailRepository;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TextPolicy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Imports proposals from Markdown files and exports them back, in the project's {@link ExchangeFormat}.
 *
 * <h2>Import</h2>
 * An import takes a zip archive of files. Every proposal file is read in full first (see {@link ProposalFileReader})
 * and compared with the proposal of its number; only then is anything written, and only if every file can be taken:
 * <ul>
 *   <li>A file without a proposal creates one, with the file's text as version 1 and the file's state. The version
 *       message and the trail entry say {@code import:NAME}; no earlier history is invented.</li>
 *   <li>A file that says exactly what its proposal says changes nothing.</li>
 *   <li>A file that changed since the last import, of a proposal that did not, makes a new version from the parts
 *       it changes and moves the proposal to its state; a state set so is recorded as an {@code imported} trail
 *       entry. Parts the file shows as an export does stay as stored, byte for byte, and so does retired text: a
 *       file cannot show either, so it cannot change them (see {@link PartMerge}).</li>
 *   <li>A file unchanged since the last import, of a proposal changed since, is kept as the older side.</li>
 *   <li>A file and a proposal that both changed since the last import, a proposal that no import wrote and that
 *       says something else, and a proposal whose draft holds changes not yet published are a conflict: neither is
 *       overwritten.</li>
 * </ul>
 * A text change while the proposal's state takes only amendments needs a message, which the new version keeps. An
 * archive in which no file is a proposal file, though some are ignored, is refused. The import is all or nothing: one
 * refused file refuses the whole import ({@code 422}), one conflict refuses it
 * ({@code 409}) unless the caller asks to skip conflicts, which leaves those proposals untouched and imports the rest.
 * A dry run reports without writing. The whole import runs in one transaction under the project's write lock, with
 * the permission checked again on the locked row; only the project's owner imports, because an import sets states
 * without the template's transition rules. An import never deletes a proposal.
 *
 * <h2>Export</h2>
 * An export holds the proposals the reader sees: a proposal without a published version only for those who see the
 * project's unpublished texts and for its authors. It writes every such proposal's newest version (its draft while it
 * has none) as a file, the index file with its
 * table written anew from the proposals (in the line endings and with the byte order mark it was imported with), and
 * the stored companion files, into a deterministic zip archive. It warns where the files cannot carry a value back
 * and where an import could not take the archive.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ExchangeService {

    /**
     * How the note of an import on its version messages and trail entries begins; the file name follows. The note has
     * one form for every language, {@code import:NAME}, and each reader's client words it in their language.
     */
    public static final String IMPORTED_FROM = "import:";

    /**
     * The start of the message of the version that keeps the draft of a proposal never published, before the import
     * of the file named after it.
     */
    public static final String DRAFT_BEFORE = "The draft as it stood before the import of file ";

    /**
     * How a conflict names the state among the parts in which file and server differ.
     */
    public static final String STATE_PART = "the state";

    /**
     * Finds projects and checks permissions.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Stores projects.
     */
    @NotNull
    private final ProjectRepository projectRows;

    /**
     * Reads templates and brings stored text to the current template.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Stores proposals.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Stores versions.
     */
    @NotNull
    private final RevisionRepository revisions;

    /**
     * Stores trail entries.
     */
    @NotNull
    private final TrailRepository trail;

    /**
     * Stores positions.
     */
    @NotNull
    private final PositionRepository positions;

    /**
     * Stores formats, kept files and sync points.
     */
    @NotNull
    private final ExchangeRepository store;

    /**
     * Runs imports in one transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Runs exports in one consistent snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Tells what keeps in step with the proposals' states that an import set them.
     */
    @NotNull
    private final StateRenames states;

    /**
     * Gives the time of writes.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service with the system clock unless a {@link Clock} bean exists.
     *
     * @param projects     finds projects and checks permissions
     * @param projectRows  stores projects
     * @param lookup       reads templates and brings stored text to the current template
     * @param proposals    stores proposals
     * @param revisions    stores versions
     * @param trail        stores trail entries
     * @param positions    stores positions
     * @param store        stores formats, kept files and sync points
     * @param transactions runs imports in one transaction
     * @param snapshot     runs exports in one snapshot
     * @param states       tells what keeps in step with the states that an import set them
     * @param clock        the clock bean, if any
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public ExchangeService(@NotNull final ProjectService projects,
                           @NotNull final ProjectRepository projectRows,
                           @NotNull final ProposalLookup lookup,
                           @NotNull final ProposalRepository proposals,
                           @NotNull final RevisionRepository revisions,
                           @NotNull final TrailRepository trail,
                           @NotNull final PositionRepository positions,
                           @NotNull final ExchangeRepository store,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final ReadSnapshot snapshot,
                           @NotNull final StateRenames states,
                           @NotNull final ObjectProvider<Clock> clock) {
        this(projects, projectRows, lookup, proposals, revisions, trail, positions, store, transactions, snapshot,
                states, clock.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Creates the service.
     *
     * @param projects     finds projects and checks permissions
     * @param projectRows  stores projects
     * @param lookup       reads templates and brings stored text to the current template
     * @param proposals    stores proposals
     * @param revisions    stores versions
     * @param trail        stores trail entries
     * @param positions    stores positions
     * @param store        stores formats, kept files and sync points
     * @param transactions runs imports in one transaction
     * @param snapshot     runs exports in one snapshot
     * @param states       tells what keeps in step with the states that an import set them
     * @param clock        gives the time of writes
     * @throws NullPointerException if an argument is {@code null}
     */
    public ExchangeService(@NotNull final ProjectService projects,
                           @NotNull final ProjectRepository projectRows,
                           @NotNull final ProposalLookup lookup,
                           @NotNull final ProposalRepository proposals,
                           @NotNull final RevisionRepository revisions,
                           @NotNull final TrailRepository trail,
                           @NotNull final PositionRepository positions,
                           @NotNull final ExchangeRepository store,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final ReadSnapshot snapshot,
                           @NotNull final StateRenames states,
                           @NotNull final Clock clock) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRows = Objects.requireNonNull(projectRows, "projectRows");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.trail = Objects.requireNonNull(trail, "trail");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.store = Objects.requireNonNull(store, "store");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.states = Objects.requireNonNull(states, "states");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the format a project's files are read and written in.
     *
     * @param actor who asks, or {@code null} if nobody is signed in
     * @param key   the project key
     * @return the stored format, or the one derived from the template
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the project does not exist or the actor may not read it
     */
    @NotNull
    public FormatView format(@Nullable final Actor actor, @NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.snapshot.read(() -> this.view(this.projects.require(actor, key, ProposalAction.READ)));
    }

    /**
     * Stores the format a project's files are read and written in.
     *
     * @param actor  who asks, or {@code null} if nobody is signed in
     * @param key    the project key
     * @param format the format
     * @return the stored format
     * @throws NullPointerException if {@code key} or {@code format} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} for anyone but the owner, {@code 422} with
     *                              {@code problems} if the format does not fit the template
     */
    @NotNull
    public FormatView saveFormat(@Nullable final Actor actor,
                                 @NotNull final String key,
                                 @NotNull final ExchangeFormat format) {
        Objects.requireNonNull(format, "format");
        this.projects.require(actor, key, ProposalAction.CONFIGURE);
        final Actor owner = ProposalLookup.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project project = this.projectRows.findForUpdate(key).orElseThrow(() -> ApiException.notFound(
                    "There is no project " + key));
            this.projects.recheck(owner, project, ProposalAction.CONFIGURE);
            final List<String> problems = ExchangeFormatValidator.validate(format, this.lookup.template(project),
                    project.numberPrefix());
            if (!problems.isEmpty()) {
                throw ApiException.invalid(ProblemType.EXCHANGE_FORMAT_INVALID, "The format does not fit the "
                        + "template: " + String.join("; ", problems)).with("problems", problems);
            }
            this.store.saveFormat(project.id(), format, this.clock.instant(), owner);
            return new FormatView(format, true, List.of(), owner);
        }));
    }

    /**
     * Imports proposal files from a zip archive.
     *
     * @param actor         who imports, or {@code null} if nobody is signed in
     * @param key           the project key
     * @param archive       the zip archive's bytes
     * @param dryRun        whether to report only, writing nothing
     * @param skipConflicts whether to import the rest when proposals conflict, leaving those untouched
     * @return the report; {@link ImportReport#applied()} tells whether it was written
     * @throws NullPointerException if {@code key} or {@code archive} is {@code null}
     * @throws ApiException         {@code 404}; {@code 401}/{@code 403} for anyone but the owner; {@code 400} or
     *                              {@code 413} for an archive that is not read; {@code 422} with {@code report} if a
     *                              file is refused; {@code 409} with {@code report} for a conflict without
     *                              {@code skipConflicts}; {@code 422} if the stored format no longer fits the template
     */
    @NotNull
    public ImportReport importArchive(@Nullable final Actor actor,
                                      @NotNull final String key,
                                      @NotNull final byte[] archive,
                                      final boolean dryRun,
                                      final boolean skipConflicts) {
        return this.importArchive(actor, key, archive, dryRun, skipConflicts, null, Set.of());
    }

    /**
     * Imports proposal files from a zip archive, with a message for the new versions.
     *
     * @param actor         who imports, or {@code null} if nobody is signed in
     * @param key           the project key
     * @param archive       the zip archive's bytes
     * @param dryRun        whether to report only, writing nothing
     * @param skipConflicts whether to import the rest when proposals conflict, leaving those untouched
     * @param message       what the new versions change, or {@code null}; required for a text change of a proposal
     *                      whose state takes only amendments
     * @return the report; {@link ImportReport#applied()} tells whether it was written
     * @throws NullPointerException if {@code key} or {@code archive} is {@code null}
     * @throws ApiException         as {@link #importArchive(Actor, String, byte[], boolean, boolean)}, and {@code 422}
     *                              for a message longer than {@value ProposalService#MESSAGE_LENGTH} characters
     */
    @NotNull
    public ImportReport importArchive(@Nullable final Actor actor,
                                      @NotNull final String key,
                                      @NotNull final byte[] archive,
                                      final boolean dryRun,
                                      final boolean skipConflicts,
                                      @Nullable final String message) {
        return this.importArchive(actor, key, archive, dryRun, skipConflicts, message, Set.of());
    }

    /**
     * Imports proposal files from a zip archive, with a message for the new versions and the person's choices in
     * conflicts.
     *
     * <p>A conflict is a file that may undo a change made on the server, or one for a proposal never exported from or
     * imported into this server. Its report shows what both sides say; nothing is written for it unless the person
     * names the file in {@code take}. Then its text becomes a new version, and the server's text stays as the version
     * before, so nothing is lost. A proposal with draft changes that are not published is never taken: no version
     * keeps a draft.
     *
     * @param actor         who imports, or {@code null} if nobody is signed in
     * @param key           the project key
     * @param archive       the zip archive's bytes
     * @param dryRun        whether to report only, writing nothing
     * @param skipConflicts whether to import the rest when proposals conflict, leaving those untouched
     * @param message       what the new versions change, or {@code null}; required for a text change of a proposal
     *                      whose state takes only amendments
     * @param take          the names of the files whose text the person takes over the server's in a conflict
     * @return the report; {@link ImportReport#applied()} tells whether it was written
     * @throws NullPointerException if {@code key}, {@code archive} or {@code take} is {@code null}
     * @throws ApiException         as {@link #importArchive(Actor, String, byte[], boolean, boolean, String)}
     */
    @NotNull
    public ImportReport importArchive(@Nullable final Actor actor,
                                      @NotNull final String key,
                                      @NotNull final byte[] archive,
                                      final boolean dryRun,
                                      final boolean skipConflicts,
                                      @Nullable final String message,
                                      @NotNull final Collection<String> take) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(archive, "archive");
        final Set<String> choices = Set.copyOf(Objects.requireNonNull(take, "take"));
        this.projects.require(actor, key, ProposalAction.CONFIGURE);
        final Actor owner = ProposalLookup.signedIn(actor);
        final String note = message == null ? "" : message.strip();
        if (note.length() > ProposalService.MESSAGE_LENGTH || note.indexOf('\0') >= 0) {
            throw ApiException.invalid("The message must have at most " + ProposalService.MESSAGE_LENGTH
                    + " characters and no NUL character");
        }
        final List<ArchiveEntry> entries;
        try {
            entries = ArchiveReader.read(archive, ArchiveLimits.IMPORT);
        } catch (final ArchiveRefusedException refused) {
            throw refused.tooLarge() ? ApiException.tooLarge(ProblemType.ARCHIVE_INVALID, refused.getMessage())
                    : ApiException.badRequest(ProblemType.ARCHIVE_INVALID, refused.getMessage());
        }
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project project = this.projectRows.findForUpdate(key).orElseThrow(() -> ApiException.notFound(
                    "There is no project " + key));
            this.projects.recheck(owner, project, ProposalAction.CONFIGURE);
            final Plan plan = this.plan(project, entries, note, choices);
            final List<FileReport> files = plan.reports().values().stream().toList();
            final ImportReport report = new ImportReport(false, files);
            if (dryRun) {
                return report;
            }
            final int refused = report.count(FileOutcome.REFUSED);
            if (refused > 0) {
                throw ApiException.invalid(ProblemType.IMPORT_REFUSED, refused + (refused == 1 ? " file" : " files")
                        + " cannot be imported, so nothing was imported; the report gives the reason per file")
                        .with("report", report);
            }
            if (plan.proposalFiles() == 0 && report.count(FileOutcome.IGNORED) > 0) {
                throw ApiException.invalid(ProblemType.IMPORT_REFUSED, "No file of the archive is a proposal file, "
                        + "so nothing was imported; proposal files are named like " + plan.example() + " and lie at "
                        + "the top level of the archive").with("report", report);
            }
            final int conflicts = report.count(FileOutcome.CONFLICT);
            if (conflicts > 0 && !skipConflicts) {
                throw ApiException.conflict(ProblemType.IMPORT_CONFLICT, conflicts + (conflicts == 1
                        ? " proposal" : " proposals") + " changed both in the file and on the server, so nothing "
                        + "was imported; export the project, merge the changes into the files and import again, or "
                        + "import with skipConflicts to leave those proposals untouched").with("report", report);
            }
            final Instant now = this.clock.instant();
            plan.steps().forEach(step -> this.apply(project, owner, now, step, note));
            if (plan.highest() > 0) {
                this.store.raiseNextNumber(project.id(), plan.highest() + 1);
            }
            if (!plan.steps().isEmpty()) {
                this.states.settled(project, this.lookup.template(project));
            }
            return new ImportReport(true, files);
        }));
    }

    /**
     * Exports a project's proposals as a zip archive.
     *
     * @param actor who asks, or {@code null} if nobody is signed in
     * @param key   the project key
     * @return the archive
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the project does not exist or the actor may not read it;
     *                              {@code 422} if the stored format no longer fits the template
     */
    @NotNull
    public ExportArchive export(@Nullable final Actor actor, @NotNull final String key) {
        return this.export(actor, key, null);
    }

    /**
     * Exports a project's proposals, or a selection of them, as a zip archive.
     *
     * <p>A selection holds only the selected proposal files: the index and the companion files belong to the whole
     * project and stay out, so importing the selection back never replaces them with a partial table. Numbers the
     * project does not hold are left out.
     *
     * @param actor     who asks, or {@code null} if nobody is signed in
     * @param key       the project key
     * @param selection the numbers of the proposals to export, or {@code null} or empty for every proposal
     * @return the archive
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the project does not exist or the actor may not read it;
     *                              {@code 422} if the stored format no longer fits the template
     */
    @NotNull
    public ExportArchive export(@Nullable final Actor actor,
                                @NotNull final String key,
                                @Nullable final Collection<Integer> selection) {
        return this.export(actor, key, selection, true);
    }

    /**
     * Exports a project's proposals, or a selection of them, as a zip archive, and tells whether the files are handed
     * out.
     *
     * <p>The server remembers every proposal file text it hands out, so that a later import of the file, edited,
     * knows what it may change; see {@link #importArchive(Actor, String, byte[], boolean, boolean, String,
     * Collection)}. An export made only to look at its warnings hands nothing out.
     *
     * @param actor     who asks, or {@code null} if nobody is signed in
     * @param key       the project key
     * @param selection the numbers of the proposals to export, or {@code null} or empty for every proposal
     * @param handOut   whether the files go to the asker and are remembered
     * @return the archive
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         as {@link #export(Actor, String, Collection)}
     */
    @NotNull
    public ExportArchive export(@Nullable final Actor actor,
                                @NotNull final String key,
                                @Nullable final Collection<Integer> selection,
                                final boolean handOut) {
        Objects.requireNonNull(key, "key");
        final Set<Integer> chosen = selection == null ? Set.of() : Set.copyOf(selection);
        final List<KnownText> handedOut = new ArrayList<>();
        final ExportArchive archive = this.snapshot.read(() -> {
            handedOut.clear();
            final Project project = this.projects.require(actor, key, ProposalAction.READ);
            final FileLayout layout = this.layout(project);
            final ProposalFileWriter writer = new ProposalFileWriter(layout);
            final List<ArchiveEntry> files = new ArrayList<>();
            final List<IndexWriter.Entry> index = new ArrayList<>();
            final List<String> warnings = new ArrayList<>();
            final List<Proposal> all = new ArrayList<>(this.proposals.list(project.id(), Integer.MAX_VALUE));
            final DraftSight sight = this.lookup.sight(actor, project);
            all.removeIf(proposal -> !sight.sees(proposal.headRevision(), () -> this.proposals.authors(
                    proposal.id())));
            all.sort(Comparator.comparingInt(Proposal::number));
            if (!chosen.isEmpty()) {
                all.removeIf(proposal -> !chosen.contains(proposal.number()));
            }
            for (final Proposal proposal : all) {
                final ProposalContent content = this.currentContent(project, proposal);
                emptyLooking(layout, proposal.number(), content, warnings);
                final String text = writer.write(proposal.number(), proposal.state(), content);
                files.add(new ArchiveEntry(layout.fileName(proposal.number(), content.title()),
                        text.getBytes(StandardCharsets.UTF_8)));
                final String lineFeeds = FileText.lineFeeds(text);
                handedOut.add(new KnownText(proposal.id(), sha256(lineFeeds), lineFeeds, proposal.headRevision(),
                        proposal.draftVersion(), proposal.state()));
                index.add(new IndexWriter.Entry(proposal.number(), proposal.state(), content));
            }
            if (!chosen.isEmpty()) {
                final byte[] zip = ArchiveWriter.write(files);
                beyondLimits(files, zip, warnings);
                return new ExportArchive(project.key() + "-selection.zip", zip, warnings);
            }
            final Map<String, byte[]> kept = this.store.files(project.id());
            final ExchangeFormat format = layout.format();
            if (format.index() != null) {
                final IndexWriter indexWriter = new IndexWriter(writer, format.index());
                final byte[] stored = kept.get(format.index().file());
                final FileText.Decoded decoded = stored == null ? null : FileText.decode(stored);
                final String merged = indexWriter.merge(decoded == null ? null : decoded.text(), project.name(),
                        indexWriter.table(index));
                files.add(new ArchiveEntry(format.index().file(), decoded == null
                        ? merged.getBytes(StandardCharsets.UTF_8) : decoded.encode(merged)));
            }
            for (final String companion : format.companions()) {
                final byte[] stored = kept.get(companion);
                if (stored != null) {
                    files.add(new ArchiveEntry(companion, stored));
                }
            }
            final byte[] zip = ArchiveWriter.write(files);
            beyondLimits(files, zip, warnings);
            return new ExportArchive(project.key() + "-proposals.zip", zip, warnings);
        });
        if (handOut && !handedOut.isEmpty()) {
            this.transactions.executeWithoutResult(status -> this.store.rememberTexts(handedOut,
                    this.clock.instant()));
        }
        return archive;
    }

    /**
     * Reads every file of an archive and decides what to do with it, writing nothing.
     *
     * @param project the locked project
     * @param entries the files
     * @param message what new versions change, possibly empty
     * @param take    the names of the files the person takes over the server's text in a conflict
     * @return the reports by file name and the steps to write
     */
    @NotNull
    private Plan plan(@NotNull final Project project,
                      @NotNull final List<ArchiveEntry> entries,
                      @NotNull final String message,
                      @NotNull final Set<String> take) {
        final FileLayout layout = this.layout(project);
        final ExchangeFormat format = layout.format();
        final ProposalFileReader reader = new ProposalFileReader(layout);
        final ProposalFileWriter writer = new ProposalFileWriter(layout);
        final TemplateDefinition template = layout.template();
        final Map<String, FileReport> reports = new TreeMap<>();
        final List<Step> steps = new ArrayList<>();
        final Map<Integer, List<ArchiveEntry>> byNumber = new TreeMap<>();
        final List<ArchiveEntry> kept = new ArrayList<>();
        for (final ArchiveEntry entry : entries) {
            final String name = entry.name();
            if (name.indexOf('/') >= 0) {
                reports.put(name, report(name, FileOutcome.IGNORED, null, "Files in folders are not read; proposal "
                        + "files, the index and companions lie at the top level of the archive"));
            } else if ((format.index() != null && name.equals(format.index().file()))
                    || format.companions().contains(name)) {
                kept.add(entry);
            } else if (reader.numberOf(name) != null) {
                byNumber.computeIfAbsent(reader.numberOf(name), ignored -> new ArrayList<>()).add(entry);
            } else {
                reports.put(name, report(name, FileOutcome.IGNORED, null, "Not a proposal file: proposal files are "
                        + "named like " + layout.fileName(7, "Example") + "; nor the index or a companion of the "
                        + "format"));
            }
        }
        final Map<UUID, SyncPoint> points = this.store.syncPoints(project.id());
        final Map<UUID, List<KnownText>> known = this.store.knownTexts(project.id());
        final Map<Integer, IndexWriter.Entry> index = new TreeMap<>();
        for (final Proposal proposal : this.proposals.list(project.id(), Integer.MAX_VALUE)) {
            index.put(proposal.number(), new IndexWriter.Entry(proposal.number(), proposal.state(),
                    this.currentContent(project, proposal)));
        }
        int highest = 0;
        for (final Map.Entry<Integer, List<ArchiveEntry>> group : byNumber.entrySet()) {
            final List<ArchiveEntry> files = group.getValue();
            if (files.size() > 1) {
                final String names = String.join(", ", files.stream().map(ArchiveEntry::name).toList());
                for (final ArchiveEntry file : files) {
                    reports.put(file.name(), report(file.name(), FileOutcome.REFUSED, group.getKey(), "The files "
                            + names + " carry the same number; keep one of them"));
                }
                continue;
            }
            for (final ArchiveEntry file : files) {
                final ReadResult result = reader.read(file.name(), file.bytes());
                switch (result) {
                    case ReadResult.Refused refused -> reports.put(file.name(), new FileReport(file.name(),
                            FileOutcome.REFUSED, group.getKey(), refused.line() > 0 ? refused.line() : null,
                            refused.reason(), List.of()));
                    case ReadResult.Read read -> {
                        final Decision decision = this.decide(project, template, reader, writer, read, points,
                                known, message, take);
                        reports.put(file.name(), decision.report());
                        if (decision.step() != null) {
                            steps.add(decision.step());
                        }
                        final FileOutcome outcome = decision.report().outcome();
                        if (decision.step() instanceof final Step.Revise revise) {
                            index.put(read.number(), new IndexWriter.Entry(read.number(), read.state(),
                                    revise.content()));
                        } else if (outcome == FileOutcome.CREATED) {
                            index.put(read.number(), new IndexWriter.Entry(read.number(), read.state(),
                                    read.content()));
                        }
                        if (outcome == FileOutcome.CREATED) {
                            highest = Math.max(highest, read.number());
                        }
                    }
                }
            }
        }
        final Map<String, byte[]> stored = this.store.files(project.id());
        for (final ArchiveEntry file : kept) {
            final String name = file.name();
            final List<String> notes = new ArrayList<>();
            if (format.index() != null && name.equals(format.index().file())) {
                final String text;
                try {
                    text = FileText.decode(file.bytes()).text();
                } catch (final FileProblem problem) {
                    reports.put(name, new FileReport(name, FileOutcome.REFUSED, null,
                            problem.line() > 0 ? problem.line() : null, problem.getMessage(), List.of()));
                    continue;
                }
                final IndexWriter indexWriter = new IndexWriter(writer, format.index());
                if (!indexWriter.merge(text, project.name(), indexWriter.table(List.copyOf(index.values())))
                        .equals(text)) {
                    notes.add("The index table does not match the proposals; exports write it anew from them");
                }
            }
            final byte[] before = stored.get(name);
            if (before != null && Arrays.equals(before, file.bytes())) {
                reports.put(name, new FileReport(name, FileOutcome.UNCHANGED, null, null, "", notes));
            } else {
                reports.put(name, new FileReport(name, FileOutcome.STORED, null, null, "", notes));
                steps.add(new Step.Keep(file));
            }
        }
        return new Plan(reports, steps, highest, byNumber.size(), layout.fileName(7, "Example"));
    }

    /**
     * Decides what a readable proposal file does.
     *
     * @param project  the locked project
     * @param template its template
     * @param reader   reads proposal files in the format
     * @param writer   writes proposals in the format
     * @param read     the file
     * @param points   the sync points by proposal
     * @param known    the known texts by proposal
     * @param message  what new versions change, possibly empty
     * @param take     the names of the files the person takes over the server's text in a conflict
     * @return the report and the step to write, if any
     */
    @NotNull
    private Decision decide(@NotNull final Project project,
                            @NotNull final TemplateDefinition template,
                            @NotNull final ProposalFileReader reader,
                            @NotNull final ProposalFileWriter writer,
                            @NotNull final ReadResult.Read read,
                            @NotNull final Map<UUID, SyncPoint> points,
                            @NotNull final Map<UUID, List<KnownText>> known,
                            @NotNull final String message,
                            @NotNull final Set<String> take) {
        final String name = read.name();
        final String hash = sha256(read.text());
        final Proposal proposal = this.proposals.lock(project.id(), read.number(), true).orElse(null);
        if (proposal == null) {
            return new Decision(report(name, FileOutcome.CREATED, read.number(), "", read.notes()),
                    new Step.Create(read, hash));
        }
        final ProposalContent current = this.currentContent(project, proposal);
        final SyncPoint point = points.get(proposal.id());
        final List<KnownText> texts = known.getOrDefault(proposal.id(), List.of());
        final String number = writer.layout().number(read.number());
        final String written = writer.write(read.number(), proposal.state(), current);
        final SyncPoint now = new SyncPoint(proposal.id(), name, hash, proposal.headRevision(),
                proposal.draftVersion(), proposal.state(), Instant.EPOCH);
        if (FileText.lineFeeds(written).equals(read.text())) {
            return new Decision(report(name, FileOutcome.UNCHANGED, read.number(), "", read.notes()),
                    point != null && point.sameAs(now) && known(texts, hash) ? null : new Step.Remember(now,
                            read.text()));
        }
        final KnownText exact = texts.stream().filter(text -> text.fileHash().equals(hash)).findFirst()
                .orElse(null);
        if (exact != null && exact.stillAt(proposal.headRevision(), proposal.draftVersion(), proposal.state())) {
            return new Decision(report(name, FileOutcome.UNCHANGED, read.number(), "", read.notes()),
                    point != null && point.sameAs(now) ? null : new Step.Remember(now, read.text()));
        }
        if (exact != null || (point != null && point.fileHash().equals(hash))) {
            return new Decision(report(name, FileOutcome.KEPT, read.number(), number + " changed on the server "
                    + "since this file was exported or imported, and the file did not; the proposal stays as it "
                    + "is. Export it again to update the file", read.notes()), null);
        }
        final ProposalContent shown = reader.read(writer.layout().fileName(read.number(), current.title()),
                written.getBytes(StandardCharsets.UTF_8)) instanceof final ReadResult.Read back ? back.content() : null;
        final PartMerge.Merged merged = PartMerge.merge(writer.layout(), current, shown, read.content());
        final boolean stateChanged = !read.state().equals(proposal.state());
        final List<Difference> differences = new ArrayList<>(merged.differences());
        if (stateChanged) {
            differences.add(new Difference(STATE_PART, template.requireState(read.state()).name(),
                    template.requireState(proposal.state()).name()));
        }
        final boolean drafted = proposal.headRevision() > 0 && !this.lookup.current(project, proposal.draft(),
                proposal.draftTemplateVersion()).equals(current);
        final String clash = clash(reader, writer, read, proposal, current, shown, merged,
                stateChanged, point, texts);
        if (drafted) {
            return new Decision(new FileReport(name, FileOutcome.CONFLICT, read.number(), null, number + " has "
                    + "draft changes on the server that are not published; publish or undo them, then import again",
                    read.notes(), differences, false), null);
        }
        final List<String> notes = new ArrayList<>(read.notes());
        if (clash != null) {
            if (!take.contains(name)) {
                return new Decision(new FileReport(name, FileOutcome.CONFLICT, read.number(), null, clash,
                        read.notes(), differences, true), null);
            }
            notes.add("Taken from the file over the server's text, which stays as the version before");
        }
        final boolean textChanged = !merged.changed().isEmpty();
        final TextPolicy policy = template.requireState(proposal.state()).text();
        final String stateName = template.requireState(proposal.state()).name();
        if (textChanged && policy == TextPolicy.FROZEN) {
            return new Decision(report(name, FileOutcome.REFUSED, read.number(), number + " is " + stateName
                    + ", whose text no longer changes; restore the file's text, or move the proposal to a state that "
                    + "allows changes first", read.notes()), null);
        }
        if (textChanged && policy == TextPolicy.AMENDMENT && message.isEmpty()) {
            return new Decision(report(name, FileOutcome.REFUSED, read.number(), number + " is " + stateName
                    + ", whose text changes only as amendments; import with a message that says what the new version "
                    + "amends", read.notes()), null);
        }
        merged.changed().forEach(part -> notes.add("The file changes " + part));
        if (textChanged && proposal.headRevision() == 0) {
            notes.add(number + " was never published: its draft is kept as version 1, and the file's text becomes "
                    + "version 2");
        }
        return new Decision(report(name, FileOutcome.REVISED, read.number(), describe(textChanged, stateChanged),
                notes), new Step.Revise(proposal, read, hash, merged.content(), textChanged));
    }

    /**
     * Tells why an edited file may undo a change made on the server, or that it cannot.
     *
     * <p>The file is an edit of some text the server handed out or took in, but which one is not written in it. A part
     * the file changes is safe only while every known text of the proposal agrees with the proposal in that part: then
     * the file changes it whatever text it was made from. A known text taken while the proposal was at the moment it
     * is at now agrees in every part without being read. The state is treated as one more part. A proposal without
     * known texts falls back to the sync point of its last import; one without either was never exported or imported
     * here, so nothing tells what the file was made from.
     *
     * @param reader       reads proposal files in the format
     * @param writer       writes proposals in the format
     * @param read         the file
     * @param proposal     the locked proposal
     * @param current      its newest version under the current template
     * @param shown        that version as an export shows it, read back, or {@code null}
     * @param merged       the file merged into that version
     * @param stateChanged whether the file names another state
     * @param point        the sync point of the last import, or {@code null}
     * @param texts        the known texts of the proposal
     * @return the reason of the clash, a sentence that says what to do; {@code null} if the file may change the
     *         proposal
     */
    @Nullable
    private static String clash(@NotNull final ProposalFileReader reader,
                                @NotNull final ProposalFileWriter writer,
                                @NotNull final ReadResult.Read read,
                                @NotNull final Proposal proposal,
                                @NotNull final ProposalContent current,
                                @Nullable final ProposalContent shown,
                                @NotNull final PartMerge.Merged merged,
                                final boolean stateChanged,
                                @Nullable final SyncPoint point,
                                @NotNull final List<KnownText> texts) {
        final String number = writer.layout().number(read.number());
        final String choose = "compare both sides and take the file, or leave it out to keep the server's text";
        if (texts.isEmpty()) {
            if (point == null) {
                return number + " exists here, says something else and was never exported from or imported into "
                        + "this server, so nothing tells which side is newer; " + choose;
            }
            final boolean serverChanged = proposal.headRevision() != point.revision()
                    || proposal.draftVersion() != point.draftVersion() || !proposal.state().equals(point.state());
            return serverChanged ? number + " changed both in the file and on the server since the last import; "
                    + choose : null;
        }
        final Set<String> moved = new HashSet<>();
        boolean stateMoved = false;
        for (final KnownText text : texts) {
            if (text.stillAt(proposal.headRevision(), proposal.draftVersion(), proposal.state())) {
                // Nothing changed here since this text: whatever it says, the proposal says it still. Its form may
                // be one the format no longer reads, after a change of the format.
                continue;
            }
            final ReadResult result = reader.read(read.name(), text.text().getBytes(StandardCharsets.UTF_8));
            if (!(result instanceof final ReadResult.Read earlier)) {
                return number + " was exported in a form this server no longer reads, so it cannot tell what the "
                        + "file changes; " + choose;
            }
            moved.addAll(PartMerge.merge(writer.layout(), current, shown, earlier.content()).changed());
            stateMoved |= !text.state().equals(proposal.state());
        }
        final List<String> undone = new ArrayList<>(merged.changed());
        undone.retainAll(moved);
        if (stateChanged && stateMoved) {
            undone.add(STATE_PART);
        }
        if (undone.isEmpty()) {
            return null;
        }
        return number + " changed here after an export or import the file may come from, in " + String.join(", ",
                undone) + "; taking the file would undo that, so " + choose;
    }

    /**
     * Tells whether a text is among the known texts.
     *
     * @param texts the known texts of a proposal
     * @param hash  the SHA-256 of the text
     * @return whether it is known
     */
    private static boolean known(@NotNull final List<KnownText> texts, @NotNull final String hash) {
        return texts.stream().anyMatch(text -> text.fileHash().equals(hash));
    }

    /**
     * Writes one step of an import.
     *
     * @param project the locked project
     * @param owner   who imports
     * @param now     the time of the import
     * @param step    the step
     * @param message what new versions change, possibly empty
     */
    private void apply(@NotNull final Project project,
                       @NotNull final Actor owner,
                       @NotNull final Instant now,
                       @NotNull final Step step,
                       @NotNull final String message) {
        final int templateVersion = project.templateVersion();
        switch (step) {
            case Step.Create create -> {
                final ReadResult.Read read = create.read();
                final String note = IMPORTED_FROM + read.name();
                final ProposalContent content = read.content();
                final Proposal proposal = new Proposal(UUID.randomUUID(), project.id(), read.number(),
                        content.title(), read.state(), now, 0, content, templateVersion, 1, now, owner.person(), now,
                        owner.person());
                this.proposals.insert(proposal);
                this.revisions.insert(new Revision(proposal.id(), 1, templateVersion, content, versionMessage(message,
                        note), owner, now));
                this.proposals.setHead(proposal.id(), 1, content.title());
                this.trail.append(proposal.id(), new TrailEntry(0, TrailKind.CREATED, now, owner, null, read.state(),
                        note, 1, templateVersion, List.of()));
                this.store.saveSyncPoint(new SyncPoint(proposal.id(), read.name(), create.hash(), 1, 1,
                        read.state(), now));
                this.store.rememberTexts(List.of(new KnownText(proposal.id(), create.hash(), read.text(), 1, 1,
                        read.state())), now);
            }
            case Step.Revise revise -> {
                final Proposal proposal = revise.proposal();
                final ReadResult.Read read = revise.read();
                final String note = IMPORTED_FROM + read.name();
                int head = proposal.headRevision();
                long draftVersion = proposal.draftVersion();
                if (revise.textChanged()) {
                    if (head == 0) {
                        // The draft of a proposal never published is the only copy of its text: it is kept as a
                        // version of its own before the file's text replaces it, in the name of who wrote it last.
                        head++;
                        this.revisions.insert(new Revision(proposal.id(), head, proposal.draftTemplateVersion(),
                                proposal.draft(), DRAFT_BEFORE + read.name(), Actor.person(proposal.draftUpdatedBy()),
                                now));
                    }
                    head++;
                    final ProposalContent content = revise.content();
                    this.revisions.insert(new Revision(proposal.id(), head, templateVersion, content,
                            versionMessage(message, note), owner, now));
                    final OptionalLong saved = this.proposals.saveDraft(proposal.id(), draftVersion, content,
                            templateVersion, content.title(), now, owner.person());
                    draftVersion = saved.orElseThrow(() -> new IllegalStateException("The draft of a locked "
                            + "proposal changed during the import"));
                    this.proposals.setHead(proposal.id(), head, content.title());
                }
                if (!read.state().equals(proposal.state())) {
                    this.proposals.setState(proposal.id(), read.state(), now);
                    this.trail.append(proposal.id(), new TrailEntry(0, TrailKind.IMPORTED, now, owner,
                            proposal.state(), read.state(), note, head, templateVersion, this.held(proposal, head)));
                }
                this.store.saveSyncPoint(new SyncPoint(proposal.id(), read.name(), revise.hash(), head, draftVersion,
                        read.state(), now));
                this.store.rememberTexts(List.of(new KnownText(proposal.id(), revise.hash(), read.text(), head,
                        draftVersion, read.state())), now);
            }
            case Step.Remember remember -> {
                final SyncPoint point = remember.point();
                this.store.saveSyncPoint(new SyncPoint(point.proposal(), point.fileName(), point.fileHash(),
                        point.revision(), point.draftVersion(), point.state(), now));
                this.store.rememberTexts(List.of(new KnownText(point.proposal(), point.fileHash(), remember.text(),
                        point.revision(), point.draftVersion(), point.state())), now);
            }
            case Step.Keep keep -> this.store.saveFile(project.id(), keep.file().name(), keep.file().bytes(), now,
                    owner);
        }
    }

    /**
     * Returns the concerns and objections held on a version, as a trail entry records them.
     *
     * @param proposal the proposal
     * @param head     the version
     * @return the held positions, ordered by person; empty before the first version
     */
    @NotNull
    private List<HeldPosition> held(@NotNull final Proposal proposal, final int head) {
        if (head == 0) {
            return List.of();
        }
        return this.positions.list(proposal.id(), head).stream().filter(position -> position.stance()
                != Stance.SUPPORT).map(position -> new HeldPosition(position.actor().person(), position.stance(),
                position.revision())).toList();
    }

    /**
     * Returns a proposal's text as files show it: its newest version, or its draft before the first version, under
     * the current template.
     *
     * @param project  the project
     * @param proposal the proposal
     * @return the text
     */
    @NotNull
    private ProposalContent currentContent(@NotNull final Project project, @NotNull final Proposal proposal) {
        if (proposal.headRevision() == 0) {
            return this.lookup.current(project, proposal.draft(), proposal.draftTemplateVersion());
        }
        final Revision head = this.revisions.find(proposal.id(), proposal.headRevision()).orElseThrow(() ->
                new IllegalStateException("A proposal lost its version " + proposal.headRevision()));
        return this.lookup.current(project, head.content(), head.templateVersion());
    }

    /**
     * Returns a project's format, stored or derived.
     *
     * @param project the project
     * @return the format and whether it fits the template
     */
    @NotNull
    private FormatView view(@NotNull final Project project) {
        final TemplateDefinition template = this.lookup.template(project);
        final ExchangeFormat stored = this.store.findFormat(project.id()).orElse(null);
        final ExchangeFormat format = stored != null ? stored : ExchangeFormats.derive(template,
                project.numberPrefix());
        return new FormatView(format, stored != null, ExchangeFormatValidator.validate(format, template,
                project.numberPrefix()), stored == null ? null : this.store.formatAuthor(project.id()).orElse(null));
    }

    /**
     * Returns the layout of a project's files, refusing a format that no longer fits the template.
     *
     * @param project the project
     * @return the layout
     * @throws ApiException {@code 422} if the format does not fit the template
     */
    @NotNull
    private FileLayout layout(@NotNull final Project project) {
        final FormatView view = this.view(project);
        if (!view.problems().isEmpty()) {
            throw ApiException.invalid(ProblemType.EXCHANGE_FORMAT_INVALID, "The exchange format no longer fits the "
                    + "template: " + String.join("; ", view.problems()) + "; change the format to fit it")
                    .with("problems", view.problems());
        }
        return new FileLayout(view.format(), this.lookup.template(project), project.numberPrefix(),
                project.numberWidth());
    }

    /**
     * Returns the message of a version an import writes.
     *
     * @param message what the version changes, possibly empty
     * @param note    where it comes from, {@code import:NAME}
     * @return the note alone, or the message with the note in parentheses
     */
    @NotNull
    private static String versionMessage(@NotNull final String message, @NotNull final String note) {
        return message.isEmpty() ? note : message + " (" + note + ")";
    }

    /**
     * Warns about field values that equal their row's empty text, which an import reads as empty.
     *
     * @param layout   the project's layout
     * @param number   the proposal number
     * @param content  its text
     * @param warnings collects the warnings
     */
    private static void emptyLooking(@NotNull final FileLayout layout,
                                     final int number,
                                     @NotNull final ProposalContent content,
                                     @NotNull final List<String> warnings) {
        for (final ValueMapping row : layout.format().header()) {
            if (row.source() == ValueSource.FIELD && !row.empty().isEmpty()
                    && content.field(Objects.requireNonNull(row.field())).equals(row.empty())) {
                warnings.add(layout.fileName(number, content.title()) + ": " + row.label() + " is \"" + row.empty()
                        + "\", which is also what the file writes for no value; an import reads it as empty and "
                        + "keeps the stored value, so this value cannot be changed through the file");
            }
        }
    }

    /**
     * Warns when an import could not take an exported archive.
     *
     * @param files    the files
     * @param zip      the archive
     * @param warnings collects the warnings
     */
    private static void beyondLimits(@NotNull final List<ArchiveEntry> files,
                                     @NotNull final byte[] zip,
                                     @NotNull final List<String> warnings) {
        final ArchiveLimits limits = ArchiveLimits.IMPORT;
        if (files.size() > limits.entries()) {
            warnings.add("The archive holds " + files.size() + " files; an import takes at most " + limits.entries()
                    + " at once, so import it in parts");
        }
        long total = 0;
        for (final ArchiveEntry file : files) {
            total += file.size();
            if (file.size() > limits.entryBytes()) {
                warnings.add("The file " + file.name() + " has " + file.size() + " bytes; an import takes files of at "
                        + "most " + limits.entryBytes() + " bytes");
            }
        }
        if (total > limits.totalBytes()) {
            warnings.add("The files hold " + total + " bytes; an import takes at most " + limits.totalBytes()
                    + " bytes at once, so import them in parts");
        }
        if (zip.length > BodyLimitFilter.LIMIT) {
            warnings.add("The archive has " + zip.length + " bytes; an import takes at most " + BodyLimitFilter.LIMIT
                    + " bytes in one request, so import it in parts");
        }
    }

    /**
     * Says what a revising file changes.
     *
     * @param text  whether the text changes
     * @param state whether the state changes
     * @return the sentence
     */
    @NotNull
    private static String describe(final boolean text, final boolean state) {
        if (text && state) {
            return "The file's text becomes a new version and its state the proposal's state";
        }
        return text ? "The file's text becomes a new version" : "The file's state becomes the proposal's state";
    }

    /**
     * Makes a report without a line.
     *
     * @param name    the file name
     * @param outcome the outcome
     * @param number  the proposal number, or {@code null}
     * @param reason  the reason
     * @return the report
     */
    @NotNull
    private static FileReport report(@NotNull final String name,
                                     @NotNull final FileOutcome outcome,
                                     @Nullable final Integer number,
                                     @NotNull final String reason) {
        return new FileReport(name, outcome, number, null, reason, List.of());
    }

    /**
     * Makes a report without a line, with notes.
     *
     * @param name    the file name
     * @param outcome the outcome
     * @param number  the proposal number
     * @param reason  the reason
     * @param notes   the notes
     * @return the report
     */
    @NotNull
    private static FileReport report(@NotNull final String name,
                                     @NotNull final FileOutcome outcome,
                                     final int number,
                                     @NotNull final String reason,
                                     @NotNull final List<String> notes) {
        return new FileReport(name, outcome, number, null, reason, notes);
    }

    /**
     * Hashes a file's text.
     *
     * @param text the text, with line feeds
     * @return the SHA-256 of its UTF-8 bytes in lower-case hex
     */
    @NotNull
    static String sha256(@NotNull final String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(
                    StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java platform has SHA-256", exception);
        }
    }

    /**
     * What an import found, before it writes.
     *
     * @param reports the report of every file, by name
     * @param steps   what to write, in order
     * @param highest       the highest number of a created proposal, or 0
     * @param proposalFiles how many numbers proposal files carry
     * @param example       an example of a proposal file name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Plan(@NotNull Map<String, FileReport> reports, @NotNull List<Step> steps, int highest,
                        int proposalFiles, @NotNull String example) {
    }

    /**
     * What one proposal file does.
     *
     * @param report the file's report
     * @param step   what to write, or {@code null} for nothing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Decision(@NotNull FileReport report, @Nullable Step step) {
    }

    /**
     * One write of an import.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Step {

        /**
         * Creates a proposal from a file.
         *
         * @param read the file
         * @param hash the hash of its text
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Create(@NotNull ReadResult.Read read, @NotNull String hash) implements Step {
        }

        /**
         * Takes a changed file's text, state or both into its proposal.
         *
         * @param proposal    the locked proposal
         * @param read        the file
         * @param hash        the hash of its text
         * @param content     the stored text with the parts the file changes
         * @param textChanged whether the text makes a new version
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Revise(@NotNull Proposal proposal, @NotNull ReadResult.Read read, @NotNull String hash,
                      @NotNull ProposalContent content, boolean textChanged) implements Step {
        }

        /**
         * Records that a proposal and its file agree.
         *
         * @param point the sync point; its time is replaced by the import's
         * @param text  the file text with LF line endings, remembered as a known text
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Remember(@NotNull SyncPoint point, @NotNull String text) implements Step {
        }

        /**
         * Keeps the index file or a companion.
         *
         * @param file the file
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Keep(@NotNull ArchiveEntry file) implements Step {
        }
    }
}
