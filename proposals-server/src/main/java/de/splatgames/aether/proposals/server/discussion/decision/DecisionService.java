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

package de.splatgames.aether.proposals.server.discussion.decision;

import de.splatgames.aether.proposals.server.discussion.DiscussionAccess;
import de.splatgames.aether.proposals.server.discussion.DiscussionPhase;
import de.splatgames.aether.proposals.server.discussion.DiscussionRepository;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.concern.Addressed;
import de.splatgames.aether.proposals.server.discussion.concern.Concern;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvents;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostKind;
import de.splatgames.aether.proposals.server.discussion.post.PostRepository;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.discussion.review.ReviewRepository;
import de.splatgames.aether.proposals.server.discussion.review.ReviewService;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalRepository;
import de.splatgames.aether.proposals.server.proposal.revision.RevisionRepository;
import de.splatgames.aether.proposals.server.proposal.workflow.HeldPosition;
import de.splatgames.aether.proposals.server.proposal.workflow.StateService;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.template.AfterDecision;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Makes decisions: the state change of a proposal and its decision post, in one transaction.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>All or nothing.</b> The state change, its trail line, the decision post, the decision, the overruled
 *       concerns, the closed review round and the discussion's new phase commit together or not at all. If the
 *       core refuses the state change, no post is written; if a rule of the discussion refuses the decision, the
 *       state stays as it was.</li>
 *   <li>Of two deciders deciding the same proposal at the same time, exactly one wins; the other is refused with
 *       {@link ProblemType#STATE_CHANGED}, because the proposal left the state they saw.</li>
 *   <li>A decision is the only way into a decided or final state; the plain state change refuses those.</li>
 *   <li>The decision is on the newest version (version {@code 0} for a proposal never published), and answers
 *       every open concern post of the discussion, hidden ones included
 *       ({@link ProblemType#CONCERNS_UNANSWERED} otherwise). A concern an author marked as answered in a version
 *       needs no fresh answer: without one of the decider's, the author's note stands for it, or a sentence naming
 *       the version if the mark has no note. Each answered concern is overruled with its answer, unless its raiser
 *       resolved it; the answer records the wording of the post it answered.</li>
 *   <li>Concerns and objections held as positions are recorded with the decision, answered or not.</li>
 *   <li>Afterwards the discussion is closed if the template says so and the new state is of kind closed; otherwise
 *       it stays open and later posts are marked as written after the decision. It opens again when the proposal
 *       returns to review.</li>
 *   <li>Events are published after the commit.</li>
 * </ul>
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class DecisionService {

    /**
     * Finds discussions and checks permissions.
     */
    @NotNull
    private final DiscussionAccess access;

    /**
     * Stores discussions.
     */
    @NotNull
    private final DiscussionRepository discussions;

    /**
     * Stores posts.
     */
    @NotNull
    private final PostRepository posts;

    /**
     * Writes the decision post.
     */
    @NotNull
    private final PostService postService;

    /**
     * Stores decisions.
     */
    @NotNull
    private final DecisionRepository decisions;

    /**
     * Closes the open review round.
     */
    @NotNull
    private final ReviewRepository reviews;

    /**
     * Changes the proposal's state.
     */
    @NotNull
    private final StateService states;

    /**
     * Reads proposals and templates.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Reads proposals.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Reads versions.
     */
    @NotNull
    private final RevisionRepository revisions;

    /**
     * Publishes events after the commit.
     */
    @NotNull
    private final DiscussionEvents events;

    /**
     * Runs the decision in one transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Runs reads in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Creates the service.
     *
     * @param access       finds discussions and checks permissions
     * @param discussions  stores discussions
     * @param posts        stores posts
     * @param postService  writes the decision post
     * @param decisions    stores decisions
     * @param reviews      closes the open review round
     * @param states       changes the proposal's state
     * @param lookup       reads proposals and templates
     * @param proposals    reads proposals
     * @param revisions    reads versions
     * @param events       publishes events after the commit
     * @param transactions runs the decision in one transaction
     * @param snapshot     runs reads in one snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    public DecisionService(@NotNull final DiscussionAccess access,
                           @NotNull final DiscussionRepository discussions,
                           @NotNull final PostRepository posts,
                           @NotNull final PostService postService,
                           @NotNull final DecisionRepository decisions,
                           @NotNull final ReviewRepository reviews,
                           @NotNull final StateService states,
                           @NotNull final ProposalLookup lookup,
                           @NotNull final ProposalRepository proposals,
                           @NotNull final RevisionRepository revisions,
                           @NotNull final DiscussionEvents events,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final ReadSnapshot snapshot) {
        this.access = Objects.requireNonNull(access, "access");
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.posts = Objects.requireNonNull(posts, "posts");
        this.postService = Objects.requireNonNull(postService, "postService");
        this.decisions = Objects.requireNonNull(decisions, "decisions");
        this.reviews = Objects.requireNonNull(reviews, "reviews");
        this.states = Objects.requireNonNull(states, "states");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.events = Objects.requireNonNull(events, "events");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    /**
     * Decides a proposal.
     *
     * @param actor   the decider, or {@code null}
     * @param key     the project key
     * @param number  the proposal number
     * @param request the decision
     * @return the decision and its post
     * @throws NullPointerException if {@code key} or {@code request} is {@code null}
     * @throws ApiException         {@code 404} if the proposal is missing or hidden; {@code 401}/{@code 403} if the
     *                              actor may not post or not make this state change; {@code 409} with
     *                              {@link ProblemType#STATE_CHANGED}, {@link ProblemType#TRANSITION_REFUSED} (also
     *                              without a reason where the template asks for a note on the move) or
     *                              {@link ProblemType#NOT_NEWEST_VERSION}; {@code 422} with
     *                              {@link ProblemType#CONCERNS_UNANSWERED} listing the open concern posts left
     *                              unanswered that no author marked as answered either, or for an answer to
     *                              something that is no open concern or held position
     */
    @NotNull
    public Decided decide(@Nullable final Actor actor, @NotNull final String key, final int number,
                          @NotNull final DecisionRequest request) {
        Objects.requireNonNull(request, "request");
        // The template's rules refuse an empty reason where the move asks for a note, so a move without that guard,
        // such as recording a delivery, may be decided without one.
        final String reason = request.reason().strip();
        for (final DecisionRequest.Answer answer : request.answers()) {
            if ((answer.post() == null) == (answer.person() == null)) {
                throw ApiException.invalid("Each answer names either a concern post or a person");
            }
            if (answer.answer().length() > StateService.REASON_LENGTH || answer.answer().indexOf('\0') >= 0) {
                throw ApiException.invalid("An answer has at most " + StateService.REASON_LENGTH + " characters");
            }
        }
        this.access.findForProposal(actor, key, number, DiscussionAction.POST);
        final Actor decider = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project fresh = this.access.lockProject(decider, key, DiscussionAction.POST);
            final TrailEntry line = this.states.changeForDecision(decider, key, number, request.from(), request.to(),
                    reason);
            final Located located = new Located(fresh, this.proposals.find(fresh.id(), number).orElseThrow(() ->
                    ProposalLookup.missing(fresh, number)));
            final boolean unpublished = located.proposal().headRevision() == 0 && request.revision() == 0;
            if (!unpublished) {
                ReviewService.requireNewest(located, request.revision());
            }
            final ProjectDiscussion locked = new ProjectDiscussion(fresh, this.discussions
                    .lockByProposal(located.proposal().id()).orElseThrow(() ->
                            new IllegalStateException(located.displayNumber() + " has no discussion")));
            final List<Post> open = this.posts.lockOpenConcerns(locked.discussion().id());
            final List<DecisionAnswer> answers = answers(request, open, line);
            final TemplateDefinition template = this.lookup.template(fresh);
            final Instant now = line.at();
            final Post post = this.postService.insertFixed(locked, PostKind.DECISION, decider, reason, now);
            final String reviewed = unpublished ? located.proposal().title() : this.revisions
                    .find(located.proposal().id(), request.revision()).orElseThrow().content().title();
            final Decision decision = new Decision(locked.discussion().id(), post.seq(), line.seq(), request.from(),
                    request.to(), request.revision(), reviewed, template.requireState(request.to()).name(), reason,
                    answers);
            this.decisions.insert(decision, located.proposal().id());
            for (final Post concern : open) {
                final String answer = answers.stream().filter(candidate -> Objects.equals(candidate.post(),
                        concern.seq())).findFirst().orElseThrow().answer();
                this.posts.settle(concern.id(), new Concern(ConcernState.OVERRULED, answer, null, now,
                        decider, post.seq()));
                this.events.raise(new DiscussionEvent.ConcernResolved(fresh.key(), locked.discussion().number(),
                        number, concern.seq(), decider, now, true, null));
            }
            this.reviews.closeOpen(locked.discussion().id());
            final boolean closes = template.discussion().afterDecision() == AfterDecision.CLOSED
                    && template.requireState(request.to()).kind() == StateKind.CLOSED;
            this.discussions.setPhase(locked.discussion().id(), closes ? DiscussionPhase.CLOSED
                    : DiscussionPhase.DECIDED);
            this.events.raise(new DiscussionEvent.DecisionMade(fresh.key(), locked.discussion().number(), number,
                    post.seq(), decider, now, request.from(), request.to(), request.revision()));
            return new Decided(decision, post);
        }));
    }

    /**
     * Reads the decisions of a proposal.
     *
     * @param actor  who reads, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @return the decisions, oldest first
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the proposal is missing or hidden
     */
    @NotNull
    @Unmodifiable
    public List<Decision> list(@Nullable final Actor actor, @NotNull final String key, final int number) {
        return this.snapshot.read(() -> this.decisions.list(this.access.findForProposal(actor, key, number,
                DiscussionAction.READ).discussion().id()));
    }

    /**
     * Matches the answers of a request to the open concern posts and the held positions.
     *
     * @param request the request
     * @param open    the posts with an open concern, locked
     * @param line    the trail line of the state change, with the positions held at that moment
     * @return the answers in their fixed order: concern posts by number, then held positions by person; a concern
     *         post without an answer of the decider's takes the answer an author marked on it
     * @throws ApiException {@code 422} for a concern post, hidden or not, that neither the decider nor an author
     *                      answered, or for an answer to nothing open
     */
    @NotNull
    private static List<DecisionAnswer> answers(@NotNull final DecisionRequest request,
                                                @NotNull final List<Post> open,
                                                @NotNull final TrailEntry line) {
        final Map<Integer, String> byPost = new HashMap<>();
        final Map<PersonId, String> byPerson = new HashMap<>();
        for (final DecisionRequest.Answer answer : request.answers()) {
            final boolean duplicate = answer.post() != null
                    ? byPost.put(answer.post(), answer.answer().strip()) != null
                    : byPerson.put(Objects.requireNonNull(answer.person()), answer.answer().strip()) != null;
            if (duplicate) {
                throw ApiException.invalid("Each concern post and each person is answered once");
            }
        }
        final List<DecisionAnswer> answers = new ArrayList<>();
        final List<Integer> unanswered = new ArrayList<>();
        for (final Post post : open) {
            final String given = byPost.remove(post.seq());
            final String answer = given == null || given.isEmpty() ? markedAnswer(post) : given;
            if (answer.isEmpty()) {
                unanswered.add(post.seq());
            } else {
                answers.add(new DecisionAnswer(post.seq(), post.version(), post.author().person(), null, null,
                        answer));
            }
        }
        if (!unanswered.isEmpty()) {
            throw ApiException.invalid(ProblemType.CONCERNS_UNANSWERED, "A decision answers every open concern; "
                    + "posts " + unanswered + " are not answered").with("posts", unanswered);
        }
        if (!byPost.isEmpty()) {
            throw ApiException.invalid("Posts " + byPost.keySet().stream().sorted().toList() + " raise no open "
                    + "concern to answer").with("posts", byPost.keySet().stream().sorted().toList());
        }
        for (final HeldPosition held : line.openPositions()) {
            answers.add(new DecisionAnswer(null, null, held.person(), held.stance(), held.revision(),
                    Objects.requireNonNullElse(byPerson.remove(held.person()), "")));
        }
        if (!byPerson.isEmpty()) {
            throw ApiException.invalid("Only concerns and objections held at the moment of the decision are "
                    + "answered; " + byPerson.size() + " answers name a person holding none");
        }
        return answers;
    }

    /**
     * Returns the answer an author gave to a concern post by marking it as answered in a version: the mark's note,
     * or a sentence naming the version if the note is empty.
     *
     * @param post the concern post
     * @return the answer, empty if no author marked the post
     */
    @NotNull
    private static String markedAnswer(@NotNull final Post post) {
        final Addressed addressed = post.addressed();
        if (addressed == null) {
            return "";
        }
        final String note = addressed.note().strip();
        return note.isEmpty() ? "Answered in version " + addressed.revision() + "." : note;
    }

    /**
     * A decision just made, with its post.
     *
     * @param decision the decision
     * @param post     the decision post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Decided(@NotNull Decision decision, @NotNull Post post) {

        /**
         * Checks the values.
         *
         * @param decision the decision
         * @param post     the decision post
         * @throws NullPointerException if an argument is {@code null}
         */
        public Decided {
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(post, "post");
        }
    }
}
