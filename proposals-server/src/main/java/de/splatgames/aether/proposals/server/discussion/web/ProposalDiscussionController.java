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

package de.splatgames.aether.proposals.server.discussion.web;

import de.splatgames.aether.proposals.server.discussion.DiscussionService;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRequest;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionService;
import de.splatgames.aether.proposals.server.discussion.review.ReviewService;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.AnswerBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.DecisionBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.DecisionView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.DiscussionView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.ExtendReviewBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.ReviewRoundView;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.Newest;
import de.splatgames.aether.proposals.server.platform.web.Required;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The HTTP API of a proposal's discussion: the discussion itself, review rounds and decisions.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Discussions", description = "Every proposal has one discussion; general topics are discussions before "
        + "or without a proposal.")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}/proposals/{number}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProposalDiscussionController {

    /**
     * The answer for a project or proposal that is missing or hidden.
     */
    private static final String MISSING = "There is no such project or proposal, or the asker may not read it.";

    /**
     * Finds the discussion of a proposal.
     */
    @NotNull
    private final DiscussionService discussions;

    /**
     * Opens and extends review rounds.
     */
    @NotNull
    private final ReviewService reviews;

    /**
     * Makes decisions.
     */
    @NotNull
    private final DecisionService decisions;

    /**
     * Builds the response bodies.
     */
    @NotNull
    private final DiscussionViews views;

    /**
     * Tells who sent the request.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Runs each read in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Creates the controller.
     *
     * @param discussions finds the discussion of a proposal
     * @param reviews     opens and extends review rounds
     * @param decisions   makes decisions
     * @param views       builds the response bodies
     * @param actors      tells who sent the request
     * @param snapshot    runs each read in one snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProposalDiscussionController(@NotNull final DiscussionService discussions,
                                        @NotNull final ReviewService reviews,
                                        @NotNull final DecisionService decisions,
                                        @NotNull final DiscussionViews views,
                                        @NotNull final CurrentActor actors,
                                        @NotNull final ReadSnapshot snapshot) {
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.reviews = Objects.requireNonNull(reviews, "reviews");
        this.decisions = Objects.requireNonNull(decisions, "decisions");
        this.views = Objects.requireNonNull(views, "views");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    /**
     * Reads the discussion of a proposal.
     *
     * @param key    the project key
     * @param number the proposal number
     * @return the discussion
     */
    @NotNull
    @Operation(summary = "Reads the discussion of a proposal", description = "Returns the proposal's discussion with "
            + "its number, pinned posts, review rounds, decisions and what the asker has read. Its posts are under "
            + "/api/v1/projects/{key}/discussions/{discussion}/posts.")
    @ApiResponse(responseCode = "200", description = "The discussion.", content = @Content(schema = @Schema(
            implementation = DiscussionView.class)))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/discussion")
    public DiscussionView discussion(@Parameter(description = "The project key.", example = "xini")
                                     @PathVariable("key") @NotNull final String key,
                                     @Parameter(description = "The proposal number.", example = "4")
                                     @PathVariable("number") final int number) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> this.views.discussion(actor, this.discussions.forProposal(actor, key,
                number)));
    }

    /**
     * Lists the review rounds.
     *
     * @param key    the project key
     * @param number the proposal number
     * @return the rounds, at most the newest {@link Newest#LIMIT}
     */
    @NotNull
    @Operation(summary = "Lists review rounds", description = "Returns the proposal's review rounds, "
            + "oldest first: all of them, or the newest " + Newest.LIMIT + " when there are more.")
    @ApiResponse(responseCode = "200", description = "The rounds.", content = @Content(array = @ArraySchema(
            schema = @Schema(implementation = ReviewRoundView.class))))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/reviews")
    public List<ReviewRoundView> reviews(@Parameter(description = "The project key.", example = "xini")
                                         @PathVariable("key") @NotNull final String key,
                                         @Parameter(description = "The proposal number.", example = "4")
                                         @PathVariable("number") final int number) {
        return Newest.keep(this.reviews.rounds(this.actor(), key, number)).stream().map(ReviewRoundView::of)
                .toList();
    }

    /**
     * Extends a review round.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param round  the round
     * @param body   the new last day and the reason
     * @return the round
     */
    @NotNull
    @Operation(summary = "Extends a review round", description = "Moves the last day of the open round later, and "
            + "with it the end of the minimum review time every decision out of the state waits for. The extension "
            + "is kept with its reason and the trail keeps a line. A round opens by itself when the proposal enters "
            + "a review state.")
    @ApiResponse(responseCode = "200", description = "The round.", content = @Content(schema = @Schema(
            implementation = ReviewRoundView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is neither the owner, a decider nor the opener.")
    @ApiResponse(responseCode = "404", description = "There is no such project, proposal or round, or the asker may "
            + "not read it.")
    @ApiResponse(responseCode = "409", description = "The round is over, the state has no minimum review time to "
            + "extend, the proposal is not in review (not-in-review), or the discussion is closed "
            + "(discussion-closed).")
    @ApiResponse(responseCode = "422", description = "The day is not later than the current last day or is in the "
            + "past, or the reason is blank or too long.")
    @PostMapping(path = "/reviews/{round}/extensions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ReviewRoundView extendReview(@Parameter(description = "The project key.", example = "xini")
                                        @PathVariable("key") @NotNull final String key,
                                        @Parameter(description = "The proposal number.", example = "4")
                                        @PathVariable("number") final int number,
                                        @Parameter(description = "The round number.", example = "1")
                                        @PathVariable("round") final int round,
                                        @RequestBody @NotNull final ExtendReviewBody body) {
        Required.in().value("endsOn", body.endsOn()).value("reason", body.reason()).check();
        return ReviewRoundView.of(this.reviews.extend(this.actor(), key, number, round,
                Objects.requireNonNull(body.endsOn()), Objects.requireNonNull(body.reason())));
    }

    /**
     * Lists the decisions.
     *
     * @param key    the project key
     * @param number the proposal number
     * @return the decisions, at most the newest {@link Newest#LIMIT}
     */
    @NotNull
    @Operation(summary = "Lists decisions", description = "Returns the proposal's decisions, oldest first. A "
            + "decision whose post a moderator hid is still listed, marked hidden; its reason and answers are kept for "
            + "its author and the moderators. More than " + Newest.LIMIT + " decisions answer with the newest "
            + Newest.LIMIT + ".")
    @ApiResponse(responseCode = "200", description = "The decisions.", content = @Content(array = @ArraySchema(
            schema = @Schema(implementation = DecisionView.class))))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/decisions")
    public List<DecisionView> decisions(@Parameter(description = "The project key.", example = "xini")
                                        @PathVariable("key") @NotNull final String key,
                                        @Parameter(description = "The proposal number.", example = "4")
                                        @PathVariable("number") final int number) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> Newest.keep(this.views.decisions(actor, this.discussions.forProposal(actor,
                key, number))));
    }

    /**
     * Decides a proposal.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param body   the decision
     * @return the decision
     */
    @NotNull
    @Operation(summary = "Decides a proposal", description = "Moves the proposal to another state under the "
            + "template's rules and writes the decision post in its fixed shape, together or not at all. Every open "
            + "concern post needs an answer, which overrules it; for a concern an author marked as answered in a "
            + "version the author's note is the answer unless the decider gives one (a sentence naming the version if "
            + "the mark has no note); concerns and objections held as positions are "
            + "recorded with their answers. The reason may be left out where the template asks for no note on the "
            + "move, such as recording a delivery. Afterwards the discussion closes if the template says so, otherwise "
            + "later posts are marked as written after the decision.")
    @ApiResponse(responseCode = "201", description = "The decision.", content = @Content(schema = @Schema(
            implementation = DecisionView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not post or not make this state change.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "409", description = "The proposal moved since (state-changed), the template refuses "
            + "the change (transition-refused, with refusals, among them decision-note when the move asks for a "
            + "reason and none is given), or the version is not the newest "
            + "(not-newest-version).")
    @ApiResponse(responseCode = "422", description = "Open concern posts are unanswered "
            + "and not marked as answered by an author (concerns-unanswered, with posts), or an answer names "
            + "something that is no open concern or held position.")
    @PostMapping(path = "/decisions", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DecisionView decide(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @Parameter(description = "The proposal number.", example = "4")
                               @PathVariable("number") final int number,
                               @RequestBody @NotNull final DecisionBody body) {
        final Required required = Required.in().value("from", body.from()).value("to", body.to())
                .value("revision", body.revision());
        final List<AnswerBody> given = Objects.requireNonNullElse(body.answers(), List.of());
        for (int index = 0; index < given.size(); index++) {
            required.value("answers[" + index + "].answer", given.get(index).answer());
        }
        required.check();
        final List<DecisionRequest.Answer> answers = new ArrayList<>();
        for (final AnswerBody answer : given) {
            answers.add(new DecisionRequest.Answer(answer.post(), answer.person(),
                    Objects.requireNonNull(answer.answer())));
        }
        final DecisionService.Decided decided = this.decisions.decide(this.actor(), key, number,
                new DecisionRequest(Objects.requireNonNull(body.from()), Objects.requireNonNull(body.to()),
                        Objects.requireNonNull(body.revision()), Objects.requireNonNullElse(body.reason(), ""),
                        answers));
        return this.views.decision(decided.decision(), decided.post(), true);
    }

    /**
     * Returns who sent the request.
     *
     * @return the actor, or {@code null} if nobody is signed in
     */
    @Nullable
    private Actor actor() {
        return this.actors.current().orElse(null);
    }
}
