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


package de.splatgames.aether.proposals.server.proposal;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.content.ContentRules;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.diff.ProposalDiff;
import de.splatgames.aether.proposals.server.proposal.diff.ProposalDiffer;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.revision.RevisionRepository;
import de.splatgames.aether.proposals.server.proposal.revision.VersionListener;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailRepository;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TextPolicy;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates proposals, keeps their shared draft and publishes versions of it.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Every proposal gets the next number of its project; a number is never given twice, even under parallel
 *       creation.</li>
 *   <li>A draft save names the save count it started from and the template version it was written for. If either
 *       moved on, the save is refused ({@link ProblemType#VERSION_CONFLICT} or {@link ProblemType#TEMPLATE_CHANGED})
 *       and nothing is written: a stale save never overwrites someone else's text.</li>
 *   <li>A publish names the draft save count it publishes, so what is published is exactly what the publisher saw.
 *       Every publish writes a full, immutable snapshot with the next version number.</li>
 *   <li>Only authors and the project owner edit and publish, and only while the state's text policy allows it.</li>
 *   <li>Text written for an older template version is shown in the current version's shape; nothing in it is lost,
 *       parts the template retired are kept as retired text.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * The service is thread-safe. Writes to one proposal are serialized by a row lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProposalService {

    /**
     * The longest publish message, in characters.
     */
    public static final int MESSAGE_LENGTH = 2_000;

    /**
     * The most proposals a page holds.
     */
    public static final int PAGE_LIMIT = 200;

    /**
     * Finds proposals and answers role and template questions.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Stores projects and their counters.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Stores proposals.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Stores published versions.
     */
    @NotNull
    private final RevisionRepository revisions;

    /**
     * Stores the decision trail.
     */
    @NotNull
    private final TrailRepository trail;

    /**
     * Runs the writes in transactions.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Take part in every published version.
     */
    @NotNull
    private final Iterable<VersionListener> listeners;

    /**
     * Creates the service; Spring calls it, with the application's clock if one is defined and the system clock in
     * UTC otherwise.
     *
     * @param lookup       finds proposals
     * @param projects     stores projects
     * @param proposals    stores proposals
     * @param revisions    stores versions
     * @param trail        stores the trail
     * @param transactions runs the writes in transactions
     * @param clock        the application's clock, if any
     * @param listeners    take part in every published version
     */
    @Autowired
    public ProposalService(@NotNull final ProposalLookup lookup,
                           @NotNull final ProjectRepository projects,
                           @NotNull final ProposalRepository proposals,
                           @NotNull final RevisionRepository revisions,
                           @NotNull final TrailRepository trail,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final ObjectProvider<Clock> clock,
                           @NotNull final ObjectProvider<VersionListener> listeners) {
        this(lookup, projects, proposals, revisions, trail, transactions, clock.getIfAvailable(Clock::systemUTC),
                listeners);
    }

    /**
     * Creates the service with a given clock and no listener.
     *
     * @param lookup       finds proposals
     * @param projects     stores projects
     * @param proposals    stores proposals
     * @param revisions    stores versions
     * @param trail        stores the trail
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProposalService(@NotNull final ProposalLookup lookup,
                           @NotNull final ProjectRepository projects,
                           @NotNull final ProposalRepository proposals,
                           @NotNull final RevisionRepository revisions,
                           @NotNull final TrailRepository trail,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final Clock clock) {
        this(lookup, projects, proposals, revisions, trail, transactions, clock, List.of());
    }

    /**
     * Creates the service with a given clock.
     *
     * @param lookup       finds proposals
     * @param projects     stores projects
     * @param proposals    stores proposals
     * @param revisions    stores versions
     * @param trail        stores the trail
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @param listeners    take part in every published version; iterated anew at each version, so a list may still
     *                     grow
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProposalService(@NotNull final ProposalLookup lookup,
                           @NotNull final ProjectRepository projects,
                           @NotNull final ProposalRepository proposals,
                           @NotNull final RevisionRepository revisions,
                           @NotNull final TrailRepository trail,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final Clock clock,
                           @NotNull final Iterable<VersionListener> listeners) {
        this.listeners = Objects.requireNonNull(listeners, "listeners");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.trail = Objects.requireNonNull(trail, "trail");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Creates a proposal in the template's first state with a draft holding the title and group; the actor becomes
     * its first author.
     *
     * @param actor who creates it, or {@code null}
     * @param key   the project key
     * @param title the title
     * @param group the group key, or {@code null}
     * @return the proposal
     * @throws ApiException {@code 404}, {@code 401}/{@code 403}, {@code 422} with {@link ProblemType#CONTENT_INVALID}
     *                      for an invalid title or group
     */
    @NotNull
    public Located create(@Nullable final Actor actor,
                          @NotNull final String key,
                          @NotNull final String title,
                          @Nullable final String group) {
        this.lookup.project(actor, key, ProposalAction.CREATE_PROPOSAL);
        final Actor creator = ProposalLookup.signedIn(actor);
        final ProposalContent content = new ProposalContent(title.strip(), group, null, null, null);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project locked = this.lookup.lockProject(creator, key, ProposalAction.CREATE_PROPOSAL);
            final TemplateDefinition template = this.lookup.template(locked);
            requireValid(template, content);
            final Instant now = this.clock.instant();
            final int number = this.projects.takeNumber(locked.id());
            final Proposal proposal = new Proposal(UUID.randomUUID(), locked.id(), number, content.title(),
                    template.initialState().key(), now, 0, content, locked.templateVersion(), 1, now,
                    creator.person(), now, creator.person());
            this.proposals.insert(proposal);
            this.trail.append(proposal.id(), new TrailEntry(0, TrailKind.CREATED, now, creator, null,
                    proposal.state(), "", null, locked.templateVersion(), List.of()));
            return new Located(locked, proposal);
        }));
    }

    /**
     * Lists a page of the proposals of a project, highest number first. Numbers are never reused and proposals are
     * never deleted, so a page continues exactly where the previous one ended, even while proposals are created.
     *
     * @param actor who asks, or {@code null}
     * @param key   the project key
     * @param below only proposals with a lower number than this, or {@code null} to start at the highest
     * @param limit the most proposals on the page, 1 to {@value #PAGE_LIMIT}
     * @return the page
     * @throws ApiException {@code 404} if the project is missing or hidden; {@code 422} for a limit out of range
     */
    @NotNull
    public ProposalPage page(@Nullable final Actor actor,
                             @NotNull final String key,
                             @Nullable final Integer below,
                             final int limit) {
        if (limit < 1 || limit > PAGE_LIMIT) {
            throw ApiException.invalid("The limit must be between 1 and " + PAGE_LIMIT);
        }
        final Project project = this.lookup.project(actor, key, ProposalAction.READ);
        final List<Proposal> found = this.proposals.page(project.id(), below, limit + 1,
                this.lookup.sight(actor, project));
        final List<Located> items = found.stream().limit(limit).map(proposal -> new Located(project, proposal))
                .toList();
        return new ProposalPage(items, found.size() > limit ? items.getLast().proposal().number() : null);
    }

    /**
     * Returns the authors of a proposal.
     *
     * @param located the proposal
     * @return the authors in the order they joined
     */
    @NotNull
    @Unmodifiable
    public List<PersonId> authors(@NotNull final Located located) {
        return this.proposals.authors(located.proposal().id());
    }

    /**
     * Returns the draft in the shape of the current template.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @return the draft
     * @throws ApiException {@code 404} if the proposal is missing or hidden, or the actor is neither one of its
     *                      authors nor someone who sees the project's unpublished texts
     */
    @NotNull
    public DraftView draft(@Nullable final Actor actor, @NotNull final String key, final int number) {
        return this.view(this.lookup.findDraft(actor, key, number));
    }

    /**
     * Saves the draft.
     *
     * @param actor  who saves, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param edit   the complete editable text and the versions it was written against
     * @return the saved draft with its new save count
     * @throws ApiException {@code 404}; {@code 401}/{@code 403} if the actor may not edit or is neither an author nor
     *                      the owner; {@code 409} with {@link ProblemType#TEXT_FROZEN} if the state freezes the text,
     *                      with {@link ProblemType#VERSION_CONFLICT} if someone saved since, with
     *                      {@link ProblemType#TEMPLATE_CHANGED} if the template moved on; {@code 422} with
     *                      {@link ProblemType#SECTION_TOO_LONG} for a section over
     *                      {@value ContentRules#SECTION_LENGTH} characters, with
     *                      {@link ProblemType#CONTENT_INVALID} for text that breaks the template's rules
     */
    @NotNull
    public DraftView saveDraft(@Nullable final Actor actor,
                               @NotNull final String key,
                               final int number,
                               @NotNull final DraftEdit edit) {
        Objects.requireNonNull(edit, "edit");
        final Located found = this.lookup.find(actor, key, number, ProposalAction.EDIT_PROPOSAL);
        final Actor editor = ProposalLookup.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Located located = this.lookup.lock(editor, found.project(), number, true,
                    ProposalAction.EDIT_PROPOSAL);
            final Proposal proposal = located.proposal();
            final TemplateDefinition template = this.requireWriter(located, editor);
            requireTextPolicy(template, proposal, false);
            requireDraftVersion(proposal, edit.draftVersion());
            if (edit.templateVersion() != located.project().templateVersion()) {
                throw ApiException.conflict(ProblemType.TEMPLATE_CHANGED, "The template is at version "
                        + located.project().templateVersion() + "; reload the draft and apply the change again")
                        .with("currentTemplateVersion", located.project().templateVersion());
            }
            final ProposalContent stored = this.lookup.current(located.project(), proposal.draft(),
                    proposal.draftTemplateVersion());
            final ProposalContent next = stored.withEditable(edit.title().strip(), edit.group(), edit.fields(),
                    edit.sections());
            requireValid(template, next);
            final Instant now = this.clock.instant();
            final String title = proposal.headRevision() == 0 ? next.title() : proposal.title();
            final OptionalLong saved = this.proposals.saveDraft(proposal.id(), edit.draftVersion(), next,
                    located.project().templateVersion(), title, now, editor.person());
            if (saved.isEmpty()) {
                throw versionConflict(proposal.draftVersion());
            }
            final Proposal after = new Proposal(proposal.id(), proposal.project(), proposal.number(), title,
                    proposal.state(), proposal.stateEnteredAt(), proposal.headRevision(), next,
                    located.project().templateVersion(), saved.getAsLong(), now, editor.person(),
                    proposal.createdAt(), proposal.createdBy());
            return new DraftView(new Located(located.project(), after), next, located.project().templateVersion(),
                    saved.getAsLong(), now, editor.person());
        }));
    }

    /**
     * Publishes the draft as the next version.
     *
     * @param actor        who publishes, or {@code null}
     * @param key          the project key
     * @param number       the proposal number
     * @param draftVersion the draft save count the publisher saw
     * @param message      what the version changes; required while the state's text policy is
     *                     {@link TextPolicy#AMENDMENT}, at most {@value #MESSAGE_LENGTH} characters
     * @return the new version
     * @throws ApiException {@code 404}; {@code 401}/{@code 403} as for {@link #saveDraft}; {@code 409} with
     *                      {@link ProblemType#TEXT_FROZEN}, {@link ProblemType#VERSION_CONFLICT} or
     *                      {@link ProblemType#NOTHING_TO_PUBLISH}; {@code 422} for a missing or too long message or a
     *                      text that breaks the template's rules
     */
    @NotNull
    public Revision publish(@Nullable final Actor actor,
                            @NotNull final String key,
                            final int number,
                            final long draftVersion,
                            @Nullable final String message) {
        final String note = message == null ? "" : message.strip();
        if (note.length() > MESSAGE_LENGTH || note.indexOf('\0') >= 0) {
            throw ApiException.invalid("The message must have at most " + MESSAGE_LENGTH + " characters and no NUL "
                    + "character");
        }
        final Located found = this.lookup.find(actor, key, number, ProposalAction.EDIT_PROPOSAL);
        final Actor publisher = ProposalLookup.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Located located = this.lookup.lock(publisher, found.project(), number, true,
                    ProposalAction.EDIT_PROPOSAL);
            final Proposal proposal = located.proposal();
            final TemplateDefinition template = this.requireWriter(located, publisher);
            final TextPolicy policy = requireTextPolicy(template, proposal, true);
            if (policy == TextPolicy.AMENDMENT && note.isEmpty()) {
                throw ApiException.invalid(ProblemType.MESSAGE_REQUIRED, "The proposal is "
                        + template.requireState(proposal.state()).name()
                        + "; a new version needs a message that says what it amends");
            }
            requireDraftVersion(proposal, draftVersion);
            final Project project = located.project();
            final ProposalContent content = this.lookup.current(project, proposal.draft(),
                    proposal.draftTemplateVersion());
            requireValid(template, content);
            if (proposal.headRevision() > 0) {
                final Revision head = this.requireRevision(located, proposal.headRevision());
                if (this.lookup.current(project, head.content(), head.templateVersion()).equals(content)) {
                    throw ApiException.conflict(ProblemType.NOTHING_TO_PUBLISH, "The draft is the same as version "
                            + head.number() + "; change it before publishing");
                }
            }
            final Revision revision = new Revision(proposal.id(), proposal.headRevision() + 1,
                    project.templateVersion(), content, note, publisher, this.clock.instant());
            this.revisions.insert(revision);
            this.proposals.setHead(proposal.id(), revision.number(), content.title());
            for (final VersionListener listener : this.listeners) {
                listener.published(located, revision);
            }
            return revision;
        }));
    }

    /**
     * Lists the published versions.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @return the versions, oldest first, each as stored
     * @throws ApiException {@code 404} if the proposal is missing or hidden
     */
    @NotNull
    @Unmodifiable
    public List<Revision> revisions(@Nullable final Actor actor, @NotNull final String key, final int number) {
        return this.revisions.list(this.lookup.find(actor, key, number, ProposalAction.READ).proposal().id());
    }

    /**
     * Returns a published version.
     *
     * @param actor    who asks, or {@code null}
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version number
     * @return the version and the proposal it belongs to
     * @throws ApiException {@code 404} if the proposal or version is missing or hidden
     */
    @NotNull
    public PublishedVersion revision(@Nullable final Actor actor,
                                     @NotNull final String key,
                                     final int number,
                                     final int revision) {
        final Located located = this.lookup.find(actor, key, number, ProposalAction.READ);
        final Revision found = this.requireRevision(located, revision);
        return new PublishedVersion(located, found, this.lookup.template(located.project(), found.templateVersion()));
    }

    /**
     * Compares two published versions. Both texts are first brought to the current template, so sections that were
     * renamed in between line up.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param from   the older version
     * @param to     the newer version
     * @return the differences
     * @throws ApiException {@code 404} if the proposal or a version is missing or hidden, {@code 422} if {@code from}
     *                      is not below {@code to}
     */
    @NotNull
    public ProposalDiff diff(@Nullable final Actor actor,
                             @NotNull final String key,
                             final int number,
                             final int from,
                             final int to) {
        if (from >= to) {
            throw ApiException.invalid("The older version (" + from + ") must come before the newer one (" + to
                    + ")");
        }
        final Located located = this.lookup.find(actor, key, number, ProposalAction.READ);
        final Project project = located.project();
        final Revision before = this.requireRevision(located, from);
        final Revision after = this.requireRevision(located, to);
        return ProposalDiffer.diff(this.lookup.template(project), from,
                this.lookup.current(project, before.content(), before.templateVersion()), to,
                this.lookup.current(project, after.content(), after.templateVersion()));
    }

    /**
     * Builds the draft view of a proposal.
     *
     * @param located the proposal
     * @return the draft under the current template
     */
    @NotNull
    private DraftView view(@NotNull final Located located) {
        final Proposal proposal = located.proposal();
        return new DraftView(located, this.lookup.current(located.project(), proposal.draft(),
                proposal.draftTemplateVersion()), located.project().templateVersion(), proposal.draftVersion(),
                proposal.draftUpdatedAt(), proposal.draftUpdatedBy());
    }

    /**
     * Requires the actor to be an author of the proposal or the project's owner.
     *
     * @param located the proposal
     * @param actor   the actor
     * @return the current template
     * @throws ApiException {@code 403} otherwise
     */
    @NotNull
    private TemplateDefinition requireWriter(@NotNull final Located located, @NotNull final Actor actor) {
        final Set<TransitionRole> roles = this.lookup.roles(located.project(), located.proposal().id(), actor);
        if (!roles.contains(TransitionRole.AUTHOR) && !roles.contains(TransitionRole.OWNER)) {
            throw ApiException.forbidden(ProblemType.NOT_A_WRITER, "Only the authors of " + located.displayNumber()
                    + " and the owner of the project may change its text");
        }
        return this.lookup.template(located.project());
    }

    /**
     * Requires the current state to let the text change.
     *
     * @param template the current template
     * @param proposal the proposal
     * @param publish  {@code true} for a publish, {@code false} for a draft save
     * @return the state's text policy
     * @throws ApiException {@code 409} with {@link ProblemType#TEXT_FROZEN} if the state freezes the text
     */
    @NotNull
    private static TextPolicy requireTextPolicy(@NotNull final TemplateDefinition template,
                                                @NotNull final Proposal proposal,
                                                final boolean publish) {
        final TextPolicy policy = template.requireState(proposal.state()).text();
        if (policy == TextPolicy.FROZEN) {
            throw ApiException.conflict(ProblemType.TEXT_FROZEN, "The proposal is "
                    + template.requireState(proposal.state()).name() + "; its text can no longer "
                    + (publish ? "get new versions" : "be edited"));
        }
        return policy;
    }

    /**
     * Requires the draft's save count to be the one the change started from.
     *
     * @param proposal the locked proposal
     * @param expected the save count the change started from
     * @throws ApiException {@code 409} with {@link ProblemType#VERSION_CONFLICT} otherwise
     */
    private static void requireDraftVersion(@NotNull final Proposal proposal, final long expected) {
        if (proposal.draftVersion() != expected) {
            throw versionConflict(proposal.draftVersion());
        }
    }

    /**
     * Returns the refusal of a stale draft save.
     *
     * @param current the current save count
     * @return {@code 409} with {@link ProblemType#VERSION_CONFLICT} and the current count
     */
    @NotNull
    private static ApiException versionConflict(final long current) {
        return ApiException.conflict(ProblemType.VERSION_CONFLICT, "Someone saved the draft since you loaded it; "
                + "reload it, it is at save " + current + ", and apply your change again")
                .with("currentVersion", current);
    }

    /**
     * Requires a text to follow the template's rules.
     *
     * @param template the template
     * @param content  the text
     * @throws ApiException {@code 422} with {@link ProblemType#SECTION_TOO_LONG}, the sections and the limit if a
     *                      section is too long; with {@link ProblemType#CONTENT_INVALID} and the problems otherwise
     */
    private static void requireValid(@NotNull final TemplateDefinition template,
                                     @NotNull final ProposalContent content) {
        final List<String> tooLong = ContentRules.tooLong(content);
        if (!tooLong.isEmpty()) {
            throw ApiException.invalid(ProblemType.SECTION_TOO_LONG, "A section holds at most "
                    + ContentRules.SECTION_LENGTH + " characters; shorten " + String.join(", ", tooLong))
                    .with("sections", tooLong).with("limit", ContentRules.SECTION_LENGTH);
        }
        final List<String> problems = ContentRules.check(template, content);
        if (!problems.isEmpty()) {
            throw ApiException.invalid(ProblemType.CONTENT_INVALID, String.join("; ", problems))
                    .with("problems", problems);
        }
    }

    /**
     * Finds a published version.
     *
     * @param located  the proposal
     * @param revision the version number
     * @return the version
     * @throws ApiException {@code 404} with {@link ProblemType#VERSION_NOT_FOUND} if there is none
     */
    @NotNull
    private Revision requireRevision(@NotNull final Located located, final int revision) {
        return this.revisions.find(located.proposal().id(), revision).orElseThrow(() -> ApiException.notFound(
                ProblemType.VERSION_NOT_FOUND, located.displayNumber() + " has no version " + revision));
    }
}
