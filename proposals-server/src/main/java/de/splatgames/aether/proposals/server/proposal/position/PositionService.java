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


package de.splatgames.aether.proposals.server.proposal.position;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sets, withdraws and lists positions.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A person holds at most one position per version; setting another replaces it.</li>
 *   <li>A position is set only on the newest version, so a stance always refers to the text people read now. A
 *       position on an older version can still be withdrawn.</li>
 *   <li>The authors of a proposal take no position on it, in any state: they speak through the text and the
 *       discussion. A position an author holds on the newest version, set before they joined the authors, can
 *       still be changed or withdrawn, so nothing they said is stuck.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * The service is thread-safe. Writes take a shared lock on the proposal, so they run side by side with each other but
 * never interleave with a state change or a publish.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PositionService {

    /**
     * Finds proposals.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Stores positions.
     */
    @NotNull
    private final PositionRepository positions;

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
     * Take part in every position; iterated anew at each position.
     */
    @NotNull
    private final Iterable<PositionListener> listeners;

    /**
     * Creates the service; Spring calls it, with the application's clock if one is defined and the system clock in
     * UTC otherwise.
     *
     * @param lookup       finds proposals
     * @param positions    stores positions
     * @param transactions runs the writes in transactions
     * @param clock        the application's clock, if any
     * @param listeners    take part in every position
     */
    @Autowired
    public PositionService(@NotNull final ProposalLookup lookup,
                           @NotNull final PositionRepository positions,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final ObjectProvider<Clock> clock,
                           @NotNull final ObjectProvider<PositionListener> listeners) {
        this(lookup, positions, transactions, clock.getIfAvailable(Clock::systemUTC), listeners);
    }

    /**
     * Creates the service with a given clock and no listener.
     *
     * @param lookup       finds proposals
     * @param positions    stores positions
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public PositionService(@NotNull final ProposalLookup lookup,
                           @NotNull final PositionRepository positions,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final Clock clock) {
        this(lookup, positions, transactions, clock, List.of());
    }

    /**
     * Creates the service with a given clock.
     *
     * @param lookup       finds proposals
     * @param positions    stores positions
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @param listeners    take part in every position; iterated anew at each position, so a list may still grow
     * @throws NullPointerException if an argument is {@code null}
     */
    public PositionService(@NotNull final ProposalLookup lookup,
                           @NotNull final PositionRepository positions,
                           @NotNull final TransactionTemplate transactions,
                           @NotNull final Clock clock,
                           @NotNull final Iterable<PositionListener> listeners) {
        this.listeners = Objects.requireNonNull(listeners, "listeners");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Sets the actor's position on the newest version without a reason.
     *
     * @param actor    who takes it, or {@code null}
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version, which must be the newest
     * @param stance   the stance
     * @return the position
     * @throws ApiException as {@link #set(Actor, String, int, int, Stance, String)} does
     */
    @NotNull
    public Position set(@Nullable final Actor actor,
                        @NotNull final String key,
                        final int number,
                        final int revision,
                        @NotNull final Stance stance) {
        return this.set(actor, key, number, revision, stance, null);
    }

    /**
     * Sets the actor's position on the newest version, with a reason if one is given.
     *
     * @param actor    who takes it, or {@code null}
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version, which must be the newest
     * @param stance   the stance
     * @param reason   why, written into the proposal's discussion; {@code null} or blank for none
     * @return the position
     * @throws ApiException {@code 404} if the proposal or version is missing or hidden; {@code 401}/{@code 403} if the
     *                      actor may not take positions; {@code 403} with {@link ProblemType#OWN_PROPOSAL} if the
     *                      actor is one of its authors and holds no position on the newest version; {@code 409} with
     *                      {@link ProblemType#NOT_NEWEST_VERSION} if a newer version exists; {@code 422} if a
     *                      listener refuses the reason, which then keeps neither the position nor the reason
     */
    @NotNull
    public Position set(@Nullable final Actor actor,
                        @NotNull final String key,
                        final int number,
                        final int revision,
                        @NotNull final Stance stance,
                        @Nullable final String reason) {
        Objects.requireNonNull(stance, "stance");
        final String why = reason == null || reason.isBlank() ? null : reason.strip();
        final Located found = this.lookup.find(actor, key, number, ProposalAction.TAKE_POSITION);
        final Actor holder = ProposalLookup.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Located located = this.lookup.lock(holder, found.project(), number, false,
                    ProposalAction.TAKE_POSITION);
            this.requireNewest(located, revision);
            this.requireNoAuthor(located, holder, revision);
            final Position position = new Position(revision, holder, stance, this.clock.instant());
            this.positions.set(located.proposal().id(), revision, holder, stance, position.setAt());
            for (final PositionListener listener : this.listeners) {
                listener.taken(located, position, why);
            }
            return position;
        }));
    }

    /**
     * Withdraws the position the actor holds on the newest version, whether set on it or carried over from an older
     * one. What the actor set on older versions stays readable for those versions.
     *
     * @param actor    who withdraws it, or {@code null}
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version, which must be the newest
     * @return {@code true} if the actor held a position; {@code false} changes nothing
     * @throws ApiException {@code 404} if the proposal or version is missing or hidden; {@code 401}/{@code 403} if the
     *                      actor may not take positions; {@code 409} with {@link ProblemType#NOT_NEWEST_VERSION} if a
     *                      newer version exists
     */
    public boolean withdraw(@Nullable final Actor actor,
                            @NotNull final String key,
                            final int number,
                            final int revision) {
        final Located found = this.lookup.find(actor, key, number, ProposalAction.TAKE_POSITION);
        final Actor holder = ProposalLookup.signedIn(actor);
        return Boolean.TRUE.equals(this.transactions.execute(status -> {
            final Located located = this.lookup.lock(holder, found.project(), number, false,
                    ProposalAction.TAKE_POSITION);
            this.requireNewest(located, revision);
            final boolean held = this.positions.list(located.proposal().id(), revision).stream()
                    .anyMatch(position -> position.actor().person().equals(holder.person()));
            if (held) {
                this.positions.withdraw(located.proposal().id(), revision, holder, this.clock.instant());
            }
            return held;
        }));
    }

    /**
     * Lists the positions that count on a version: those set on it and those carried over from older versions,
     * each with the version it was set on.
     *
     * @param actor    who asks, or {@code null}
     * @param key      the project key
     * @param number   the proposal number
     * @param revision the version
     * @return the positions, ordered by person
     * @throws ApiException {@code 404} if the proposal or version is missing or hidden
     */
    @NotNull
    @Unmodifiable
    public List<Position> list(@Nullable final Actor actor,
                               @NotNull final String key,
                               final int number,
                               final int revision) {
        final Located located = this.lookup.find(actor, key, number, ProposalAction.READ);
        this.requireRevision(located, revision);
        return this.positions.list(located.proposal().id(), revision);
    }

    /**
     * Refuses an author a new position on their own proposal. A position they already hold on the version, set
     * before they joined the authors, may still be changed.
     *
     * @param located  the locked proposal
     * @param holder   who takes the position
     * @param revision the newest version
     * @throws ApiException {@code 403} with {@link ProblemType#OWN_PROPOSAL} if the holder is an author and holds no
     *                      position on the version
     */
    private void requireNoAuthor(@NotNull final Located located, @NotNull final Actor holder, final int revision) {
        if (!this.lookup.roles(located.project(), located.proposal().id(), holder).contains(TransitionRole.AUTHOR)) {
            return;
        }
        final boolean held = this.positions.list(located.proposal().id(), revision).stream()
                .anyMatch(position -> position.actor().person().equals(holder.person()));
        if (!held) {
            throw ApiException.forbidden(ProblemType.OWN_PROPOSAL, "You are an author of "
                    + located.displayNumber() + "; its authors take no position on it and speak through the text "
                    + "and the discussion");
        }
    }

    /**
     * Requires a version to exist and to be the newest.
     *
     * @param located  the locked proposal
     * @param revision the version
     * @throws ApiException {@code 404} if it does not exist; {@code 409} with
     *                      {@link ProblemType#NOT_NEWEST_VERSION} if a newer one does
     */
    private void requireNewest(@NotNull final Located located, final int revision) {
        this.requireRevision(located, revision);
        final int newest = located.proposal().headRevision();
        if (revision != newest) {
            throw ApiException.conflict(ProblemType.NOT_NEWEST_VERSION, "Version " + newest + " of "
                    + located.displayNumber() + " is newer; read it and take or withdraw your position there")
                    .with("newest", newest);
        }
    }

    /**
     * Requires a version to exist.
     *
     * @param located  the proposal
     * @param revision the version number
     * @throws ApiException {@code 404} with {@link ProblemType#VERSION_NOT_FOUND} otherwise
     */
    private void requireRevision(@NotNull final Located located, final int revision) {
        if (revision < 1 || revision > located.proposal().headRevision()) {
            throw ApiException.notFound(ProblemType.VERSION_NOT_FOUND, located.displayNumber() + " has no version "
                    + revision);
        }
    }
}
