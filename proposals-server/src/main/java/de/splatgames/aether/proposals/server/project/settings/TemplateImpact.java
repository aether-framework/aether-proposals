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
package de.splatgames.aether.proposals.server.project.settings;

import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What publishing a new template version would do to a project's proposals, told before anything is written.
 *
 * @param currentVersion       the project's current template version
 * @param nextVersion          the version the new definition would get
 * @param stale                {@code true} if the base version is not the current one, so publishing would be
 *                             refused until the editor reloads
 * @param problems             what is wrong with the definition or the step; publishing is refused while there are any
 * @param rules                the broken rules behind {@code problems}, in the same order, each with its code under
 *                             {@code "rule"} and the values its sentence names, so a client says them in its own
 *                             words; one entry for every problem, whether it is about the definition or the step
 * @param proposals            how many proposals the project holds
 * @param stateMoves           the renamed states and how many proposals move with each
 * @param blockedStates        the states the new version drops that still hold proposals; publishing is refused
 *                             until they are renamed instead or emptied
 * @param invalidatedFields    the fields whose new type or choices refuse values in drafts
 * @param invalidatedProposals the proposals whose drafts hold such values, by display number
 * @param retirements          the retire changes: their texts and values move to each proposal's retired part, where
 *                             they stay readable and are never deleted
 * @param reviewChanges        the moves whose minimum time under discussion changes, with the proposals that need
 *                             not wait any longer
 * @param publishable          {@code true} if publishing would be accepted now
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "What publishing a new template version would do to the project's proposals. Nothing is "
        + "written; no text is ever deleted by a template change: renamed parts keep their text, retired parts move "
        + "it to the proposal's retired part.")
public record TemplateImpact(
        @Schema(description = "The current template version.", example = "3") int currentVersion,
        @Schema(description = "The version the new definition would get.", example = "4") int nextVersion,
        @Schema(description = "True if the base version is not the current one; reload before publishing.")
        boolean stale,
        @Schema(description = "What is wrong with the definition or the step; publishing is refused while there are "
                + "any.") @NotNull @Unmodifiable List<String> problems,
        @Schema(description = "The broken rules behind problems, in the same order: each a code under rule, such as "
                + "name-length or template-part-missing, and the values its sentence names, such as part, key, name "
                + "and max. One entry for every problem.") @NotNull @Unmodifiable List<Map<String, Object>> rules,
        @Schema(description = "How many proposals the project holds.", example = "12") int proposals,
        @Schema(description = "Renamed states and how many proposals move with each.")
        @NotNull @Unmodifiable List<StateMove> stateMoves,
        @Schema(description = "Dropped states that still hold proposals; rename them instead or move the proposals "
                + "first.") @NotNull @Unmodifiable List<StateMove> blockedStates,
        @Schema(description = "Fields whose new type or choices refuse values in drafts.")
        @NotNull @Unmodifiable List<String> invalidatedFields,
        @Schema(description = "Proposals whose drafts hold refused values, by display number.")
        @NotNull @Unmodifiable List<String> invalidatedProposals,
        @Schema(description = "The retire changes; their texts and values move to each proposal's retired part.")
        @NotNull @Unmodifiable List<TemplateChange> retirements,
        @Schema(description = "The moves whose minimum time under discussion changes, each with the proposals that "
                + "could make the move sooner because of it.") @NotNull @Unmodifiable List<ReviewChange> reviewChanges,
        @Schema(description = "True if publishing would be accepted now.") boolean publishable) {

    /**
     * Copies the lists.
     *
     * @param currentVersion       the current version
     * @param nextVersion          the next version
     * @param stale                whether the base version is outdated
     * @param problems             the problems
     * @param rules                the codes of the problems, one for each
     * @param proposals            the number of proposals
     * @param stateMoves           the renamed states
     * @param blockedStates        the dropped states in use
     * @param invalidatedFields    the fields with refused values
     * @param invalidatedProposals the proposals with refused values
     * @param retirements          the retire changes
     * @param reviewChanges        the changed minimum times under discussion
     * @param publishable          whether publishing would be accepted
     * @throws NullPointerException if a list is {@code null} or holds {@code null}
     */
    public TemplateImpact {
        problems = List.copyOf(problems);
        rules = List.copyOf(rules);
        stateMoves = List.copyOf(stateMoves);
        blockedStates = List.copyOf(blockedStates);
        invalidatedFields = List.copyOf(invalidatedFields);
        invalidatedProposals = List.copyOf(invalidatedProposals);
        retirements = List.copyOf(retirements);
        reviewChanges = List.copyOf(reviewChanges);
    }

    /**
     * A move whose minimum time under discussion changes, and the proposals it lets through sooner.
     *
     * <p>A proposal in {@code readyNow} no longer waits for the review time; it may still wait for the move's other
     * checks. Those that still hold it are in {@code held}, with what holds them, so that nobody reads "ready" for a
     * proposal an open objection still blocks.
     *
     * @param from      the key of the state the move starts from, in the new definition
     * @param to        the key of the state the move leads to, in the new definition
     * @param before    the days under discussion at least, now
     * @param after     the days under discussion at least, after publishing
     * @param readyNow  the proposals, by display number and lowest first, that wait for the move now and would not
     *                  wait for the review time any longer after publishing; empty unless the time gets shorter
     * @param held      the proposals of {@code readyNow} that another check of the move still holds, in the same
     *                  order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A move whose minimum time under discussion changes, and the proposals it lets through "
            + "sooner.")
    public record ReviewChange(
            @Schema(description = "The state the move starts from, by its new key.", example = "review")
            @NotNull String from,
            @Schema(description = "The state the move leads to, by its new key.", example = "accepted")
            @NotNull String to,
            @Schema(description = "The days under discussion at least, now.", example = "14") int before,
            @Schema(description = "The days under discussion at least, after publishing.", example = "0") int after,
            @Schema(description = "The proposals, by display number, that wait for this move now and would no longer "
                    + "wait for the review time after publishing; the move's other checks still apply, see held.",
                    example = "[\"GLA-0001\"]")
            @NotNull @Unmodifiable List<String> readyNow,
            @Schema(description = "The proposals of readyNow that another check of the move still holds, with what "
                    + "holds them.")
            @NotNull @Unmodifiable List<Held> held) {

        /**
         * Copies the proposals.
         *
         * @param from     the state the move starts from
         * @param to       the state the move leads to
         * @param before   the days now
         * @param after    the days after publishing
         * @param readyNow the proposals that would not wait for the review time any longer
         * @param held     the proposals another check still holds
         * @throws NullPointerException if an argument is {@code null} or a list holds {@code null}
         */
        public ReviewChange {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            readyNow = List.copyOf(readyNow);
            held = List.copyOf(held);
        }

        /**
         * Creates a change whose proposals nothing else holds.
         *
         * @param from     the state the move starts from
         * @param to       the state the move leads to
         * @param before   the days now
         * @param after    the days after publishing
         * @param readyNow the proposals that would not wait any longer
         * @throws NullPointerException if an argument is {@code null} or the list holds {@code null}
         */
        public ReviewChange(@NotNull final String from, @NotNull final String to, final int before, final int after,
                            @NotNull final List<String> readyNow) {
            this(from, to, before, after, readyNow, List.of());
        }
    }

    /**
     * A proposal that no longer waits for the review time but that another check of the move still holds.
     *
     * @param proposal       the proposal's display number
     * @param openObjections how many objections are held on its newest published version, when the move asks for
     *                       none; 0 when the move does not count them
     * @param missing        the parts the target state requires that its newest published version leaves empty, by
     *                       their names in the template ({@code title} and {@code group} for those two), when the move
     *                       asks for them; empty otherwise
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A proposal that no longer waits for the review time but that another check of the move "
            + "still holds.")
    public record Held(
            @Schema(description = "The proposal's display number.", example = "GLA-0001") @NotNull String proposal,
            @Schema(description = "The objections held on its newest published version, when the move asks for "
                    + "none.", example = "1") int openObjections,
            @Schema(description = "The required parts its newest published version leaves empty, by name.",
                    example = "[\"Motivation\"]")
            @NotNull @Unmodifiable List<String> missing) {

        /**
         * Copies the parts.
         *
         * @param proposal       the display number
         * @param openObjections the objections
         * @param missing        the empty required parts
         * @throws NullPointerException if an argument is {@code null} or the list holds {@code null}
         */
        public Held {
            Objects.requireNonNull(proposal, "proposal");
            missing = List.copyOf(missing);
        }
    }

    /**
     * A state and the proposals in it.
     *
     * @param from      the state key now
     * @param to        the new key, or the same key for a dropped state
     * @param proposals how many proposals are in it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A state and the proposals in it.")
    public record StateMove(
            @Schema(description = "The state key now.", example = "review") @NotNull String from,
            @Schema(description = "The new key; for a dropped state the same key.", example = "in-review")
            @NotNull String to,
            @Schema(description = "How many proposals are in it.", example = "2") int proposals) {
    }
}
