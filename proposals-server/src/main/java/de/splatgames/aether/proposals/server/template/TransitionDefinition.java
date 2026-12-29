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


package de.splatgames.aether.proposals.server.template;

import com.fasterxml.jackson.annotation.JsonCreator;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A move from one state to another: who may make it, who may ask for it, and which guards it must pass.
 *
 * <p>Asking is for processes where only some people decide but others start the step, such as an author who asks
 * the owner to open the review. An ask changes nothing; it is written to the trail for those in {@code who} to act
 * on, and it stays open until the proposal changes state.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param from   the key of the state the proposal is in
 * @param to     the key of the state it moves to
 * @param who    the roles that may make the move; at least one; kept in the order of {@link TransitionRole}
 * @param guards the conditions the move must meet
 * @param ask    the roles that may ask for the move without making it; empty if nobody may; kept in the order of
 *               {@link TransitionRole}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TransitionDefinition(@NotNull String from,
                                   @NotNull String to,
                                   @NotNull @Unmodifiable Set<TransitionRole> who,
                                   @NotNull Guards guards,
                                   @NotNull @Unmodifiable Set<TransitionRole> ask) {

    /**
     * Checks the values, copies the roles in their fixed order and turns missing guards and roles into none. A stored
     * definition from before asking existed has no {@code ask} and reads as nobody may ask.
     *
     * @param from   the key of the state the proposal is in
     * @param to     the key of the target state
     * @param who    the roles that may make the move, or {@code null} for none
     * @param guards the guards, or {@code null} for none
     * @param ask    the roles that may ask for the move, or {@code null} for none
     * @throws NullPointerException if {@code from} or {@code to} is {@code null}, or a role set holds {@code null}
     */
    @JsonCreator
    public TransitionDefinition(@NotNull final String from,
                                @NotNull final String to,
                                @Nullable final Set<TransitionRole> who,
                                @Nullable final Guards guards,
                                @Nullable final Set<TransitionRole> ask) {
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.who = who == null ? Set.of() : Collections.unmodifiableSet(new TreeSet<>(who));
        this.guards = guards == null ? Guards.NONE : guards;
        this.ask = ask == null ? Set.of() : Collections.unmodifiableSet(new TreeSet<>(ask));
    }

    /**
     * Creates a move nobody may ask for.
     *
     * @param from   the key of the state the proposal is in
     * @param to     the key of the target state
     * @param who    the roles that may make the move, or {@code null} for none
     * @param guards the guards, or {@code null} for none
     * @throws NullPointerException if {@code from} or {@code to} is {@code null}, or {@code who} holds {@code null}
     */
    public TransitionDefinition(@NotNull final String from,
                                @NotNull final String to,
                                @Nullable final Set<TransitionRole> who,
                                @Nullable final Guards guards) {
        this(from, to, who, guards, null);
    }

    /**
     * Returns this move with the roles that may ask for it.
     *
     * @param roles the roles that may ask
     * @return a copy with {@code ask} replaced
     * @throws NullPointerException if {@code roles} is or holds {@code null}
     */
    @NotNull
    public TransitionDefinition askedBy(@NotNull final Set<TransitionRole> roles) {
        return new TransitionDefinition(this.from, this.to, this.who, this.guards, Objects.requireNonNull(roles,
                "roles"));
    }

    /**
     * Returns a transition from several states to one, each with the same roles and guards.
     *
     * @param from   the keys of the states the proposal may be in
     * @param to     the key of the target state
     * @param who    the roles that may make the move
     * @param guards the guards
     * @return one transition per state in {@code from}, in that order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<TransitionDefinition> fromEach(@NotNull final List<String> from,
                                                      @NotNull final String to,
                                                      @NotNull final Set<TransitionRole> who,
                                                      @NotNull final Guards guards) {
        return from.stream().map(state -> new TransitionDefinition(state, to, who, guards)).toList();
    }
}
