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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One version of a project's template: the states and transitions a proposal moves through, and the header fields,
 * sections and groups its text consists of.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The first state is the one every new proposal starts in.</li>
 *   <li>The order of the states is the order of progress. A field or section with {@code requiredFrom = X} is
 *       required in X and every state listed after X, except states of kind {@link StateKind#CLOSED}: a proposal can
 *       always be withdrawn or rejected, however incomplete it is.</li>
 *   <li>The order of the sections is the order in which they are written and shown.</li>
 *   <li>The record itself accepts any values; {@link TemplateValidator#validate(TemplateDefinition)} tells whether
 *       they form a usable template, and only a valid template is ever stored.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name        the name of the template, for example {@code XINI proposals}
 * @param states      the states in the order of progress; the first is the initial state
 * @param transitions the allowed moves between states
 * @param fields      the header fields in form order
 * @param sections    the sections in text order
 * @param groups      the groups a proposal is sorted into; empty if proposals are not grouped
 * @param discussion  how the discussions of the proposals behave
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateValidator
 */
public record TemplateDefinition(@NotNull String name,
                                 @NotNull @Unmodifiable List<StateDefinition> states,
                                 @NotNull @Unmodifiable List<TransitionDefinition> transitions,
                                 @NotNull @Unmodifiable List<FieldDefinition> fields,
                                 @NotNull @Unmodifiable List<SectionDefinition> sections,
                                 @NotNull @Unmodifiable List<GroupDefinition> groups,
                                 @NotNull DiscussionRules discussion) {

    /**
     * Creates a definition with the {@linkplain DiscussionRules#DEFAULT default discussion rules}.
     *
     * @param name        the name
     * @param states      the states, or {@code null} for none
     * @param transitions the transitions, or {@code null} for none
     * @param fields      the header fields, or {@code null} for none
     * @param sections    the sections, or {@code null} for none
     * @param groups      the groups, or {@code null} for none
     * @throws NullPointerException if {@code name} is {@code null} or a list holds {@code null}
     */
    public TemplateDefinition(@NotNull final String name,
                              @Nullable final List<StateDefinition> states,
                              @Nullable final List<TransitionDefinition> transitions,
                              @Nullable final List<FieldDefinition> fields,
                              @Nullable final List<SectionDefinition> sections,
                              @Nullable final List<GroupDefinition> groups) {
        this(name, states, transitions, fields, sections, groups, null);
    }

    /**
     * Checks the name and copies the lists, turning missing lists into empty ones and missing discussion rules into
     * the default.
     *
     * @param name        the name
     * @param states      the states, or {@code null} for none
     * @param transitions the transitions, or {@code null} for none
     * @param fields      the header fields, or {@code null} for none
     * @param sections    the sections, or {@code null} for none
     * @param groups      the groups, or {@code null} for none
     * @param discussion  the discussion rules, or {@code null} for {@link DiscussionRules#DEFAULT}
     * @throws NullPointerException if {@code name} is {@code null} or a list holds {@code null}
     */
    @JsonCreator
    public TemplateDefinition(@NotNull final String name,
                              @Nullable final List<StateDefinition> states,
                              @Nullable final List<TransitionDefinition> transitions,
                              @Nullable final List<FieldDefinition> fields,
                              @Nullable final List<SectionDefinition> sections,
                              @Nullable final List<GroupDefinition> groups,
                              @Nullable final DiscussionRules discussion) {
        this.name = Objects.requireNonNull(name, "name");
        this.states = states == null ? List.of() : List.copyOf(states);
        this.transitions = transitions == null ? List.of() : List.copyOf(transitions);
        this.fields = fields == null ? List.of() : List.copyOf(fields);
        this.sections = sections == null ? List.of() : List.copyOf(sections);
        this.groups = groups == null ? List.of() : List.copyOf(groups);
        this.discussion = discussion == null ? DiscussionRules.DEFAULT : discussion;
    }

    /**
     * Returns the state every new proposal starts in.
     *
     * @return the first state
     * @throws IllegalStateException if the template has no states
     */
    @NotNull
    public StateDefinition initialState() {
        if (this.states.isEmpty()) {
            throw new IllegalStateException("The template " + this.name + " has no states");
        }
        return this.states.getFirst();
    }

    /**
     * Finds a state by its key.
     *
     * @param key the key
     * @return the state, empty if the template has none with this key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<StateDefinition> findState(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.states.stream().filter(state -> state.key().equals(key)).findFirst();
    }

    /**
     * Returns a state by its key.
     *
     * @param key the key
     * @return the state
     * @throws NullPointerException     if {@code key} is {@code null}
     * @throws IllegalArgumentException if the template has no state with this key
     */
    @NotNull
    public StateDefinition requireState(@NotNull final String key) {
        return this.findState(key).orElseThrow(() -> new IllegalArgumentException("The template " + this.name
                + " has no state " + key));
    }

    /**
     * Finds the transition between two states.
     *
     * @param from the key of the state the proposal is in
     * @param to   the key of the target state
     * @return the transition, empty if the template allows no such move
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<TransitionDefinition> findTransition(@NotNull final String from, @NotNull final String to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        return this.transitions.stream().filter(transition -> transition.from().equals(from)
                && transition.to().equals(to)).findFirst();
    }

    /**
     * Returns the transitions that leave a state, in template order.
     *
     * @param from the key of the state
     * @return the transitions, empty if none leaves it
     * @throws NullPointerException if {@code from} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<TransitionDefinition> transitionsFrom(@NotNull final String from) {
        Objects.requireNonNull(from, "from");
        return this.transitions.stream().filter(transition -> transition.from().equals(from)).toList();
    }

    /**
     * Tells whether something marked "required from" one state is required in another.
     *
     * @param requiredFrom the key of the first state that requires it, or {@code null} if it is never required
     * @param state        the key of the state in question
     * @return {@code true} if {@code state} is {@code requiredFrom} or listed after it and is not of kind
     *         {@link StateKind#CLOSED}; {@code false} otherwise, also when either key is unknown
     * @throws NullPointerException if {@code state} is {@code null}
     */
    public boolean requiredIn(@Nullable final String requiredFrom, @NotNull final String state) {
        Objects.requireNonNull(state, "state");
        if (requiredFrom == null) {
            return false;
        }
        final int start = this.indexOf(requiredFrom);
        final int position = this.indexOf(state);
        return start >= 0 && position >= start && this.states.get(position).kind() != StateKind.CLOSED;
    }

    /**
     * Returns a copy with other discussion rules.
     *
     * @param rules the rules
     * @return the copy
     * @throws NullPointerException if {@code rules} is {@code null}
     */
    @NotNull
    public TemplateDefinition withDiscussion(@NotNull final DiscussionRules rules) {
        return new TemplateDefinition(this.name, this.states, this.transitions, this.fields, this.sections,
                this.groups, Objects.requireNonNull(rules, "rules"));
    }

    /**
     * Finds a section by its key.
     *
     * @param key the key
     * @return the section, empty if there is none with this key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<SectionDefinition> findSection(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.sections.stream().filter(section -> section.key().equals(key)).findFirst();
    }

    /**
     * Finds a header field by its key.
     *
     * @param key the key
     * @return the field, empty if there is none with this key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public Optional<FieldDefinition> findField(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.fields.stream().filter(field -> field.key().equals(key)).findFirst();
    }

    /**
     * Tells whether a group exists.
     *
     * @param key the key
     * @return {@code true} if the template has a group with this key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public boolean hasGroup(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return this.groups.stream().anyMatch(group -> group.key().equals(key));
    }

    /**
     * Returns the position of a state in the order of progress.
     *
     * @param key the key of the state
     * @return the position from 0, or -1 if there is no such state
     */
    private int indexOf(@NotNull final String key) {
        for (int index = 0; index < this.states.size(); index++) {
            if (this.states.get(index).key().equals(key)) {
                return index;
            }
        }
        return -1;
    }
}
