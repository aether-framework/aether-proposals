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


package de.splatgames.aether.proposals.server.proposal.workflow;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalRepository;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.position.Position;
import de.splatgames.aether.proposals.server.proposal.position.PositionRepository;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.revision.RevisionRepository;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Moves proposals between states under the template's rules and keeps the decision trail.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A state change names the state the actor saw; if the proposal moved since, the change is refused with
 *       {@link ProblemType#STATE_CHANGED} and nothing is written.</li>
 *   <li>A change passes only if {@link TransitionRules} finds no refusal; otherwise it is refused with
 *       {@link ProblemType#TRANSITION_REFUSED} and every reason.</li>
 *   <li>A state of kind {@link StateKind#ACCEPTED}, {@link StateKind#DELIVERED} or {@link StateKind#CLOSED} is
 *       decided or final; a plain change into one is refused with {@link ProblemType#DECISION_REQUIRED}. Only a
 *       decision reaches it, through {@link #changeForDecision}, which runs inside the decision's transaction.</li>
 *   <li>The one exception is a withdrawal, through {@link #withdraw}: an author takes the proposal into a closed state
 *       the template lets authors reach. It is the authors' own step, not a decision, so it needs no decision post;
 *       the template's rules (a reason, for example) still apply, judged for the author role alone.</li>
 *   <li>A passing change and its trail entry are written in one transaction: the trail always ends in the current
 *       state. The entry records the concerns and objections held on the newest version at that moment.</li>
 *   <li>Every {@link StateMoveListener} takes part in a passing change, inside the same transaction, after its trail
 *       entry is written.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * The service is thread-safe. A change holds the proposal's exclusive lock, and positions take a shared lock, so the
 * objections a guard counts are exactly those committed before the change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class StateService {

    /**
     * The longest reason, in characters.
     */
    public static final int REASON_LENGTH = 20_000;

    /**
     * Finds proposals and answers role and template questions.
     */
    @NotNull
    private final ProposalLookup lookup;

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
     * Stores positions.
     */
    @NotNull
    private final PositionRepository positions;

    /**
     * Stores the trail.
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
     * Take part in every move; iterated anew at each move.
     */
    @NotNull
    private final Iterable<StateMoveListener> listeners;

    /**
     * Tells who may read the reason of a hidden decision; asked anew at each read.
     */
    @NotNull
    private final Supplier<HiddenReasonReaders> readers;

    /**
     * Creates the service; Spring calls it, with the application's clock if one is defined and the system clock in
     * UTC otherwise.
     *
     * @param lookup       finds proposals
     * @param proposals    stores proposals
     * @param revisions    stores versions
     * @param positions    stores positions
     * @param trail        stores the trail
     * @param transactions runs the writes in transactions
     * @param clock        the application's clock, if any
     * @param listeners    the beans that take part in every move
     * @param readers      tells who may read the reason of a hidden decision, if a bean does
     */
    @Autowired
    public StateService(@NotNull final ProposalLookup lookup,
                        @NotNull final ProposalRepository proposals,
                        @NotNull final RevisionRepository revisions,
                        @NotNull final PositionRepository positions,
                        @NotNull final TrailRepository trail,
                        @NotNull final TransactionTemplate transactions,
                        @NotNull final ObjectProvider<Clock> clock,
                        @NotNull final ObjectProvider<StateMoveListener> listeners,
                        @NotNull final ObjectProvider<HiddenReasonReaders> readers) {
        this(lookup, proposals, revisions, positions, trail, transactions, clock.getIfAvailable(Clock::systemUTC),
                listeners, () -> readers.getIfAvailable(() -> HiddenReasonReaders.NOBODY));
    }

    /**
     * Creates the service with a given clock.
     *
     * @param lookup       finds proposals
     * @param proposals    stores proposals
     * @param revisions    stores versions
     * @param positions    stores positions
     * @param trail        stores the trail
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @param listeners    take part in every move; iterated anew at each move, so a list may still grow
     * @throws NullPointerException if an argument is {@code null}
     */
    public StateService(@NotNull final ProposalLookup lookup,
                        @NotNull final ProposalRepository proposals,
                        @NotNull final RevisionRepository revisions,
                        @NotNull final PositionRepository positions,
                        @NotNull final TrailRepository trail,
                        @NotNull final TransactionTemplate transactions,
                        @NotNull final Clock clock,
                        @NotNull final Iterable<StateMoveListener> listeners) {
        this(lookup, proposals, revisions, positions, trail, transactions, clock, listeners,
                () -> HiddenReasonReaders.NOBODY);
    }

    /**
     * Creates the service with a given clock and a given rule for hidden reasons.
     *
     * @param lookup       finds proposals
     * @param proposals    stores proposals
     * @param revisions    stores versions
     * @param positions    stores positions
     * @param trail        stores the trail
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @param listeners    take part in every move; iterated anew at each move, so a list may still grow
     * @param readers      gives the rule who may read the reason of a hidden decision; asked at each read
     * @throws NullPointerException if an argument is {@code null}
     */
    public StateService(@NotNull final ProposalLookup lookup,
                        @NotNull final ProposalRepository proposals,
                        @NotNull final RevisionRepository revisions,
                        @NotNull final PositionRepository positions,
                        @NotNull final TrailRepository trail,
                        @NotNull final TransactionTemplate transactions,
                        @NotNull final Clock clock,
                        @NotNull final Iterable<StateMoveListener> listeners,
                        @NotNull final Supplier<HiddenReasonReaders> readers) {
        this.readers = Objects.requireNonNull(readers, "readers");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.trail = Objects.requireNonNull(trail, "trail");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.listeners = Objects.requireNonNull(listeners, "listeners");
    }

    /**
     * Withdraws a proposal as one of its authors: moves it into a closed state that the template lets authors reach
     * from the current state. Unlike every other move into a closed state this needs no decision, since it is the
     * authors' own step; the transition's rules, such as a required reason, are judged for the author role alone, so
     * an owner who also wrote the proposal cannot reject it this way. Leaving review closes the open review round as
     * a plain change does.
     *
     * @param actor  who withdraws, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param from   the state the author saw
     * @param to     the closed target state, for example {@code withdrawn}
     * @param reason why, or {@code null}
     * @return the new trail entry
     * @throws NullPointerException if {@code from} or {@code to} is {@code null}
     * @throws ApiException         {@code 401} if nobody is signed in; {@code 403} with
     *                              {@link ProblemType#NOT_THE_AUTHOR} if the actor is no author of the proposal;
     *                              {@code 404} if the proposal is missing or hidden; {@code 409} with
     *                              {@link ProblemType#STATE_CHANGED} if it moved since, or with
     *                              {@link ProblemType#TRANSITION_REFUSED} if the template does not let authors make
     *                              the change now; {@code 422} if {@code to} is no closed state or the reason is too
     *                              long
     */
    @NotNull
    public TrailEntry withdraw(@Nullable final Actor actor,
                               @NotNull final String key,
                               final int number,
                               @NotNull final String from,
                               @NotNull final String to,
                               @Nullable final String reason) {
        return this.move(actor, key, number, from, to, reason, Mode.WITHDRAWAL);
    }

    /**
     * Moves a proposal to another state.
     *
     * @param actor  who moves it, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param from   the state the actor saw
     * @param to     the target state
     * @param reason why; required by some transitions, at most {@value #REASON_LENGTH} characters
     * @return the new trail entry
     * @throws ApiException {@code 404}; {@code 401}/{@code 403} if the actor may not change states; {@code 409} with
     *                      {@link ProblemType#STATE_CHANGED} if the proposal is no longer in {@code from}, with
     *                      {@link ProblemType#TRANSITION_REFUSED} if the template's rules refuse, with
     *                      {@link ProblemType#DECISION_REQUIRED} if {@code to} is a decided or final state;
     *                      {@code 422} for a too long reason
     */
    @NotNull
    public TrailEntry change(@Nullable final Actor actor,
                             @NotNull final String key,
                             final int number,
                             @NotNull final String from,
                             @NotNull final String to,
                             @Nullable final String reason) {
        return this.move(actor, key, number, from, to, reason, Mode.PLAIN);
    }

    /**
     * Moves a proposal to another state as part of a decision, which may reach decided and final states. It runs in
     * the caller's transaction, which records the decision with the move.
     *
     * @param actor  who decides, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param from   the state the actor saw
     * @param to     the target state
     * @param reason why, at most {@value #REASON_LENGTH} characters
     * @return the new trail entry
     * @throws IllegalStateException if no transaction is active
     * @throws ApiException          as {@link #change}, but never with {@link ProblemType#DECISION_REQUIRED}
     */
    @NotNull
    public TrailEntry changeForDecision(@Nullable final Actor actor,
                                        @NotNull final String key,
                                        final int number,
                                        @NotNull final String from,
                                        @NotNull final String to,
                                        @Nullable final String reason) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A decision moves a proposal inside the transaction that records it");
        }
        return this.move(actor, key, number, from, to, reason, Mode.DECISION);
    }

    /**
     * Moves a proposal to another state.
     *
     * @param actor    who moves it, or {@code null}
     * @param key      the project key
     * @param number   the proposal number
     * @param from     the state the actor saw
     * @param to       the target state
     * @param reason   why
     * @param mode     whether the move is a plain change, part of a decision or a withdrawal
     * @return the new trail entry
     * @throws ApiException as {@link #change}, {@link #changeForDecision} or {@link #withdraw}, by {@code mode}
     */
    @NotNull
    private TrailEntry move(@Nullable final Actor actor,
                            @NotNull final String key,
                            final int number,
                            @NotNull final String from,
                            @NotNull final String to,
                            @Nullable final String reason,
                            @NotNull final Mode mode) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        final String note = note(reason);
        final Located found = this.lookup.find(actor, key, number, ProposalAction.CHANGE_STATE);
        final Actor mover = ProposalLookup.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Located located = this.lookup.lock(mover, found.project(), number, true,
                    ProposalAction.CHANGE_STATE);
            final Proposal proposal = located.proposal();
            requireState(located, from);
            final Facts facts = this.facts(located);
            final Instant now = this.clock.instant();
            final Set<TransitionRole> held = this.lookup.roles(located.project(), proposal.id(), mover);
            if (mode == Mode.WITHDRAWAL) {
                requireWithdrawal(located, held, facts.template().findState(to).orElse(null));
            }
            final TransitionVerdict verdict = TransitionRules.judge(facts.template(), new TransitionAttempt(from, to,
                    mode == Mode.WITHDRAWAL ? Set.of(TransitionRole.AUTHOR) : held, note, facts.head(),
                    facts.objections(), this.reviewStart(located), now));
            requireAllowed(verdict);
            final StateDefinition target = facts.template().requireState(to);
            if (mode == Mode.PLAIN && decided(target.kind())) {
                throw ApiException.conflict(ProblemType.DECISION_REQUIRED, target.name() + " is reached only by a "
                        + "decision, which gives its reason where the template asks for one and answers every open "
                        + "concern; post it to the "
                        + "decisions of " + located.displayNumber()).with("decisions", "/api/v1/projects/"
                        + located.project().key() + "/proposals/" + number + "/decisions");
            }
            final List<PersonId> granted = new ArrayList<>();
            openAsks(this.trail.list(proposal.id())).stream().filter(entry -> entry.to().equals(to))
                    .map(entry -> entry.actor().person())
                    .filter(person -> !granted.contains(person) && !person.equals(mover.person()))
                    .forEach(granted::add);
            final LinkedHashSet<PersonId> told = new LinkedHashSet<>(this.proposals.authors(proposal.id()));
            told.addAll(this.actingIn(located, facts.template(), to));
            told.remove(mover.person());
            this.proposals.setState(proposal.id(), to, now);
            final TrailEntry line = this.trail.append(proposal.id(), new TrailEntry(0, TrailKind.TRANSITION, now,
                    mover, from, to, note, proposal.headRevision() == 0 ? null : proposal.headRevision(),
                    located.project().templateVersion(), facts.held()));
            final StateMove move = new StateMove(located, mover, facts.template().requireState(from), target, now,
                    mode == Mode.DECISION, note.isEmpty() ? null : note, List.copyOf(told), granted);
            for (final StateMoveListener listener : this.listeners) {
                listener.moved(move);
            }
            return line;
        }));
    }

    /**
     * Asks those who may make a state change to make it, without moving the proposal. The ask is written to the trail
     * with the concerns and objections held at that moment, and stays open until the proposal changes state.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @param from   the state the actor saw
     * @param to     the state asked for
     * @param reason a note for those who decide, at most {@value #REASON_LENGTH} characters; may be empty
     * @return the new trail entry
     * @throws ApiException {@code 404}; {@code 401}/{@code 403} if the actor may not change states; {@code 409} with
     *                      {@link ProblemType#STATE_CHANGED} if the proposal is no longer in {@code from}, with
     *                      {@link ProblemType#TRANSITION_REFUSED} if the template does not let the actor ask or the
     *                      newest version lacks what {@code to} requires, with {@link ProblemType#ASK_OPEN} if the
     *                      same ask is still open; {@code 422} for a too long reason
     */
    @NotNull
    public TrailEntry ask(@Nullable final Actor actor,
                          @NotNull final String key,
                          final int number,
                          @NotNull final String from,
                          @NotNull final String to,
                          @Nullable final String reason) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        final String note = note(reason);
        final Located found = this.lookup.find(actor, key, number, ProposalAction.CHANGE_STATE);
        final Actor asker = ProposalLookup.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Located located = this.lookup.lock(asker, found.project(), number, true,
                    ProposalAction.CHANGE_STATE);
            final Proposal proposal = located.proposal();
            requireState(located, from);
            final Facts facts = this.facts(located);
            final Instant now = this.clock.instant();
            final TransitionVerdict verdict = TransitionRules.judgeAsk(facts.template(), new TransitionAttempt(from,
                    to, this.lookup.roles(located.project(), proposal.id(), asker), note, facts.head(),
                    facts.objections(), this.reviewStart(located), now));
            requireAllowed(verdict);
            final Optional<TrailEntry> open = openAsks(this.trail.list(proposal.id())).stream()
                    .filter(entry -> entry.to().equals(to)).findFirst();
            if (open.isPresent()) {
                throw ApiException.conflict(ProblemType.ASK_OPEN, "The move of " + located.displayNumber() + " to "
                        + to + " was already asked for and is still open").with("asked", open.get().seq());
            }
            final TrailEntry asked = this.trail.append(proposal.id(), new TrailEntry(0, TrailKind.ASKED, now, asker,
                    from, to, note, proposal.headRevision() == 0 ? null : proposal.headRevision(),
                    located.project().templateVersion(), facts.held()));
            final List<PersonId> recipients = new ArrayList<>(this.waitingFor(located, asked));
            recipients.remove(asker.person());
            final StateAsk told = new StateAsk(located, asked, recipients);
            this.listeners.forEach(listener -> listener.asked(told));
            return asked;
        }));
    }

    /**
     * Declines the open ask for a state change, with a reason, so the asker hears why the move is not made now. The
     * proposal stays where it is; the asker may ask again. Only a person who could make the move declines it.
     *
     * @param actor  who declines, or {@code null} if nobody is signed in
     * @param key    the project key
     * @param number the proposal number
     * @param to     the state that was asked for
     * @param reason why, required
     * @return the trail entry of the decline
     * @throws ApiException {@code 401} without an actor; {@code 404} for a project or proposal the actor may not see;
     *                      {@code 409} with {@link ProblemType#ASK_NOT_OPEN} if no ask for {@code to} is open, with
     *                      {@link ProblemType#TRANSITION_REFUSED} if the actor could not make the move; {@code 422}
     *                      for a missing or too long reason
     */
    @NotNull
    public TrailEntry decline(@Nullable final Actor actor,
                              @NotNull final String key,
                              final int number,
                              @NotNull final String to,
                              @Nullable final String reason) {
        Objects.requireNonNull(to, "to");
        final String note = note(reason);
        if (note.isEmpty()) {
            throw ApiException.invalid("Declining an ask needs a reason, so the asker knows what to change");
        }
        final Located found = this.lookup.find(actor, key, number, ProposalAction.CHANGE_STATE);
        final Actor decliner = ProposalLookup.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Located located = this.lookup.lock(decliner, found.project(), number, true,
                    ProposalAction.CHANGE_STATE);
            final Proposal proposal = located.proposal();
            final List<TrailEntry> open = openAsks(this.trail.list(proposal.id())).stream()
                    .filter(entry -> entry.to().equals(to)).toList();
            if (open.isEmpty()) {
                throw ApiException.conflict(ProblemType.ASK_NOT_OPEN, "Nobody is waiting for " + located
                        .displayNumber() + " to move to " + to + "; the ask was answered or never made")
                        .with("state", proposal.state());
            }
            final TemplateDefinition template = this.lookup.template(located.project());
            final Set<TransitionRole> held = this.lookup.roles(located.project(), proposal.id(), decliner);
            final Optional<TransitionDefinition> transition = template.findTransition(proposal.state(), to);
            if (transition.isEmpty() || Collections.disjoint(transition.get().who(), held)) {
                throw ApiException.conflict(ProblemType.TRANSITION_REFUSED, "Only who may move "
                        + located.displayNumber() + " to " + to + " can decline the ask for it");
            }
            final TrailEntry declined = this.trail.append(proposal.id(), new TrailEntry(0, TrailKind.ASK_DECLINED,
                    this.clock.instant(), decliner, proposal.state(), to, note,
                    proposal.headRevision() == 0 ? null : proposal.headRevision(),
                    located.project().templateVersion(), List.of()));
            final List<PersonId> askers = new ArrayList<>();
            open.forEach(entry -> {
                if (!askers.contains(entry.actor().person()) && !entry.actor().person().equals(decliner.person())) {
                    askers.add(entry.actor().person());
                }
            });
            final StateAsk told = new StateAsk(located, declined, askers);
            this.listeners.forEach(listener -> listener.asked(told));
            return declined;
        }));
    }

    /**
     * Returns the people an ask waits for: everyone who holds a role that may make the move, as the project and the
     * proposal stand now. The owner comes first, then the deciders, then the authors; the asker is not left out.
     *
     * @param located the proposal
     * @param ask     the ask
     * @return the people, each once; empty if the template no longer has the move
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PersonId> waitingFor(@NotNull final Located located, @NotNull final TrailEntry ask) {
        Objects.requireNonNull(located, "located");
        Objects.requireNonNull(ask, "ask");
        final Project project = located.project();
        final Optional<TransitionDefinition> transition = this.lookup.template(project)
                .findTransition(located.proposal().state(), ask.to());
        if (transition.isEmpty()) {
            return List.of();
        }
        final Set<TransitionRole> who = transition.get().who();
        final LinkedHashSet<PersonId> people = new LinkedHashSet<>();
        if (who.contains(TransitionRole.OWNER)) {
            people.add(project.owner());
        }
        if (who.contains(TransitionRole.DECIDER)) {
            project.deciders().stream().sorted(Comparator.comparing(PersonId::value)).forEach(people::add);
        }
        if (who.contains(TransitionRole.AUTHOR)) {
            people.addAll(this.proposals.authors(located.proposal().id()));
        }
        return List.copyOf(people);
    }

    /**
     * Returns the people who act on a proposal in a state: everyone who holds a role that may make a move out of it,
     * the owner first, then the deciders, then the authors. A final state has nobody.
     *
     * @param located  the proposal
     * @param template the project's template
     * @param state    the state's key
     * @return the people, each once
     */
    @NotNull
    @Unmodifiable
    private List<PersonId> actingIn(@NotNull final Located located, @NotNull final TemplateDefinition template,
                                    @NotNull final String state) {
        final Set<TransitionRole> who = EnumSet.noneOf(TransitionRole.class);
        template.transitions().stream().filter(transition -> transition.from().equals(state))
                .forEach(transition -> who.addAll(transition.who()));
        final LinkedHashSet<PersonId> people = new LinkedHashSet<>();
        if (who.contains(TransitionRole.OWNER)) {
            people.add(located.project().owner());
        }
        if (who.contains(TransitionRole.DECIDER)) {
            located.project().deciders().stream().sorted(Comparator.comparing(PersonId::value)).forEach(people::add);
        }
        if (who.contains(TransitionRole.AUTHOR)) {
            people.addAll(this.proposals.authors(located.proposal().id()));
        }
        return List.copyOf(people);
    }

    /**
     * Returns the asks of a trail that are still open: those written since the proposal last changed state and not
     * declined since. A decline closes the asks for its target state only; a new version closes none.
     *
     * @param trail the trail, oldest first
     * @return the open asks, oldest first
     * @throws NullPointerException if {@code trail} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<TrailEntry> openAsks(@NotNull final List<TrailEntry> trail) {
        final List<TrailEntry> open = new ArrayList<>();
        for (final TrailEntry entry : trail) {
            if (entry.kind() == TrailKind.ASKED) {
                open.add(entry);
            } else if (entry.kind() == TrailKind.ASK_DECLINED) {
                open.removeIf(asked -> asked.to().equals(entry.to()));
            } else if (entry.kind().moves()) {
                open.clear();
            }
        }
        return List.copyOf(open);
    }

    /**
     * Returns the declines of a trail that still stand: written since the proposal last changed state, and not
     * followed by a new ask for the same state.
     *
     * @param trail the trail, oldest first
     * @return the declines, oldest first
     * @throws NullPointerException if {@code trail} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<TrailEntry> standingDeclines(@NotNull final List<TrailEntry> trail) {
        final List<TrailEntry> standing = new ArrayList<>();
        for (final TrailEntry entry : trail) {
            if (entry.kind() == TrailKind.ASK_DECLINED) {
                standing.removeIf(declined -> declined.to().equals(entry.to()));
                standing.add(entry);
            } else if (entry.kind() == TrailKind.ASKED) {
                standing.removeIf(declined -> declined.to().equals(entry.to()));
            } else if (entry.kind().moves()) {
                standing.clear();
            }
        }
        return List.copyOf(standing);
    }

    /**
     * Returns the open asks of a proposal.
     *
     * @param located the proposal, already readable for the asker
     * @return the open asks, oldest first
     */
    @NotNull
    @Unmodifiable
    public List<TrailEntry> openAsks(@NotNull final Located located) {
        return openAsks(this.trail.list(located.proposal().id()));
    }

    /**
     * Returns the declines of asks of a proposal that still stand.
     *
     * @param located the proposal, already readable for the reader
     * @return the declines, oldest first
     */
    @NotNull
    @Unmodifiable
    public List<TrailEntry> standingDeclines(@NotNull final Located located) {
        return standingDeclines(this.trail.list(located.proposal().id()));
    }

    /**
     * Returns the state changes the template offers from the proposal's current state, each with the verdict for the
     * actor as things stand. Guards that depend on the reason are judged as if one will be given.
     *
     * @param actor   who asks, or {@code null}
     * @param located the proposal
     * @return the options in template order
     */
    @NotNull
    @Unmodifiable
    public List<TransitionOption> options(@Nullable final Actor actor, @NotNull final Located located) {
        final Proposal proposal = located.proposal();
        final Facts facts = this.facts(located);
        final Instant now = this.clock.instant();
        final Set<TransitionRole> roles = this.lookup.roles(located.project(), proposal.id(), actor);
        final Instant start = this.reviewStart(located);
        return facts.template().transitionsFrom(proposal.state()).stream().map((TransitionDefinition transition) -> {
            final TransitionAttempt attempt = new TransitionAttempt(proposal.state(), transition.to(), roles, "reason",
                    facts.head(), facts.objections(), start, now);
            return new TransitionOption(transition, TransitionRules.judge(facts.template(), attempt),
                    transition.ask().isEmpty() ? null : TransitionRules.judgeAsk(facts.template(), attempt));
        }).toList();
    }

    /**
     * Returns a proposal's decision trail.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @return the entries, oldest first; an entry of a decision whose post a moderator hid comes without its reason
     *         unless {@link HiddenReasonReaders} lets the reader read it
     * @throws ApiException {@code 404} if the proposal is missing or hidden
     */
    @NotNull
    @Unmodifiable
    public List<TrailEntry> trail(@Nullable final Actor actor, @NotNull final String key, final int number) {
        final Located located = this.lookup.find(actor, key, number, ProposalAction.READ);
        final List<TrailEntry> entries = this.trail.list(located.proposal().id());
        final Set<Integer> hidden = this.trail.hiddenDecisions(located.proposal().id());
        if (hidden.isEmpty()) {
            return entries;
        }
        final HiddenReasonReaders rule = this.readers.get();
        return entries.stream().map(entry -> hidden.contains(entry.seq())
                && !rule.mayRead(actor, located.project(), entry) ? entry.withoutReason() : entry).toList();
    }

    /**
     * Returns the moment the minimum review time of the current state counts from: the moment the proposal entered
     * the state, moved later by every extension a listener reports, so that an extended review holds the moves that
     * wait for a minimum review time until its new end.
     *
     * @param located the proposal
     * @return the moment
     */
    @NotNull
    private Instant reviewStart(@NotNull final Located located) {
        Instant start = located.proposal().stateEnteredAt();
        for (final StateMoveListener listener : this.listeners) {
            final Duration extension = listener.reviewExtension(located);
            if (extension.isNegative()) {
                throw new IllegalStateException("A review extension is never negative: " + extension);
            }
            start = start.plus(extension);
        }
        return start;
    }

    /**
     * Strips a reason and checks its length.
     *
     * @param reason the reason, or {@code null}
     * @return the stripped reason, empty for none
     * @throws ApiException {@code 422} if it is too long or holds a NUL character
     */
    @NotNull
    private static String note(@Nullable final String reason) {
        final String note = reason == null ? "" : reason.strip();
        if (note.length() > REASON_LENGTH || note.indexOf('\0') >= 0) {
            throw ApiException.invalid("The reason must have at most " + REASON_LENGTH + " characters and no NUL "
                    + "character");
        }
        return note;
    }

    /**
     * Tells whether a state of a kind is decided or final, so that only a decision reaches it.
     *
     * @param kind the kind
     * @return {@code true} for {@link StateKind#ACCEPTED}, {@link StateKind#DELIVERED} and {@link StateKind#CLOSED}
     */
    public static boolean decided(@NotNull final StateKind kind) {
        return kind == StateKind.ACCEPTED || kind == StateKind.DELIVERED || kind == StateKind.CLOSED;
    }

    /**
     * Requires the proposal to be in the state the actor saw.
     *
     * @param located the locked proposal
     * @param from    the state the actor saw
     * @throws ApiException {@code 409} with {@link ProblemType#STATE_CHANGED} and the current state otherwise
     */
    private static void requireState(@NotNull final Located located, @NotNull final String from) {
        final String state = located.proposal().state();
        if (!state.equals(from)) {
            throw ApiException.conflict(ProblemType.STATE_CHANGED, located.displayNumber() + " is now in " + state
                    + ", not " + from + "; reload it and decide again").with("state", state);
        }
    }

    /**
     * Requires a withdrawal to go into a closed state and the actor to be one of the proposal's authors.
     *
     * @param located the proposal
     * @param held    the roles the actor holds for it
     * @param target  the target state, or {@code null} if the template has none of that key; the transition judgement
     *                then refuses the move as unknown
     * @throws ApiException {@code 422} if the target is a state that is not closed; {@code 403} with
     *                      {@link ProblemType#NOT_THE_AUTHOR} if the actor is no author
     */
    private static void requireWithdrawal(@NotNull final Located located,
                                          @NotNull final Set<TransitionRole> held,
                                          @Nullable final StateDefinition target) {
        if (target != null && target.kind() != StateKind.CLOSED) {
            throw ApiException.invalid(target.name() + " is not a closed state; a withdrawal ends a proposal");
        }
        if (!held.contains(TransitionRole.AUTHOR)) {
            throw ApiException.forbidden(ProblemType.NOT_THE_AUTHOR, "Only an author of "
                    + located.displayNumber() + " can withdraw it");
        }
    }

    /**
     * Requires a verdict to allow the change.
     *
     * @param verdict the verdict
     * @throws ApiException {@code 409} with {@link ProblemType#TRANSITION_REFUSED} and every refusal otherwise
     */
    private static void requireAllowed(@NotNull final TransitionVerdict verdict) {
        if (!verdict.allowed()) {
            throw ApiException.conflict(ProblemType.TRANSITION_REFUSED, verdict.refusals().stream()
                    .map(Refusal::detail).reduce((left, right) -> left + "; " + right).orElse("Refused"))
                    .with("refusals", verdict.refusals());
        }
    }

    /**
     * Gathers what the rules judge: the current template, the newest version under it, and the positions on it.
     *
     * @param located the proposal
     * @return the facts
     */
    @NotNull
    private Facts facts(@NotNull final Located located) {
        final Project project = located.project();
        final Proposal proposal = located.proposal();
        final TemplateDefinition template = this.lookup.template(project);
        if (proposal.headRevision() == 0) {
            return new Facts(template, null, 0, List.of());
        }
        final Revision head = this.revisions.find(proposal.id(), proposal.headRevision()).orElseThrow(() ->
                new IllegalStateException(located.displayNumber() + " lost its version " + proposal.headRevision()));
        final List<Position> held = this.positions.list(proposal.id(), head.number());
        final int objections = (int) held.stream().filter(position -> position.stance() == Stance.OBJECTION).count();
        return new Facts(template, this.lookup.current(project, head.content(), head.templateVersion()), objections,
                held.stream().filter(position -> position.stance() != Stance.SUPPORT)
                        .map(position -> new HeldPosition(position.actor().person(), position.stance(),
                                position.revision())).toList());
    }

    /**
     * What the rules judge.
     *
     * @param template   the current template
     * @param head       the newest version's text under it, {@code null} before the first version
     * @param objections how many objections are held on the newest version
     * @param held       the concerns and objections held on it, ordered by person
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Facts(@NotNull TemplateDefinition template,
                         @Nullable ProposalContent head,
                         int objections,
                         @NotNull List<HeldPosition> held) {
    }

    /**
     * What kind of move a state change is.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Mode {
        /**
         * A plain change; decided and final states are refused.
         */
        PLAIN,
        /**
         * The state change of a decision, inside the decision's transaction.
         */
        DECISION,
        /**
         * An author's withdrawal into a closed state.
         */
        WITHDRAWAL
    }
}
