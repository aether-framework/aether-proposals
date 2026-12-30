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


package de.splatgames.aether.proposals.server.template.change;

import de.splatgames.aether.proposals.server.platform.web.RuleBreach;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The result of checking a template step: the problems that refuse it, and what it does to states.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param breaches      every reason the step is refused, each with its rule code, the values its sentence names and
 *                      the English sentence; empty if the step is acceptable
 * @param stateRenames  the old state key to the new one, for every renamed state, in the order of the changes
 * @param droppedStates the states of the previous version that the next one neither has nor renames; a step that
 *                      drops a state is acceptable only while no proposal is in it
 * @param narrowedFields the header fields whose new definition may refuse values the old one accepted and that no
 *                       change says what happens to; a step that narrows a field is acceptable only while no
 *                       proposal's draft holds a value the new definition refuses
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateEvolution
 */
public record EvolutionCheck(@NotNull @Unmodifiable List<RuleBreach> breaches,
                             @NotNull @Unmodifiable Map<String, String> stateRenames,
                             @NotNull @Unmodifiable Set<String> droppedStates,
                             @NotNull @Unmodifiable Set<String> narrowedFields) {

    /**
     * Copies the values, keeping their order.
     *
     * @param breaches      the problems
     * @param stateRenames  the renamed states
     * @param droppedStates the dropped states
     * @param narrowedFields the narrowed fields without a change
     * @throws NullPointerException if an argument is {@code null} or holds {@code null}
     */
    public EvolutionCheck {
        breaches = List.copyOf(breaches);
        stateRenames = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(stateRenames,
                "stateRenames")));
        droppedStates = Collections.unmodifiableSet(new LinkedHashSet<>(Objects.requireNonNull(droppedStates,
                "droppedStates")));
        narrowedFields = Collections.unmodifiableSet(new LinkedHashSet<>(Objects.requireNonNull(narrowedFields,
                "narrowedFields")));
    }

    /**
     * Returns the English sentences of the problems, in the order of {@link #breaches()}.
     *
     * @return the sentences, empty if the step is acceptable
     */
    @NotNull
    @Unmodifiable
    public List<String> problems() {
        return RuleBreach.texts(this.breaches);
    }

    /**
     * Tells whether the step can be taken, apart from proposals in dropped states and values in narrowed fields.
     *
     * @return {@code true} if there are no problems
     */
    public boolean acceptable() {
        return this.breaches.isEmpty();
    }
}
