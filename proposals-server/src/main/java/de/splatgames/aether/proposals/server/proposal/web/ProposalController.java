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


package de.splatgames.aether.proposals.server.proposal.web;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.platform.markdown.MarkdownRenderer;
import de.splatgames.aether.proposals.server.platform.markdown.RenderedMarkdown;
import de.splatgames.aether.proposals.server.platform.markdown.UnrenderableMarkdownException;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.Newest;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.DraftView;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalPage;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalService;
import de.splatgames.aether.proposals.server.proposal.PublishedVersion;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.diff.ProposalDiff;
import de.splatgames.aether.proposals.server.proposal.position.Position;
import de.splatgames.aether.proposals.server.proposal.position.PositionService;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.AskDeclineBody;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.AskView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.CodeBlockView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.DraftBody;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.DraftEditBody;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.FieldValue;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.NewProposalBody;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.PositionBody;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.PositionView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.ProposalPageView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.ProposalView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.PublishBody;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.RevisionSummaryView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.RevisionView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.SectionText;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.StateChangeBody;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.SummaryView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.TransitionView;
import de.splatgames.aether.proposals.server.proposal.workflow.StateService;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TransitionOption;
import de.splatgames.aether.proposals.server.proposal.workflow.TransitionVerdict;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The REST API of proposals.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Proposals", description = "Proposals are numbered per project, written as one shared draft and "
        + "published as immutable, numbered versions. They move through the template's states under its rules; "
        + "every move is kept in a decision trail. People take a position (support, concern, objection) on the "
        + "newest version.")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}/proposals", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProposalController {

    /**
     * The answer for a project or proposal that is missing or hidden.
     */
    private static final String MISSING = "There is no such project or proposal, or the asker may not read it.";

    /**
     * Creates, edits and publishes proposals.
     */
    @NotNull
    private final ProposalService proposals;

    /**
     * Changes states and keeps the trail.
     */
    @NotNull
    private final StateService states;

    /**
     * Keeps positions.
     */
    @NotNull
    private final PositionService positions;

    /**
     * Finds proposals and their roles.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Renders Markdown.
     */
    @NotNull
    private final MarkdownRenderer markdown;

    /**
     * Tells who asks.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Runs each read in one snapshot, so that a change committed in between never mixes into it.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Creates the controller.
     *
     * @param proposals creates, edits and publishes proposals
     * @param states    changes states
     * @param positions keeps positions
     * @param lookup    finds proposals and their roles
     * @param markdown  renders Markdown
     * @param actors    tells who asks
     * @param snapshot  runs each read in one snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProposalController(@NotNull final ProposalService proposals,
                              @NotNull final StateService states,
                              @NotNull final PositionService positions,
                              @NotNull final ProposalLookup lookup,
                              @NotNull final MarkdownRenderer markdown,
                              @NotNull final CurrentActor actors,
                              @NotNull final ReadSnapshot snapshot) {
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.states = Objects.requireNonNull(states, "states");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.markdown = Objects.requireNonNull(markdown, "markdown");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    /**
     * Lists a page of the proposals of a project.
     *
     * @param key    the project key
     * @param limit  the most proposals on the page
     * @param cursor where the page starts, as the previous page named it, or {@code null} for the first page
     * @return the page
     */
    @NotNull
    @Operation(summary = "Lists proposals", description = "Returns a page of the project's proposals, highest number "
            + "first. While more follow, the page names the cursor and the link of the next page; the last page names "
            + "neither. Pages never skip or repeat a proposal, even while new ones are created.")
    @ApiResponse(responseCode = "200", description = "The page.", content = @Content(schema = @Schema(
            implementation = ProposalPageView.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The limit is out of range, or the cursor is not one a page "
            + "named.")
    @GetMapping
    public ProposalPageView list(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key,
                                 @Parameter(description = "The most proposals on the page, 1 to "
                                         + ProposalService.PAGE_LIMIT + ".", example = "50")
                                 @RequestParam(name = "limit", defaultValue = "50") final int limit,
                                 @Parameter(description = "Where the page starts: the cursor the previous page "
                                         + "named. Left out, the page starts at the highest number.")
                                 @RequestParam(name = "cursor", required = false) @Nullable final String cursor) {
        final Integer below = parseCursor(cursor);
        final Actor actor = this.actor();
        return this.snapshot.read(() -> {
            final ProposalPage page = this.proposals.page(actor, key, below, limit);
            final List<SummaryView> items;
            if (page.items().isEmpty()) {
                items = List.of();
            } else {
                final TemplateDefinition template = this.lookup.template(page.items().getFirst().project());
                items = page.items().stream().map(located -> summary(located, template)).toList();
            }
            final String next = page.below() == null ? null : String.valueOf(page.below());
            return new ProposalPageView(items, next, next == null ? null : "/api/v1/projects/" + key
                    + "/proposals?limit=" + limit + "&cursor=" + next);
        });
    }

    /**
     * Reads a page cursor.
     *
     * @param cursor the cursor, or {@code null}
     * @return the number the page starts below, or {@code null} for the first page
     * @throws ApiException {@code 422} if it is not a cursor a page named
     */
    @Nullable
    private static Integer parseCursor(@Nullable final String cursor) {
        if (cursor == null) {
            return null;
        }
        try {
            final int below = Integer.parseInt(cursor);
            if (below < 1) {
                throw ApiException.invalid("The cursor " + cursor + " is not one a page named");
            }
            return below;
        } catch (final NumberFormatException e) {
            throw ApiException.invalid("The cursor " + cursor + " is not one a page named");
        }
    }

    /**
     * Creates a proposal.
     *
     * @param key  the project key
     * @param body the title and group
     * @return the proposal
     */
    @NotNull
    @Operation(summary = "Creates a proposal", description = "Creates a proposal with the project's next number in "
            + "the template's first state. Its draft starts with the title and group; the creator becomes its first "
            + "author. Numbers are never reused.")
    @ApiResponse(responseCode = "201", description = "The proposal.", content = @Content(schema = @Schema(
            implementation = ProposalView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not create proposals in the project.")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "422", description = "The title or group is invalid (content-invalid, with "
            + "problems).")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ProposalView create(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @RequestBody @NotNull final NewProposalBody body) {
        Required.in().value("title", body.title()).check();
        final Actor actor = this.actor();
        final Located located = this.proposals.create(actor, key, Objects.requireNonNull(body.title()),
                body.group());
        return this.snapshot.read(() -> this.view(actor, this.lookup.find(actor, key, located.proposal().number(),
                ProposalAction.READ)));
    }

    /**
     * Reads a proposal.
     *
     * @param key    the project key
     * @param number the proposal number
     * @return the proposal
     */
    @NotNull
    @Operation(summary = "Reads a proposal", description = "Returns the proposal, its authors, the roles the asker "
            + "holds, and every state change the template offers from its state, each judged for the asker with "
            + "what stands in the way.")
    @ApiResponse(responseCode = "200", description = "The proposal.", content = @Content(schema = @Schema(
            implementation = ProposalView.class)))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{number}")
    public ProposalView read(@Parameter(description = "The project key.", example = "xini")
                             @PathVariable("key") @NotNull final String key,
                             @Parameter(description = "The proposal number.", example = "7")
                             @PathVariable("number") final int number) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> this.view(actor, this.lookup.find(actor, key, number, ProposalAction.READ)));
    }

    /**
     * Reads the draft.
     *
     * @param key    the project key
     * @param number the proposal number
     * @return the draft
     */
    @NotNull
    @Operation(summary = "Reads the draft", description = "Returns the shared draft in the shape of the current "
            + "template, with the save count and template version a save must name.")
    @ApiResponse(responseCode = "200", description = "The draft.", content = @Content(schema = @Schema(
            implementation = DraftBody.class)))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{number}/draft")
    public DraftBody draft(@Parameter(description = "The project key.", example = "xini")
                           @PathVariable("key") @NotNull final String key,
                           @Parameter(description = "The proposal number.", example = "7")
                           @PathVariable("number") final int number) {
        final Actor actor = this.actor();
        return this.draftBody(this.snapshot.read(() -> this.proposals.draft(actor, key, number)));
    }

    /**
     * Saves the draft.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param body   the complete editable draft
     * @return the saved draft
     */
    @NotNull
    @Operation(summary = "Saves the draft", description = "Replaces the editable draft. The save names the save "
            + "count and template version it started from; if someone saved since or the template moved on, "
            + "nothing is written and the client reloads. Only authors and the project owner may save, and only "
            + "while the state lets the text change. Retired text is kept as it is.")
    @ApiResponse(responseCode = "200", description = "The saved draft with its new save count.",
            content = @Content(schema = @Schema(implementation = DraftBody.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is neither an author nor the owner (not-a-writer), "
            + "or may not edit.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "409", description = "Someone saved since (version-conflict, with currentVersion), "
            + "the template moved on (template-changed, with currentTemplateVersion), or the state freezes the text "
            + "(text-frozen).")
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION + " Title, fields and sections are all "
            + "required; a missing one is never read as empty.")
    @ApiResponse(responseCode = "413", description = "The body is larger than 2 MiB (body-too-large, with limit).")
    @ApiResponse(responseCode = "422", description = "A section is longer than 200,000 characters "
            + "(section-too-long, with sections and limit), or the text breaks the template's rules (content-invalid, "
            + "with problems).")
    @ApiResponse(responseCode = "428", description = "The draft version or template version is missing.")
    @PutMapping(path = "/{number}/draft", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DraftBody saveDraft(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @Parameter(description = "The proposal number.", example = "7")
                               @PathVariable("number") final int number,
                               @RequestBody @NotNull final DraftEditBody body) {
        if (body.draftVersion() == null || body.templateVersion() == null) {
            throw ApiException.preconditionRequired("Name the draft version and the template version your change "
                    + "started from");
        }
        Required.in().value("title", body.title()).entries("fields", body.fields())
                .entries("sections", body.sections()).check();
        return this.draftBody(this.proposals.saveDraft(this.actor(), key, number, new DraftEdit(body.draftVersion(),
                body.templateVersion(), Objects.requireNonNull(body.title()), body.group(), body.fields(),
                body.sections())));
    }

    /**
     * Publishes the draft.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param body   the draft version and message
     * @return the new version
     */
    @NotNull
    @Operation(summary = "Publishes a version", description = "Publishes the draft as the next version: an "
            + "immutable full snapshot. The publish names the draft save count the publisher saw, so exactly that "
            + "text is published. Only authors and the project owner may publish.")
    @ApiResponse(responseCode = "201", description = "The new version.", content = @Content(schema = @Schema(
            implementation = RevisionView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is neither an author nor the owner (not-a-writer), "
            + "or may not edit.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "409", description = "Someone saved the draft since (version-conflict), the state "
            + "freezes the text (text-frozen), or the draft equals the newest version (nothing-to-publish).")
    @ApiResponse(responseCode = "422", description = "The message is missing where the state requires it "
            + "(message-required), too long, or the text breaks the template's rules (content-invalid).")
    @ApiResponse(responseCode = "428", description = "The draft version is missing.")
    @PostMapping(path = "/{number}/revisions", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public RevisionView publish(@Parameter(description = "The project key.", example = "xini")
                                @PathVariable("key") @NotNull final String key,
                                @Parameter(description = "The proposal number.", example = "7")
                                @PathVariable("number") final int number,
                                @RequestBody @NotNull final PublishBody body) {
        if (body.draftVersion() == null) {
            throw ApiException.preconditionRequired("Name the draft version you publish");
        }
        final Actor actor = this.actor();
        final Revision revision = this.proposals.publish(actor, key, number, body.draftVersion(), body.message());
        return this.snapshot.read(() -> this.revisionView(this.proposals.revision(actor, key, number,
                revision.number())));
    }

    /**
     * Lists the versions.
     *
     * @param key    the project key
     * @param number the proposal number
     * @return the versions, at most the newest {@link Newest#LIMIT}
     */
    @NotNull
    @Operation(summary = "Lists versions", description = "Returns the published versions, oldest first: "
            + "all of them, or the newest " + Newest.LIMIT + " when there are more.")
    @ApiResponse(responseCode = "200", description = "The versions.", content = @Content(array = @ArraySchema(
            schema = @Schema(implementation = RevisionSummaryView.class))))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{number}/revisions")
    public List<RevisionSummaryView> revisions(@Parameter(description = "The project key.", example = "xini")
                                               @PathVariable("key") @NotNull final String key,
                                               @Parameter(description = "The proposal number.", example = "7")
                                               @PathVariable("number") final int number) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> Newest.keep(this.proposals.revisions(actor, key, number)).stream()
                .map(revision -> new RevisionSummaryView(revision.number(), revision.content().title(),
                        revision.message(), revision.author(), revision.templateVersion(), revision.createdAt()))
                .toList());
    }

    /**
     * Reads a version.
     *
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version number
     * @return the version
     */
    @NotNull
    @Operation(summary = "Reads a version", description = "Returns a published version with its sections in "
            + "Markdown and rendered to HTML, in the shape of the template version it was written for.")
    @ApiResponse(responseCode = "200", description = "The version.", content = @Content(schema = @Schema(
            implementation = RevisionView.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, proposal or version, or the asker "
            + "may not read it.")
    @GetMapping("/{number}/revisions/{revision}")
    public RevisionView revision(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key,
                                 @Parameter(description = "The proposal number.", example = "7")
                                 @PathVariable("number") final int number,
                                 @Parameter(description = "The version number.", example = "2")
                                 @PathVariable("revision") final int revision) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> this.revisionView(this.proposals.revision(actor, key, number, revision)));
    }

    /**
     * Compares two versions.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param from   the older version
     * @param to     the newer version
     * @return the differences
     */
    @NotNull
    @Operation(summary = "Compares two versions", description = "Returns what changed between two versions: header "
            + "values, and per section the changed blocks (paragraphs, list items, code blocks) with word-level "
            + "insertions and deletions; code and tables are compared line by line. Both versions are first brought "
            + "to the current template, so renamed sections line up.")
    @ApiResponse(responseCode = "200", description = "The differences.", content = @Content(schema = @Schema(
            implementation = ProposalDiff.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, proposal or version, or the asker "
            + "may not read it.")
    @ApiResponse(responseCode = "422", description = "The older version does not come before the newer one.")
    @GetMapping("/{number}/diff")
    public ProposalDiff diff(@Parameter(description = "The project key.", example = "xini")
                             @PathVariable("key") @NotNull final String key,
                             @Parameter(description = "The proposal number.", example = "7")
                             @PathVariable("number") final int number,
                             @Parameter(description = "The older version.", example = "1")
                             @RequestParam("from") final int from,
                             @Parameter(description = "The newer version.", example = "2")
                             @RequestParam("to") final int to) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> this.proposals.diff(actor, key, number, from, to));
    }

    /**
     * Changes the state.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param body   the change
     * @return the new trail entry
     */
    @NotNull
    @Operation(summary = "Changes the state", description = "Moves the proposal to another state if the template "
            + "allows it: the asker holds a role of the change, and its rules pass (required parts filled in the "
            + "newest version, a reason given, no open objections, the minimum review period over). The change and "
            + "its trail entry are written together. A decided or final state (of kind accepted, delivered or "
            + "closed) is reached only by a decision posted to the decisions link. Leaving review closes the open "
            + "review round with a trail entry of kind review-closed.")
    @ApiResponse(responseCode = "200", description = "The new trail entry.", content = @Content(schema = @Schema(
            implementation = TrailEntry.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not change states in the project.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "409", description = "The proposal moved since (state-changed, with state), the "
            + "template's rules refuse (transition-refused, with refusals), or the target is a decided or final "
            + "state (decision-required, with decisions, the path to post the decision to).")
    @ApiResponse(responseCode = "422", description = "From or to is missing, or the reason is too long.")
    @PostMapping(path = "/{number}/state", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TrailEntry changeState(@Parameter(description = "The project key.", example = "xini")
                                  @PathVariable("key") @NotNull final String key,
                                  @Parameter(description = "The proposal number.", example = "7")
                                  @PathVariable("number") final int number,
                                  @RequestBody @NotNull final StateChangeBody body) {
        if (body.from() == null || body.to() == null) {
            throw ApiException.invalid("Name the state you saw in from and the target state in to");
        }
        return this.states.change(this.actor(), key, number, body.from(), body.to(), body.reason());
    }

    /**
     * Asks for a state change.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param body   the change asked for
     * @return the new trail entry
     */
    @NotNull
    @Operation(summary = "Asks for a state change", description = "Asks those who may make a state change to make "
            + "it, for templates where some people decide and others start the step, such as an author asking the "
            + "owner to open the review. The proposal does not move: the ask is a trail entry of kind asked, open "
            + "until the proposal changes state, and listed in the proposal's asks. The template names who may ask; "
            + "the newest version must already have what the target state requires.")
    @ApiResponse(responseCode = "201", description = "The new trail entry.", content = @Content(schema = @Schema(
            implementation = TrailEntry.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not change states in the project.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "409", description = "The proposal moved since (state-changed, with state), the "
            + "template does not let the asker ask or required parts are missing (transition-refused, with "
            + "refusals), or the same ask is still open (ask-open, with asked).")
    @ApiResponse(responseCode = "422", description = "From or to is missing, or the reason is too long.")
    @PostMapping(path = "/{number}/asks", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TrailEntry ask(@Parameter(description = "The project key.", example = "xini")
                          @PathVariable("key") @NotNull final String key,
                          @Parameter(description = "The proposal number.", example = "7")
                          @PathVariable("number") final int number,
                          @RequestBody @NotNull final StateChangeBody body) {
        if (body.from() == null || body.to() == null) {
            throw ApiException.invalid("Name the state you saw in from and the state you ask for in to");
        }
        return this.states.ask(this.actor(), key, number, body.from(), body.to(), body.reason());
    }

    /**
     * Declines the open ask for a state change.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param body   the state asked for and the reason
     * @return the new trail entry
     */
    @NotNull
    @Operation(summary = "Declines an ask for a state change", description = "Declines the open ask for a state "
            + "change with a reason, for a person who could make the move. The proposal does not move: the decline "
            + "is a trail entry of kind ask-declined, it ends the ask, and the asker is told and may ask again. "
            + "An ask also ends when the proposal changes state; a new version leaves it open.")
    @ApiResponse(responseCode = "201", description = "The new trail entry.", content = @Content(schema = @Schema(
            implementation = TrailEntry.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The person may not change states in the project.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "409", description = "No ask for the state is open (ask-not-open, with state), or "
            + "the person could not make the move (transition-refused).")
    @ApiResponse(responseCode = "422", description = "The state or the reason is missing, or the reason is too long.")
    @PostMapping(path = "/{number}/asks/declines", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TrailEntry declineAsk(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key,
                                 @Parameter(description = "The proposal number.", example = "7")
                                 @PathVariable("number") final int number,
                                 @RequestBody @NotNull final AskDeclineBody body) {
        if (body.to() == null) {
            throw ApiException.invalid("Name the state that was asked for in to");
        }
        return this.states.decline(this.actor(), key, number, body.to(), body.reason());
    }

    /**
     * Reads the trail.
     *
     * @param key    the project key
     * @param number the proposal number
     * @return the trail, at most the newest {@link Newest#LIMIT} entries
     */
    @NotNull
    @Operation(summary = "Reads the decision trail", description = "Returns every state change of the proposal "
            + "and every ask for one, oldest first: who, when, from where to where, why, at which version, and the "
            + "concerns and objections held at that moment. Entries are never changed. A trail longer than "
            + Newest.LIMIT + " entries answers with its newest " + Newest.LIMIT + ".")
    @ApiResponse(responseCode = "200", description = "The trail.", content = @Content(array = @ArraySchema(
            schema = @Schema(implementation = TrailEntry.class))))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{number}/trail")
    public List<TrailEntry> trail(@Parameter(description = "The project key.", example = "xini")
                                  @PathVariable("key") @NotNull final String key,
                                  @Parameter(description = "The proposal number.", example = "7")
                                  @PathVariable("number") final int number) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> Newest.keep(this.states.trail(actor, key, number)));
    }

    /**
     * Lists the positions on a version.
     *
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version
     * @return the positions
     */
    @NotNull
    @Operation(summary = "Lists positions", description = "Returns the positions that count on a version: a "
            + "position set on a version counts on every later one until its holder withdraws it or sets a new one. "
            + "Each position names the version it was set on and whether it is carried over from an older one.")
    @ApiResponse(responseCode = "200", description = "The positions, ordered by person.", content = @Content(array =
            @ArraySchema(schema = @Schema(implementation = PositionView.class))))
    @ApiResponse(responseCode = "404", description = "There is no such project, proposal or version, or the asker "
            + "may not read it.")
    @GetMapping("/{number}/revisions/{revision}/positions")
    public List<PositionView> positions(@Parameter(description = "The project key.", example = "xini")
                                    @PathVariable("key") @NotNull final String key,
                                    @Parameter(description = "The proposal number.", example = "7")
                                    @PathVariable("number") final int number,
                                    @Parameter(description = "The version number.", example = "2")
                                    @PathVariable("revision") final int revision) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> this.positions.list(actor, key, number, revision).stream().map(position ->
                PositionView.of(position, revision)).toList());
    }

    /**
     * Sets the asker's position.
     *
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version
     * @param body     the stance and the reason
     * @return the position
     */
    @NotNull
    @Operation(summary = "Sets my position", description = "Sets the asker's stance on the newest version, "
            + "replacing the one they held, whether set on it or carried over. It counts on later versions too "
            + "until they withdraw it or set a new one. The proposal's authors take no position on it. A reason given "
            + "with it is written into the proposal's discussion as the asker's post, and the authors are told of the "
            + "position with its stance, its version and its reason.")
    @ApiResponse(responseCode = "200", description = "The position.", content = @Content(schema = @Schema(
            implementation = Position.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not take positions in the project, or is one of "
            + "the proposal's authors (own-proposal): authors take no position on their own proposal, in any state. "
            + "A position an author held before joining the authors can still be changed.")
    @ApiResponse(responseCode = "404", description = "There is no such project, proposal or version, or the asker "
            + "may not read it.")
    @ApiResponse(responseCode = "409", description = "A newer version exists (not-newest-version, with newest).")
    @ApiResponse(responseCode = "422", description = "The stance is missing, or the reason is too long or holds a "
            + "NUL character; then neither the position nor the reason is kept.")
    @PutMapping(path = "/{number}/revisions/{revision}/positions/mine", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Position setPosition(@Parameter(description = "The project key.", example = "xini")
                                @PathVariable("key") @NotNull final String key,
                                @Parameter(description = "The proposal number.", example = "7")
                                @PathVariable("number") final int number,
                                @Parameter(description = "The version number.", example = "2")
                                @PathVariable("revision") final int revision,
                                @RequestBody @NotNull final PositionBody body) {
        if (body.stance() == null) {
            throw ApiException.invalid("Name the stance: support, concern or objection");
        }
        return this.positions.set(this.actor(), key, number, revision, body.stance(), body.reason());
    }

    /**
     * Withdraws the asker's position.
     *
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version
     */
    @Operation(summary = "Withdraws my position", description = "Withdraws the stance the asker holds on the "
            + "newest version, whether set on it or carried over from an older one; what they set on older versions "
            + "stays readable there. Withdrawing a position one does not hold changes nothing.")
    @ApiResponse(responseCode = "204", description = "The position is withdrawn.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not take positions in the project.")
    @ApiResponse(responseCode = "404", description = "There is no such project, proposal or version, or the asker "
            + "may not read it.")
    @ApiResponse(responseCode = "409", description = "A newer version exists (not-newest-version, with newest).")
    @DeleteMapping("/{number}/revisions/{revision}/positions/mine")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdrawPosition(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key,
                                 @Parameter(description = "The proposal number.", example = "7")
                                 @PathVariable("number") final int number,
                                 @Parameter(description = "The version number.", example = "2")
                                 @PathVariable("revision") final int revision) {
        this.positions.withdraw(this.actor(), key, number, revision);
    }

    /**
     * Returns who asks.
     *
     * @return the actor, or {@code null} if nobody is signed in
     */
    @Nullable
    private Actor actor() {
        return this.actors.current().orElse(null);
    }

    /**
     * Builds the full view of a proposal for an actor.
     *
     * @param actor   who asks, or {@code null}
     * @param located the proposal
     * @return the view
     */
    @NotNull
    private ProposalView view(@Nullable final Actor actor, @NotNull final Located located) {
        final TemplateDefinition template = this.lookup.template(located.project());
        final List<TransitionView> transitions = this.states.options(actor, located).stream()
                .map(option -> transition(template, option)).toList();
        final Set<TransitionRole> roles = this.lookup.roles(located.project(), located.proposal().id(), actor);
        final List<AskView> asks = this.states.openAsks(located).stream().map(ask -> new AskView(ask.seq(),
                ask.at(), ask.actor(), Objects.requireNonNullElse(ask.from(), ask.to()), ask.to(), ask.reason(),
                ask.revision(), this.states.waitingFor(located, ask), actor != null && template.findTransition(
                located.proposal().state(), ask.to()).map(move -> !Collections.disjoint(move.who(), roles))
                .orElse(false))).toList();
        return new ProposalView(summary(located, template), this.proposals.authors(located),
                located.project().templateVersion(), template.requireState(located.proposal().state()).text(),
                roles, transitions, asks, this.states.standingDeclines(located));
    }

    /**
     * Builds the list view of a proposal.
     *
     * @param located  the proposal
     * @param template the current template
     * @return the view
     */
    @NotNull
    private static SummaryView summary(@NotNull final Located located, @NotNull final TemplateDefinition template) {
        final Proposal proposal = located.proposal();
        final StateDefinition state = template.requireState(proposal.state());
        return new SummaryView(proposal.number(), located.displayNumber(), proposal.title(), state.key(),
                state.name(), state.kind(), proposal.headRevision(), proposal.stateEnteredAt(), proposal.createdAt(),
                proposal.createdBy());
    }

    /**
     * Builds the view of a state change option.
     *
     * @param template the current template
     * @param option   the option
     * @return the view
     */
    @NotNull
    private static TransitionView transition(@NotNull final TemplateDefinition template,
                                             @NotNull final TransitionOption option) {
        final StateDefinition target = template.requireState(option.transition().to());
        final TransitionVerdict ask = option.ask();
        return new TransitionView(target.key(), target.name(), target.kind(), option.transition().who(),
                option.transition().guards(), option.verdict().allowed(), option.verdict().refusals(),
                option.transition().ask(), ask != null && ask.allowed(), ask == null ? List.of() : ask.refusals());
    }

    /**
     * Builds the body of a draft, with the code blocks of its sections checked.
     *
     * @param draft the draft
     * @return the body
     */
    @NotNull
    private DraftBody draftBody(@NotNull final DraftView draft) {
        final ProposalContent content = draft.content();
        final Map<String, List<CodeBlockView>> code = new TreeMap<>();
        content.sections().forEach((section, text) -> {
            final List<CodeBlockView> blocks = this.code(text);
            if (!blocks.isEmpty()) {
                code.put(section, blocks);
            }
        });
        return new DraftBody(draft.draftVersion(), draft.templateVersion(), content.title(), content.group(),
                content.fields(), content.sections(), code, content.retired(), draft.updatedAt(), draft.updatedBy());
    }

    /**
     * Colors and checks the code blocks of a section text.
     *
     * @param text the Markdown
     * @return the colored blocks, empty if there is none or the text cannot be rendered
     */
    @NotNull
    private List<CodeBlockView> code(@NotNull final String text) {
        try {
            return this.markdown.renderDocument(text).blocks().stream().map(CodeBlockView::of).toList();
        } catch (final UnrenderableMarkdownException exception) {
            return List.of();
        }
    }

    /**
     * Builds the view of a published version, with its sections rendered.
     *
     * @param published the version
     * @return the view
     */
    @NotNull
    private RevisionView revisionView(@NotNull final PublishedVersion published) {
        final Revision revision = published.revision();
        final ProposalContent content = revision.content();
        final List<FieldValue> fields = published.template().fields().stream().map(field -> new FieldValue(
                field.key(), field.name(), content.field(field.key()))).toList();
        final List<SectionText> sections = published.template().sections().stream().map(section -> {
            final String text = content.section(section.key());
            final RenderedMarkdown rendered = this.render(text);
            return new SectionText(section.key(), section.title(), text, rendered == null ? null : rendered.html(),
                    rendered == null ? List.of() : rendered.blocks().stream().map(CodeBlockView::of).toList());
        }).toList();
        return new RevisionView(revision.number(), revision.templateVersion(), content.title(), content.group(),
                fields, sections, content.retired(), revision.message(), revision.author(), revision.createdAt());
    }

    /**
     * Renders a section text.
     *
     * @param text the Markdown
     * @return the HTML and its colored code blocks, or {@code null} if it cannot be rendered
     */
    @Nullable
    private RenderedMarkdown render(@NotNull final String text) {
        try {
            return this.markdown.renderDocument(text);
        } catch (final UnrenderableMarkdownException exception) {
            return null;
        }
    }
}
