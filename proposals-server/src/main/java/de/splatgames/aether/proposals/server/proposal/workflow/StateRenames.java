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
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Proposal;
import de.splatgames.aether.proposals.server.proposal.ProposalRepository;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Keeps proposals in step when a new template version renames or drops states.
 *
 * <p>A rename moves every proposal in the old state to the new key and writes a {@link TrailKind#RENAMED} entry for
 * each, so the trail still ends in the proposal's current state. Renames are applied all at once, so swapping two
 * names moves each proposal exactly once.
 *
 * <p>After the states changed without a move, {@link #settled(Project, TemplateDefinition)} tells every
 * {@link StateMoveListener}, so what they keep in step with the states follows.
 *
 * <p>The class is thread-safe; its methods run in the caller's transaction, which holds the project's exclusive lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class StateRenames {

    /**
     * Stores proposals.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Stores the trail.
     */
    @NotNull
    private final TrailRepository trail;

    /**
     * The listeners told when states change without a move, read when they are needed: several of them depend on
     * the project service, which depends on this component.
     */
    @NotNull
    private final Supplier<List<StateMoveListener>> listeners;

    /**
     * Creates the component with the application's listeners.
     *
     * @param proposals stores proposals
     * @param trail     stores the trail
     * @param listeners the listeners, looked up when first needed
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public StateRenames(@NotNull final ProposalRepository proposals, @NotNull final TrailRepository trail,
                        @NotNull final ObjectProvider<StateMoveListener> listeners) {
        this(proposals, trail, () -> listeners.orderedStream().toList());
    }

    /**
     * Creates the component.
     *
     * @param proposals stores proposals
     * @param trail     stores the trail
     * @param listeners gives the listeners when they are needed
     * @throws NullPointerException if an argument is {@code null}
     */
    public StateRenames(@NotNull final ProposalRepository proposals, @NotNull final TrailRepository trail,
                        @NotNull final Supplier<List<StateMoveListener>> listeners) {
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.trail = Objects.requireNonNull(trail, "trail");
        this.listeners = Objects.requireNonNull(listeners, "listeners");
    }

    /**
     * Tells every listener that the states of a project's proposals were set without a move.
     *
     * @param project  the project as it stands now, locked exclusively by the caller
     * @param template the template version in force now
     * @throws NullPointerException if an argument is {@code null}
     */
    public void settled(@NotNull final Project project, @NotNull final TemplateDefinition template) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(template, "template");
        for (final StateMoveListener listener : this.listeners.get()) {
            listener.settled(project, template);
        }
    }

    /**
     * Returns the states among the given ones that proposals are in.
     *
     * @param project the project
     * @param states  the state keys
     * @return the keys in use, in the given order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<String> inUse(@NotNull final UUID project, @NotNull final Collection<String> states) {
        final List<String> used = new ArrayList<>();
        for (final String state : states) {
            if (!this.proposals.lockInState(project, state).isEmpty()) {
                used.add(state);
            }
        }
        return List.copyOf(used);
    }

    /**
     * Moves the proposals of renamed states to their new keys.
     *
     * @param project         the project, locked exclusively by the caller
     * @param renames         the new key of each renamed state, by old key
     * @param templateVersion the template version that renames them
     * @param actor           who published that version
     * @param at              when
     * @throws NullPointerException if an argument is {@code null}
     */
    public void apply(@NotNull final UUID project,
                      @NotNull final Map<String, String> renames,
                      final int templateVersion,
                      @NotNull final Actor actor,
                      @NotNull final Instant at) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(at, "at");
        final Map<String, List<Proposal>> affected = new LinkedHashMap<>();
        renames.keySet().forEach(state -> affected.put(state, this.proposals.lockInState(project, state)));
        affected.forEach((from, moving) -> {
            final String to = renames.get(from);
            for (final Proposal proposal : moving) {
                this.proposals.renameState(proposal.id(), to);
                this.trail.append(proposal.id(), new TrailEntry(0, TrailKind.RENAMED, at, actor, from, to,
                        "Template version " + templateVersion + " renamed the state", proposal.headRevision() == 0
                        ? null : proposal.headRevision(), templateVersion, List.of()));
            }
        });
    }
}
