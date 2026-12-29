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


package de.splatgames.aether.proposals.server.person;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Who sent a request: a person, and whether they acted themself or through an agent.
 *
 * <p>Every write of the proposal process records the actor, so the history shows when an agent acted, for whom, and
 * under which name.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param person the person who acts, or on whose behalf the agent acts
 * @param kind   whether the person or an agent acted
 * @param agent  the name of the agent, for example the client name it signed in with; {@code null} when the person
 *               acted themself, and never {@code null} for an agent
 * @param token  the id of the agent token the agent presented; {@code null} when the person acted themself, and for
 *               agent actions recorded before token ids were kept
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CurrentActor
 */
public record Actor(@NotNull PersonId person, @NotNull ActorKind kind, @Nullable String agent,
                    @Nullable UUID token) {

    /**
     * Checks that an agent has a name and a person has neither a name nor a token.
     *
     * @param person the person who acts, or on whose behalf the agent acts
     * @param kind   whether the person or an agent acted
     * @param agent  the name of the agent, or {@code null} for a person
     * @param token  the id of the agent's token, or {@code null} for a person or when it is not known
     * @throws NullPointerException     if {@code person} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if an agent has no name or a blank one, or a person has an agent name or token
     */
    public Actor {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(kind, "kind");
        if (kind == ActorKind.AGENT && (agent == null || agent.isBlank())) {
            throw new IllegalArgumentException("An agent acting for " + person + " needs a name");
        }
        if (kind == ActorKind.PERSON && agent != null) {
            throw new IllegalArgumentException("A person acting themself has no agent name");
        }
        if (kind == ActorKind.PERSON && token != null) {
            throw new IllegalArgumentException("A person acting themself has no agent token");
        }
    }

    /**
     * Creates an actor whose token is not known: a person, or an agent recorded without its token id.
     *
     * @param person the person who acts, or on whose behalf the agent acts
     * @param kind   whether the person or an agent acted
     * @param agent  the name of the agent, or {@code null} for a person
     * @throws NullPointerException     if {@code person} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if an agent has no name or a blank one, or a person has an agent name
     */
    public Actor(@NotNull final PersonId person, @NotNull final ActorKind kind, @Nullable final String agent) {
        this(person, kind, agent, null);
    }

    /**
     * Returns the actor for a person acting themself.
     *
     * @param person the person
     * @return the actor
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @NotNull
    public static Actor person(@NotNull final PersonId person) {
        return new Actor(person, ActorKind.PERSON, null, null);
    }

    /**
     * Returns the actor for an agent acting on behalf of a person.
     *
     * @param person the person the agent acts for
     * @param agent  the name of the agent
     * @return the actor
     * @throws NullPointerException     if {@code person} or {@code agent} is {@code null}
     * @throws IllegalArgumentException if {@code agent} is blank
     */
    @NotNull
    public static Actor agent(@NotNull final PersonId person, @NotNull final String agent) {
        return new Actor(person, ActorKind.AGENT, Objects.requireNonNull(agent, "agent"), null);
    }

    /**
     * Returns the actor for an agent acting on behalf of a person with a known token.
     *
     * @param person the person the agent acts for
     * @param agent  the name of the agent
     * @param token  the id of the agent token the agent presented
     * @return the actor
     * @throws NullPointerException     if any argument is {@code null}
     * @throws IllegalArgumentException if {@code agent} is blank
     */
    @NotNull
    public static Actor agent(@NotNull final PersonId person, @NotNull final String agent,
                              @NotNull final UUID token) {
        return new Actor(person, ActorKind.AGENT, Objects.requireNonNull(agent, "agent"),
                Objects.requireNonNull(token, "token"));
    }

    /**
     * Reads an actor from its stored parts: the person, the kind code, the agent name and the token id.
     *
     * @param person the person who acts, or on whose behalf the agent acts
     * @param kind   the stored kind code, {@code person} or {@code agent}
     * @param agent  the stored agent name, or {@code null}
     * @param token  the stored token id, or {@code null}
     * @return the actor
     * @throws NullPointerException     if {@code person} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if the parts do not form an actor
     */
    @NotNull
    public static Actor stored(@NotNull final PersonId person, @NotNull final String kind, @Nullable final String agent,
                               @Nullable final UUID token) {
        return new Actor(person, ActorKind.fromCode(kind), agent, token);
    }
}
