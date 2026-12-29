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
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.content.ContentRules;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.CodeBlockView;
import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.StateChangeBody;
import de.splatgames.aether.proposals.server.proposal.web.WritingBodies.PreviewBody;
import de.splatgames.aether.proposals.server.proposal.web.WritingBodies.PreviewView;
import de.splatgames.aether.proposals.server.proposal.workflow.StateService;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The REST API of the writing aids around a proposal: the preview of a section text while it is written, and the
 * withdrawal of a proposal by its authors.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Writing", description = "Aids for the authors of a proposal: a preview that renders a section text "
        + "exactly as a published version shows it, with its code examples checked, and the withdrawal of a proposal "
        + "by its authors.")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}/proposals", produces = MediaType.APPLICATION_JSON_VALUE)
public class WritingController {

    /**
     * Finds projects and checks that the asker may read them.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Renders Markdown.
     */
    @NotNull
    private final MarkdownRenderer markdown;

    /**
     * Changes states and keeps the trail.
     */
    @NotNull
    private final StateService states;

    /**
     * Tells who asks.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Creates the controller.
     *
     * @param lookup   finds projects and checks permissions
     * @param markdown renders Markdown
     * @param states   changes states
     * @param actors   tells who asks
     * @throws NullPointerException if an argument is {@code null}
     */
    public WritingController(@NotNull final ProposalLookup lookup,
                             @NotNull final MarkdownRenderer markdown,
                             @NotNull final StateService states,
                             @NotNull final CurrentActor actors) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.markdown = Objects.requireNonNull(markdown, "markdown");
        this.states = Objects.requireNonNull(states, "states");
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * Renders a section text as a published version would show it.
     *
     * @param key  the project key
     * @param body the text
     * @return the HTML and the checked code blocks
     */
    @NotNull
    @Operation(summary = "Previews a section text", description = "Renders a section text exactly as a published "
            + "version shows it: the same Markdown rules, the same escaping, and code blocks colored and checked, so "
            + "that an example that does not parse names its first problem while it is written. Nothing is stored. "
            + "Any signed-in person who may read the project may preview.")
    @ApiResponse(responseCode = "200", description = "The rendered text.", content = @Content(schema = @Schema(
            implementation = PreviewView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "413", description = "The body is larger than 2 MiB (body-too-large, with limit).")
    @ApiResponse(responseCode = "422", description = "The text is longer than 200,000 characters "
            + "(section-too-long, with limit), or it cannot be rendered.")
    @PostMapping(path = "/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PreviewView preview(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @RequestBody @NotNull final PreviewBody body) {
        final Actor actor = ProposalLookup.signedIn(this.actor());
        this.lookup.project(actor, key, ProposalAction.READ);
        Required.in().value("markdown", body.markdown()).check();
        final String text = Objects.requireNonNull(body.markdown());
        if (text.length() > ContentRules.SECTION_LENGTH
                && text.codePointCount(0, text.length()) > ContentRules.SECTION_LENGTH) {
            throw ApiException.invalid(ProblemType.SECTION_TOO_LONG, "The text is longer than "
                    + ContentRules.SECTION_LENGTH + " characters").with("limit", ContentRules.SECTION_LENGTH);
        }
        final RenderedMarkdown rendered;
        try {
            rendered = this.markdown.renderDocument(text);
        } catch (final UnrenderableMarkdownException exception) {
            throw ApiException.invalid("The text cannot be rendered: " + exception.getMessage());
        }
        return new PreviewView(rendered.html(), rendered.blocks().stream().map(CodeBlockView::of).toList());
    }

    /**
     * Withdraws a proposal as one of its authors.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param body   the state seen, the closed target state and the reason
     * @return the new trail entry
     */
    @NotNull
    @Operation(summary = "Withdraws a proposal", description = "Moves the proposal into a closed state (such as "
            + "Withdrawn) as one of its authors, if the template lets authors make that change from the current "
            + "state. Unlike other moves into a closed state this needs no decision: it is the authors' own step. "
            + "The change's rules (a reason, for example) are judged for the author role alone. The change and its "
            + "trail entry are written together; leaving review closes the open review round.")
    @ApiResponse(responseCode = "200", description = "The new trail entry.", content = @Content(schema = @Schema(
            implementation = TrailEntry.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not change states in the project, or is no "
            + "author of the proposal (not-the-author).")
    @ApiResponse(responseCode = "404", description = "There is no such project or proposal, or the asker may not "
            + "read it.")
    @ApiResponse(responseCode = "409", description = "The proposal moved since (state-changed, with state), or the "
            + "template does not let authors make the change now (transition-refused, with refusals).")
    @ApiResponse(responseCode = "422", description = "From or to is missing, the target is not a closed state, or "
            + "the reason is too long.")
    @PostMapping(path = "/{number}/withdrawal", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TrailEntry withdraw(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @Parameter(description = "The proposal number.", example = "7")
                               @PathVariable("number") final int number,
                               @RequestBody @NotNull final StateChangeBody body) {
        if (body.from() == null || body.to() == null) {
            throw ApiException.invalid("Name the state you saw in from and the closed state to go to in to");
        }
        return this.states.withdraw(this.actor(), key, number, body.from(), body.to(), body.reason());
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
}
