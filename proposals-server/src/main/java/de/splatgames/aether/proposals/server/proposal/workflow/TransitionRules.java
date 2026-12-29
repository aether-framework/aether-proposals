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

import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.Guards;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.TransitionRole;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Decides whether a proposal may move from one state to another.
 *
 * <h2>Rules</h2>
 * <ol>
 *   <li>The template must have a transition between the two states; without one, nothing else is judged.</li>
 *   <li>The person must hold one of the transition's roles.</li>
 *   <li>With {@link Guards#requiredFilled()}: a version must be published, and in the newest one the title, the group
 *       (if the template has groups) and every field and section that is required in the target state must hold more
 *       than white space.</li>
 *   <li>With {@link Guards#decisionNote()}: the reason must hold more than white space.</li>
 *   <li>With {@link Guards#noOpenObjections()}: nobody may hold an objection on the newest version, counting
 *       objections carried over from earlier versions.</li>
 *   <li>With {@link Guards#minimumReviewDays()} above 0: at least that many days of 24 hours must have passed since
 *       the proposal entered its current state.</li>
 * </ol>
 * Every failing rule from the second on is reported, so a person sees everything that stands in the way at once.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TransitionRules {

    /**
     * Not to be created: the class has only static methods.
     */
    private TransitionRules() {
        throw new AssertionError("No instances");
    }

    /**
     * Judges a state change.
     *
     * @param template the template version the proposal is under
     * @param attempt  the facts
     * @return the verdict
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static TransitionVerdict judge(@NotNull final TemplateDefinition template,
                                          @NotNull final TransitionAttempt attempt) {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(attempt, "attempt");
        final Optional<TransitionDefinition> found = template.findTransition(attempt.from(), attempt.to());
        if (found.isEmpty()) {
            return noSuchTransition(template, attempt);
        }
        final TransitionDefinition transition = found.get();
        final Guards guards = transition.guards();
        final List<Refusal> refusals = new ArrayList<>();
        if (Collections.disjoint(transition.who(), attempt.roles())) {
            // Whoever may ask for the move is told so, as that is the way open to them.
            final String ask = Collections.disjoint(transition.ask(), attempt.roles()) ? ""
                    : "; ask them for it instead";
            refusals.add(new Refusal(RefusalReason.ROLE, "Only " + roles(transition.who()) + " may move a proposal "
                    + "from " + attempt.from() + " to " + attempt.to() + ask, List.of()));
        }
        if (guards.requiredFilled()) {
            required(template, attempt).ifPresent(refusals::add);
        }
        if (guards.decisionNote() && (attempt.reason() == null || attempt.reason().isBlank())) {
            refusals.add(new Refusal(RefusalReason.DECISION_NOTE, "Write the reason for moving to " + attempt.to(),
                    List.of()));
        }
        if (guards.noOpenObjections() && attempt.openObjections() > 0) {
            refusals.add(new Refusal(RefusalReason.OPEN_OBJECTIONS, attempt.openObjections() + " objection(s) are "
                    + "open, taken on this or an earlier version; an objection counts until its holder withdraws it or "
                    + "takes a new position",
                    List.of()));
        }
        if (guards.minimumReviewDays() > 0) {
            final Duration minimum = Duration.ofDays(guards.minimumReviewDays());
            final Instant earliest = attempt.stateEnteredAt().plus(minimum);
            if (attempt.now().isBefore(earliest)) {
                refusals.add(new Refusal(RefusalReason.REVIEW_PERIOD, "The proposal must stay in " + attempt.from()
                        + " for " + guards.minimumReviewDays() + " days, until " + earliest, List.of()));
            }
        }
        return new TransitionVerdict(transition, refusals);
    }

    /**
     * Judges an ask for a state change: whether the person may ask for it, and whether the newest version already
     * has what the target state requires, so that nobody is asked to act on a text that cannot pass. The other
     * guards (reason, objections, review period) belong to the move itself and are judged when it is made.
     *
     * @param template the template version the proposal is under
     * @param attempt  the facts
     * @return the verdict
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static TransitionVerdict judgeAsk(@NotNull final TemplateDefinition template,
                                             @NotNull final TransitionAttempt attempt) {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(attempt, "attempt");
        final Optional<TransitionDefinition> found = template.findTransition(attempt.from(), attempt.to());
        if (found.isEmpty()) {
            return noSuchTransition(template, attempt);
        }
        final TransitionDefinition transition = found.get();
        final List<Refusal> refusals = new ArrayList<>();
        if (Collections.disjoint(transition.ask(), attempt.roles())) {
            refusals.add(new Refusal(RefusalReason.ROLE, transition.ask().isEmpty()
                    ? "Nobody can ask for the move from " + attempt.from() + " to " + attempt.to() + "; only "
                    + roles(transition.who()) + " can make it, directly"
                    : "Only " + roles(transition.ask()) + " may ask for the move from " + attempt.from() + " to "
                    + attempt.to(), List.of()));
        }
        if (transition.guards().requiredFilled()) {
            required(template, attempt).ifPresent(refusals::add);
        }
        return new TransitionVerdict(transition, refusals);
    }

    /**
     * Returns the verdict for a move the template does not have.
     *
     * @param template the template
     * @param attempt  the facts
     * @return a verdict without a transition, naming the states the proposal can move to
     */
    @NotNull
    private static TransitionVerdict noSuchTransition(@NotNull final TemplateDefinition template,
                                                      @NotNull final TransitionAttempt attempt) {
        final String targets = template.transitionsFrom(attempt.from()).stream().map(TransitionDefinition::to)
                .collect(Collectors.joining(", "));
        return new TransitionVerdict(null, List.of(new Refusal(RefusalReason.NO_SUCH_TRANSITION,
                "A proposal in " + attempt.from() + " cannot move to " + attempt.to() + "; "
                        + (targets.isEmpty() ? "it cannot move anywhere from there"
                        : "it can move to " + targets), List.of())));
    }

    /**
     * Checks that the newest version has every part the target state requires.
     *
     * @param template the template
     * @param attempt  the facts
     * @return the refusal, empty if the parts are there
     */
    @NotNull
    private static Optional<Refusal> required(@NotNull final TemplateDefinition template,
                                              @NotNull final TransitionAttempt attempt) {
        final ProposalContent head = attempt.head();
        if (head == null) {
            return Optional.of(new Refusal(RefusalReason.NO_VERSION, "Publish a version first: moving to "
                    + attempt.to() + " checks the newest published version", List.of()));
        }
        final List<String> missing = missing(template, head, attempt.to());
        if (missing.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Refusal(RefusalReason.REQUIRED_MISSING, "Fill in " + String.join(", ", missing)
                + " and publish a new version; " + attempt.to() + " requires them", missing));
    }

    /**
     * Returns the parts that are required in a state and empty in a text.
     *
     * @param template the template
     * @param content  the text
     * @param state    the key of the state
     * @return the keys of the empty parts: {@code title}, {@code group}, then fields and sections in template order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<String> missing(@NotNull final TemplateDefinition template,
                                       @NotNull final ProposalContent content,
                                       @NotNull final String state) {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(state, "state");
        final List<String> missing = new ArrayList<>();
        if (content.title().isBlank()) {
            missing.add("title");
        }
        if (!template.groups().isEmpty() && (content.group() == null || !template.hasGroup(content.group()))) {
            missing.add("group");
        }
        for (final FieldDefinition field : template.fields()) {
            if (template.requiredIn(field.requiredFrom(), state) && content.field(field.key()).isBlank()) {
                missing.add(field.key());
            }
        }
        for (final SectionDefinition section : template.sections()) {
            if (template.requiredIn(section.requiredFrom(), state) && content.section(section.key()).isBlank()) {
                missing.add(section.key());
            }
        }
        return List.copyOf(missing);
    }

    /**
     * Returns roles as words.
     *
     * @param roles the roles
     * @return for example {@code the owner or a decider}
     */
    @NotNull
    private static String roles(@NotNull final Set<TransitionRole> roles) {
        return roles.stream().map(role -> switch (role) {
            case OWNER -> "the owner";
            case AUTHOR -> "an author";
            case DECIDER -> "a decider";
            case PARTICIPANT -> "a participant";
        }).collect(Collectors.joining(" or ")).toLowerCase(Locale.ROOT);
    }
}
