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

package de.splatgames.aether.proposals.server.discussion.review;

import de.splatgames.aether.proposals.server.discussion.DiscussionAccess;
import de.splatgames.aether.proposals.server.discussion.DiscussionPhase;
import de.splatgames.aether.proposals.server.discussion.DiscussionRepository;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.workflow.StateMove;
import de.splatgames.aether.proposals.server.proposal.workflow.StateMoveListener;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailRepository;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
 * Keeps a proposal's review rounds in step with its state, and extends the open round.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A proposal in a state of kind review has exactly one open round; a proposal in any other state has none.
 *       Entering a state of kind review opens a round in the same transaction as the move, whoever makes it and
 *       however: a state change, a granted ask or a decision. Leaving it closes the round in the same
 *       transaction.</li>
 *   <li>The round is no second review beside the state. Its end is the template's minimum review time: the longest
 *       minimum time of the moves out of the state, counted from the moment the proposal entered it. Every move that
 *       waits for a minimum review time is held by the same clock, so the round, the proposal's page and a refused
 *       decision name the same day.</li>
 *   <li>Opening writes no post and tells nobody: the move into review is told to the authors and deciders already,
 *       once. The round's line is written from its fields by whoever shows it, in the reader's language.</li>
 *   <li>Extending moves the last day to a later one and writes an extension and a trail line together; it moves the
 *       end of the minimum review time by as many days, for the round and for every move that waits for it. The
 *       owner, a decider or the person who opened the round may extend it while it is open, the proposal is in review
 *       under a minimum review time, and its discussion takes posts.</li>
 *   <li>Entering review opens a decided or closed discussion again.</li>
 *   <li>Proposals that stand in review without a round, because they entered it before rounds opened by themselves,
 *       came in by an import or stand in a state whose kind a template change turned into review, get their round
 *       through {@link #reconcile(Project)}; it never removes a round, it closes or opens one.</li>
 * </ul>
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ReviewService implements StateMoveListener {

    /**
     * A day of 24 hours, the unit of the minimum review time.
     */
    private static final Duration DAY = Duration.ofDays(1);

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
     * Stores review rounds.
     */
    @NotNull
    private final ReviewRepository reviews;

    /**
     * Finds and locks proposals.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Writes trail lines.
     */
    @NotNull
    private final TrailRepository trail;

    /**
     * Runs the writes in transactions.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Runs reads in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service with the application's clock, or UTC without one.
     *
     * @param access       finds discussions and checks permissions
     * @param discussions  stores discussions
     * @param reviews      stores review rounds
     * @param lookup       finds and locks proposals
     * @param trail        writes trail lines
     * @param transactions runs the writes in transactions
     * @param snapshot     runs reads in one snapshot
     * @param clock        the application's clock, if any
     */
    @Autowired
    public ReviewService(@NotNull final DiscussionAccess access,
                         @NotNull final DiscussionRepository discussions,
                         @NotNull final ReviewRepository reviews,
                         @NotNull final ProposalLookup lookup,
                         @NotNull final TrailRepository trail,
                         @NotNull final TransactionTemplate transactions,
                         @NotNull final ReadSnapshot snapshot,
                         @NotNull final ObjectProvider<Clock> clock) {
        this(access, discussions, reviews, lookup, trail, transactions, snapshot,
                clock.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Creates the service with a given clock.
     *
     * @param access       finds discussions and checks permissions
     * @param discussions  stores discussions
     * @param reviews      stores review rounds
     * @param lookup       finds and locks proposals
     * @param trail        writes trail lines
     * @param transactions runs the writes in transactions
     * @param snapshot     runs reads in one snapshot
     * @param clock        tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReviewService(@NotNull final DiscussionAccess access,
                         @NotNull final DiscussionRepository discussions,
                         @NotNull final ReviewRepository reviews,
                         @NotNull final ProposalLookup lookup,
                         @NotNull final TrailRepository trail,
                         @NotNull final TransactionTemplate transactions,
                         @NotNull final ReadSnapshot snapshot,
                         @NotNull final Clock clock) {
        this.access = Objects.requireNonNull(access, "access");
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.reviews = Objects.requireNonNull(reviews, "reviews");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.trail = Objects.requireNonNull(trail, "trail");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the template's minimum review time of a state, in days: the longest minimum time of the moves out of
     * it.
     *
     * @param template the template
     * @param state    the key of the state
     * @return the days, 0 where no move out of the state waits for a minimum time
     * @throws NullPointerException if an argument is {@code null}
     */
    public static int minimumDays(@NotNull final TemplateDefinition template, @NotNull final String state) {
        return template.transitionsFrom(Objects.requireNonNull(state, "state")).stream()
                .mapToInt((TransitionDefinition transition) -> transition.guards().minimumReviewDays())
                .max().orElse(0);
    }

    /**
     * Extends the open review round.
     *
     * @param actor  who extends it, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param round  the round the actor saw
     * @param endsOn the new last day, later than the current one
     * @param reason why, required
     * @return the round after the extension, with its new end
     * @throws NullPointerException if {@code key}, {@code endsOn} or {@code reason} is {@code null}
     * @throws ApiException         {@code 404} if the proposal or round is missing; {@code 401}/{@code 403} if the
     *                              actor may not post or is neither the owner, a decider nor the opener;
     *                              {@code 409} if the round is closed or the state has no minimum review time to
     *                              extend, with {@link ProblemType#NOT_IN_REVIEW} if the proposal is not in a review
     *                              state, with {@link ProblemType#DISCUSSION_CLOSED} if the discussion takes no posts;
     *                              {@code 422} for a day not later than the current last day or in the past, or a
     *                              missing reason
     */
    @NotNull
    public ReviewRound extend(@Nullable final Actor actor, @NotNull final String key, final int number,
                              final int round, @NotNull final LocalDate endsOn, @NotNull final String reason) {
        Objects.requireNonNull(endsOn, "endsOn");
        final String why = PostService.requireReason(reason, true);
        this.access.findForProposal(actor, key, number, DiscussionAction.POST);
        final Actor extender = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project project = this.access.lockProject(extender, key, DiscussionAction.POST);
            final Located located = this.lookup.lock(extender, project, number, true, ProposalAction.READ);
            final ProjectDiscussion locked = this.lockDiscussion(located);
            PostService.requireOpen(locked);
            final String state = located.proposal().state();
            final TemplateDefinition template = this.lookup.template(located.project());
            if (template.requireState(state).kind() != StateKind.REVIEW) {
                throw ApiException.conflict(ProblemType.NOT_IN_REVIEW, located.displayNumber() + " is in " + state
                        + ", not in review").with("state", state);
            }
            final int days = minimumDays(template, state);
            if (days == 0) {
                throw ApiException.conflict(located.displayNumber() + " has no minimum review time in " + state
                        + " to extend; a decision does not wait for a day there");
            }
            if (this.reviews.open(locked.discussion().id()).isEmpty()) {
                this.openRound(locked.discussion().id(), located.proposal(), template, located.proposal()
                        .stateEnteredAt(), extender);
            }
            final ReviewRound current = this.reviews.list(locked.discussion().id()).stream()
                    .filter(candidate -> candidate.round() == round).findFirst()
                    .map(found -> this.present(found, template, state, located.proposal().stateEnteredAt()))
                    .orElseThrow(() -> ApiException.notFound(located.displayNumber() + " has no review round "
                            + round));
            if (current.closed()) {
                throw ApiException.conflict("Review round " + round + " of " + located.displayNumber()
                        + " is over");
            }
            final Set<TransitionRole> roles = this.lookup.roles(located.project(), located.proposal().id(),
                    extender);
            if (!roles.contains(TransitionRole.OWNER) && !roles.contains(TransitionRole.DECIDER)
                    && !current.openedBy().person().equals(extender.person())) {
                throw ApiException.forbidden("Only the project owner, the deciders and the person who opened it "
                        + "extend a review round");
            }
            final Instant now = this.clock.instant();
            requireFuture(endsOn, LocalDate.ofInstant(now, this.clock.getZone()));
            if (!endsOn.isAfter(current.endsOn())) {
                throw ApiException.invalid("An extension moves the last day later than " + current.endsOn());
            }
            final Proposal proposal = located.proposal();
            final TrailEntry line = this.trail.append(proposal.id(), new TrailEntry(0, TrailKind.REVIEW_EXTENDED,
                    now, extender, proposal.state(), proposal.state(), why, current.revision(),
                    located.project().templateVersion(), List.of()));
            this.reviews.extend(locked.discussion().id(), round, new ReviewExtension(current.extensions().size() + 1,
                    current.endsOn(), endsOn, now, extender, why, line.seq()), proposal.id());
            return this.reviews.list(locked.discussion().id()).stream()
                    .filter(candidate -> candidate.round() == round).findFirst()
                    .map(found -> this.present(found, template, state, proposal.stateEnteredAt())).orElseThrow();
        }));
    }

    /**
     * Reads the review rounds of a proposal.
     *
     * @param actor  who reads, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @return the rounds, oldest first; the open one with its end as it stands now
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the proposal is missing or hidden
     */
    @NotNull
    @Unmodifiable
    public List<ReviewRound> rounds(@Nullable final Actor actor, @NotNull final String key, final int number) {
        return this.snapshot.read(() -> this.rounds(this.access.findForProposal(actor, key, number,
                DiscussionAction.READ)));
    }

    /**
     * Reads the review rounds of a discussion the caller found.
     *
     * @param found the discussion of a proposal, or a topic, which has none
     * @return the rounds, oldest first; the open one with its end as it stands now
     * @throws NullPointerException if {@code found} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ReviewRound> rounds(@NotNull final ProjectDiscussion found) {
        final UUID discussion = found.discussion().id();
        final List<ReviewRound> rounds = this.reviews.list(discussion);
        if (rounds.stream().allMatch(ReviewRound::closed)) {
            return rounds;
        }
        final Optional<ReviewRepository.Entered> entered = this.reviews.entered(discussion);
        if (entered.isEmpty()) {
            return rounds;
        }
        final TemplateDefinition template = this.lookup.template(found.project());
        return rounds.stream().map(round -> this.present(round, template, entered.get().state(),
                entered.get().enteredAt())).toList();
    }

    /**
     * Brings the review rounds of a project's proposals in step with their states: a proposal in a state of kind
     * review without an open round gets one, counted from the moment it entered the state and opened in the name of
     * whoever made the last entry of its trail; a proposal in another state has its open round closed. Nothing is
     * removed. Runs in its own transaction, or in the caller's.
     *
     * @param project the project
     * @return how many rounds were opened or closed
     * @throws NullPointerException if {@code project} is {@code null}
     */
    public int reconcile(@NotNull final Project project) {
        Objects.requireNonNull(project, "project");
        return Objects.requireNonNull(this.transactions.execute(status -> this.reconcile(project,
                this.lookup.template(project))));
    }

    /**
     * Brings the review rounds in step with states that an import or a template version set without a move.
     *
     * @param project  the project as it stands now, locked exclusively by the caller
     * @param template the template version in force now
     */
    @Override
    public void settled(@NotNull final Project project, @NotNull final TemplateDefinition template) {
        this.reconcile(project, template);
    }

    /**
     * Brings the review rounds of a project's proposals in step with their states, in the caller's transaction.
     *
     * @param project  the project
     * @param template the template version in force
     * @return how many rounds were opened or closed
     */
    private int reconcile(@NotNull final Project project, @NotNull final TemplateDefinition template) {
        int changed = 0;
        for (final ReviewRepository.Standing standing : this.reviews.standings(project.id())) {
            if (inReview(template, standing.state()) == standing.hasOpen()) {
                continue;
            }
            // Read again under the discussion's lock, which every move takes too: a move that ran meanwhile has
            // brought the rounds in step already.
            this.discussions.lockByProposal(standing.proposal());
            final Optional<ReviewRepository.Entered> now = this.reviews.entered(standing.discussion());
            if (now.isEmpty()) {
                continue;
            }
            final boolean inReview = inReview(template, now.get().state());
            if (inReview == this.reviews.open(standing.discussion()).isPresent()) {
                continue;
            }
            if (inReview) {
                final List<TrailEntry> entries = this.trail.list(standing.proposal());
                final Actor opener = entries.isEmpty() ? Actor.person(project.owner()) : entries.getLast().actor();
                this.reviews.insert(standing.discussion(), null, standing.head() == 0 ? null : standing.head(),
                        now.get().enteredAt(), opener, this.endsOn(now.get().enteredAt(),
                                minimumDays(template, now.get().state())));
            } else {
                this.reviews.closeOpen(standing.discussion());
            }
            changed++;
        }
        return changed;
    }

    /**
     * Tells whether a state of a template is of kind review.
     *
     * @param template the template
     * @param state    the key of the state
     * @return {@code true} for a review state; {@code false} for any other and for a key the template lacks
     */
    private static boolean inReview(@NotNull final TemplateDefinition template, @NotNull final String state) {
        return template.findState(state).map(found -> found.kind() == StateKind.REVIEW).orElse(false);
    }

    /**
     * Locks the discussion of a locked proposal.
     *
     * @param located the proposal, locked by the caller
     * @return the discussion
     */
    @NotNull
    private ProjectDiscussion lockDiscussion(@NotNull final Located located) {
        return new ProjectDiscussion(located.project(), this.discussions.lockByProposal(located.proposal().id())
                .orElseThrow(() -> new IllegalStateException(located.displayNumber() + " has no discussion")));
    }

    /**
     * Keeps the review rounds and the discussion in step with a state change: leaving review closes the open round,
     * entering review opens a new one and opens a decided or closed discussion again. A move from one review state
     * into another closes the round of the first and opens one for the second, whose minimum time counts anew.
     *
     * @param move the move, inside its transaction
     */
    @Override
    public void moved(@NotNull final StateMove move) {
        final ProjectDiscussion locked = this.lockDiscussion(move.located());
        final UUID discussion = locked.discussion().id();
        this.reviews.closeOpen(discussion);
        if (move.to().kind() == StateKind.REVIEW) {
            final TemplateDefinition template = this.lookup.template(move.located().project());
            final Proposal proposal = move.located().proposal();
            this.reviews.insert(discussion, null, proposal.headRevision() == 0 ? null : proposal.headRevision(),
                    move.at(), move.actor(), this.endsOn(move.at(), minimumDays(template, move.to().key())));
            if (locked.discussion().phase() != DiscussionPhase.OPEN) {
                this.discussions.setPhase(discussion, DiscussionPhase.OPEN);
            }
        }
    }

    /**
     * Returns how far the extensions of the open round moved the end of the minimum review time.
     *
     * @param located the proposal, read in the caller's transaction
     * @return the days the extensions added, as a duration; zero outside review or without an extension
     */
    @NotNull
    @Override
    public Duration reviewExtension(@NotNull final Located located) {
        final Optional<UUID> discussion = this.discussions.findByProposal(located.proposal().id())
                .map(found -> found.id());
        return discussion.flatMap(this.reviews::open).map(round -> DAY.multipliedBy(round.extendedDays()))
                .orElse(Duration.ZERO);
    }

    /**
     * Opens a round for a proposal standing in review.
     *
     * @param discussion the discussion, locked by the caller
     * @param proposal   the proposal
     * @param template   its template
     * @param at         when it entered the state
     * @param by         in whose name the round opens
     */
    private void openRound(@NotNull final UUID discussion, @NotNull final Proposal proposal,
                           @NotNull final TemplateDefinition template, @NotNull final Instant at,
                           @NotNull final Actor by) {
        this.reviews.insert(discussion, null, proposal.headRevision() == 0 ? null : proposal.headRevision(), at, by,
                this.endsOn(at, minimumDays(template, proposal.state())));
    }

    /**
     * Returns the last day of a round as it opens.
     *
     * @param entered when the proposal entered the state
     * @param days    the minimum review time in days
     * @return the day the minimum time runs out on, in the clock's zone; the day of entering without one
     */
    @NotNull
    private LocalDate endsOn(@NotNull final Instant entered, final int days) {
        return LocalDate.ofInstant(entered.plus(DAY.multipliedBy(days)), this.clock.getZone());
    }

    /**
     * Gives an open round its end as it stands now: the template's minimum review time counted from the moment the
     * proposal entered its state, moved by every extension. A closed round, and a round under a state without a
     * minimum review time, keep their stored last day.
     *
     * @param round     the round as stored
     * @param template  the template the proposal is under now
     * @param state     the key of the proposal's state
     * @param enteredAt when the proposal entered it
     * @return the round with its end
     */
    @NotNull
    private ReviewRound present(@NotNull final ReviewRound round, @NotNull final TemplateDefinition template,
                                @NotNull final String state, @NotNull final Instant enteredAt) {
        final int days = inReview(template, state) ? minimumDays(template, state) : 0;
        if (round.closed() || days == 0) {
            return round;
        }
        final Instant end = enteredAt.plus(DAY.multipliedBy(days + round.extendedDays()));
        return round.withEnd(LocalDate.ofInstant(end, this.clock.getZone()), end);
    }

    /**
     * Refuses a version that is not the newest.
     *
     * @param located  the proposal
     * @param revision the version
     * @throws ApiException {@code 409} with {@link ProblemType#NOT_NEWEST_VERSION}
     */
    public static void requireNewest(@NotNull final Located located, final int revision) {
        final int head = located.proposal().headRevision();
        if (revision != head || head == 0) {
            throw ApiException.conflict(ProblemType.NOT_NEWEST_VERSION, head == 0 ? located.displayNumber()
                    + " has no published version yet" : "The newest version of " + located.displayNumber()
                    + " is " + head + ", not " + revision).with("headRevision", head);
        }
    }

    /**
     * Refuses a last day in the past.
     *
     * @param endsOn the day
     * @param today  today
     * @throws ApiException {@code 422}
     */
    private static void requireFuture(@NotNull final LocalDate endsOn, @NotNull final LocalDate today) {
        if (endsOn.isBefore(today)) {
            throw ApiException.invalid("The last day of a review round is today or later, not " + endsOn);
        }
    }
}
