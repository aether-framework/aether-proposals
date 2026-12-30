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

import de.splatgames.aether.proposals.server.platform.web.RuleBreach;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.settings.TemplateImpact.Held;
import de.splatgames.aether.proposals.server.project.settings.TemplateImpact.ReviewChange;
import de.splatgames.aether.proposals.server.project.settings.TemplateImpact.StateMove;
import de.splatgames.aether.proposals.server.proposal.InvalidatedValues;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.content.TemplateMigration;
import de.splatgames.aether.proposals.server.proposal.position.PositionRepository;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.revision.RevisionRepository;
import de.splatgames.aether.proposals.server.proposal.workflow.TransitionRules;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.Guards;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import de.splatgames.aether.proposals.server.template.TemplateValidator;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.change.ChangeKind;
import de.splatgames.aether.proposals.server.template.change.EvolutionCheck;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import de.splatgames.aether.proposals.server.template.change.TemplateEvolution;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells what publishing a new template version would do, with the same checks publishing runs, without writing
 * anything or locking the project.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class TemplateImpactService {

    /**
     * The changes that move texts or values to the retired part.
     */
    @NotNull
    private static final Set<ChangeKind> RETIRING = EnumSet.of(ChangeKind.RETIRE_SECTION, ChangeKind.RETIRE_FIELD,
            ChangeKind.RETIRE_INVALID_VALUES, ChangeKind.RETIRE_GROUP);

    /**
     * Finds the project for the owner.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Reads the template versions.
     */
    @NotNull
    private final TemplateStore templates;

    /**
     * Finds drafts a narrowed field would refuse.
     */
    @NotNull
    private final InvalidatedValues invalidated;

    /**
     * Counts proposals per state.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Reads in one read-only transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells how long proposals have been in their state.
     */
    @NotNull
    private final Clock clock;

    /**
     * Reads the newest published version of a proposal the review time no longer holds.
     */
    @NotNull
    private final RevisionRepository revisions;

    /**
     * Counts the objections that may still hold such a proposal.
     */
    @NotNull
    private final PositionRepository positions;

    /**
     * Creates the service; Spring calls it, with the application's clock if one is defined and the system clock in
     * UTC otherwise.
     *
     * @param projects     finds the project for the owner
     * @param templates    reads the template versions
     * @param invalidated  finds drafts a narrowed field would refuse
     * @param database     counts proposals per state
     * @param transactions reads in one transaction
     * @param revisions    reads the newest published versions
     * @param positions    counts the objections on them
     * @param clock        the application's clock, if any
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public TemplateImpactService(@NotNull final ProjectService projects,
                                 @NotNull final TemplateStore templates,
                                 @NotNull final InvalidatedValues invalidated,
                                 @NotNull final JdbcClient database,
                                 @NotNull final TransactionTemplate transactions,
                                 @NotNull final RevisionRepository revisions,
                                 @NotNull final PositionRepository positions,
                                 @NotNull final ObjectProvider<Clock> clock) {
        this(projects, templates, invalidated, database, transactions, revisions, positions,
                clock.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Creates the service with a given clock.
     *
     * @param projects     finds the project for the owner
     * @param templates    reads the template versions
     * @param invalidated  finds drafts a narrowed field would refuse
     * @param database     counts proposals per state
     * @param transactions reads in one transaction
     * @param revisions    reads the newest published versions
     * @param positions    counts the objections on them
     * @param clock        tells how long proposals have been in their state
     * @throws NullPointerException if an argument is {@code null}
     */
    public TemplateImpactService(@NotNull final ProjectService projects,
                                 @NotNull final TemplateStore templates,
                                 @NotNull final InvalidatedValues invalidated,
                                 @NotNull final JdbcClient database,
                                 @NotNull final TransactionTemplate transactions,
                                 @NotNull final RevisionRepository revisions,
                                 @NotNull final PositionRepository positions,
                                 @NotNull final Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.templates = Objects.requireNonNull(templates, "templates");
        this.invalidated = Objects.requireNonNull(invalidated, "invalidated");
        this.database = Objects.requireNonNull(database, "database");
        final TransactionTemplate readOnly = new TransactionTemplate(Objects.requireNonNull(
                transactions.getTransactionManager(), "transactionManager"));
        readOnly.setReadOnly(true);
        this.transactions = readOnly;
    }

    /**
     * Tells what publishing {@code next} on top of {@code baseVersion} would do.
     *
     * @param actor       who asks, or {@code null} if nobody is signed in
     * @param key         the project key
     * @param baseVersion the version the editor started from
     * @param next        the new definition
     * @param changes     how it follows from the current version
     * @return the impact
     * @throws NullPointerException if a reference argument other than {@code actor} is {@code null}
     * @throws de.splatgames.aether.proposals.server.platform.web.ApiException {@code 404}, {@code 401} or
     *                                                                          {@code 403} for anyone but the owner
     */
    @NotNull
    public TemplateImpact impact(@Nullable final Actor actor,
                                 @NotNull final String key,
                                 final int baseVersion,
                                 @NotNull final TemplateDefinition next,
                                 @NotNull final List<TemplateChange> changes) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(changes, "changes");
        final Project found = this.projects.require(actor, key, ProposalAction.CONFIGURE);
        return Objects.requireNonNull(this.transactions.execute(status -> this.measure(found, baseVersion, next,
                changes)));
    }

    /**
     * Runs the checks of publishing and counts what moves.
     *
     * @param project     the project
     * @param baseVersion the version the editor started from
     * @param next        the new definition
     * @param changes     the changes
     * @return the impact
     */
    @NotNull
    private TemplateImpact measure(@NotNull final Project project,
                                   final int baseVersion,
                                   @NotNull final TemplateDefinition next,
                                   @NotNull final List<TemplateChange> changes) {
        final int current = project.templateVersion();
        final List<RuleBreach> breaches = TemplateValidator.check(next);
        final List<String> problems = new ArrayList<>(RuleBreach.texts(breaches));
        final Map<String, Integer> counts = this.counts(project);
        final int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        final List<TemplateChange> retirements = changes.stream()
                .filter(change -> RETIRING.contains(change.kind()))
                .toList();
        if (!problems.isEmpty()) {
            return new TemplateImpact(current, current + 1, baseVersion != current, problems,
                    breaches.stream().map(RuleBreach::asMember).toList(), total, List.of(), List.of(), List.of(),
                    List.of(), retirements, List.of(), false);
        }
        final TemplateDefinition previous = this.templates.require(project.id(), current);
        final EvolutionCheck check = TemplateEvolution.check(previous, next, changes);
        problems.addAll(check.problems());
        final List<RuleBreach> rules = new ArrayList<>(breaches);
        rules.addAll(check.breaches());
        final List<StateMove> moves = new ArrayList<>();
        check.stateRenames().forEach((from, to) -> moves.add(new StateMove(from, to, counts.getOrDefault(from, 0))));
        final List<StateMove> blocked = new ArrayList<>();
        for (final String state : check.droppedStates()) {
            final int count = counts.getOrDefault(state, 0);
            if (count > 0) {
                blocked.add(new StateMove(state, state, count));
            }
        }
        final InvalidatedValues.Found refused = check.acceptable()
                ? this.invalidated.find(project, next, changes, check.narrowedFields())
                : new InvalidatedValues.Found(List.of(), List.of());
        final boolean stale = baseVersion != current;
        final boolean publishable = !stale && problems.isEmpty() && blocked.isEmpty()
                && refused.proposals().isEmpty();
        return new TemplateImpact(current, current + 1, stale, problems,
                rules.stream().map(RuleBreach::asMember).toList(), total, moves, blocked,
                refused.proposals().isEmpty() ? List.of() : refused.fields(), refused.proposals(), retirements,
                this.reviewChanges(project, previous, next, check.stateRenames()), publishable);
    }

    /**
     * Lists the moves kept from the current definition whose minimum time under discussion changes, and for a shorter
     * time the proposals that wait for the move now and would not after publishing.
     *
     * @param project  the project
     * @param previous the current definition
     * @param next     the new definition
     * @param renames  the renamed states, old key to new key
     * @return the changes, in the order of the new definition's moves
     */
    @NotNull
    private List<ReviewChange> reviewChanges(@NotNull final Project project,
                                             @NotNull final TemplateDefinition previous,
                                             @NotNull final TemplateDefinition next,
                                             @NotNull final Map<String, String> renames) {
        final Instant now = this.clock.instant();
        final List<ReviewChange> changes = new ArrayList<>();
        for (final TransitionDefinition move : next.transitions()) {
            for (final TransitionDefinition before : previous.transitions()) {
                if (!renames.getOrDefault(before.from(), before.from()).equals(move.from())
                        || !renames.getOrDefault(before.to(), before.to()).equals(move.to())) {
                    continue;
                }
                final int was = before.guards().minimumReviewDays();
                final int will = move.guards().minimumReviewDays();
                if (was != will) {
                    final List<Waiting> ready = will < was
                            ? this.waiting(project, before.from(), now.minus(Duration.ofDays(will)),
                            now.minus(Duration.ofDays(was)))
                            : List.of();
                    final List<Held> held = new ArrayList<>();
                    for (final Waiting proposal : ready) {
                        this.held(project, previous, before.to(), move.guards(), proposal).ifPresent(held::add);
                    }
                    changes.add(new ReviewChange(move.from(), move.to(), was, will,
                            ready.stream().map(Waiting::displayNumber).toList(), held));
                }
            }
        }
        return changes;
    }

    /**
     * Finds the proposals in a state that entered it no later than {@code enteredBy} but after {@code enteredAfter}.
     *
     * @param project      the project
     * @param state        the state key in the current definition
     * @param enteredBy    the latest moment of entering that passes the new minimum
     * @param enteredAfter the moment after which entering does not pass the current minimum
     * @return the proposals, lowest number first
     */
    @NotNull
    private List<Waiting> waiting(@NotNull final Project project,
                                  @NotNull final String state,
                                  @NotNull final Instant enteredBy,
                                  @NotNull final Instant enteredAfter) {
        return this.database.sql("SELECT id, number, head_revision FROM proposal WHERE project_id = ? AND state = ?"
                        + " AND state_entered_at <= ? AND state_entered_at > ? ORDER BY number")
                .param(project.id())
                .param(state)
                .param(Timestamp.from(enteredBy))
                .param(Timestamp.from(enteredAfter))
                .query((row, index) -> new Waiting(row.getObject("id", UUID.class),
                        project.formatNumber(row.getInt("number")), row.getInt("head_revision")))
                .list();
    }

    /**
     * Tells what still holds a proposal the review time no longer holds: the objections on its newest published
     * version when the move asks for none, and the parts the target state requires that it leaves empty when the move
     * asks for them. The parts are judged under the project's current template, the one the proposal is under until
     * the new version is published.
     *
     * @param project  the project
     * @param current  the project's current template definition
     * @param target   the key of the state the move leads to, in the current definition
     * @param guards   the move's checks in the new definition
     * @param proposal the proposal
     * @return what holds it, or empty when nothing else does
     */
    @NotNull
    private Optional<Held> held(@NotNull final Project project,
                                @NotNull final TemplateDefinition current,
                                @NotNull final String target,
                                @NotNull final Guards guards,
                                @NotNull final Waiting proposal) {
        if (proposal.headRevision() == 0) {
            final List<String> missing = guards.requiredFilled() ? List.of("title") : List.of();
            return missing.isEmpty() ? Optional.empty() : Optional.of(new Held(proposal.displayNumber(), 0, missing));
        }
        final int objections = guards.noOpenObjections()
                ? (int) this.positions.list(proposal.id(), proposal.headRevision()).stream()
                .filter(position -> position.stance() == Stance.OBJECTION).count()
                : 0;
        List<String> missing = List.of();
        if (guards.requiredFilled()) {
            final Optional<Revision> head = this.revisions.find(proposal.id(), proposal.headRevision());
            if (head.isPresent()) {
                final ProposalContent content = this.current(project, head.get().content(),
                        head.get().templateVersion());
                missing = TransitionRules.missing(current, content, target).stream()
                        .map(part -> nameOf(current, part)).toList();
            }
        }
        return objections == 0 && missing.isEmpty()
                ? Optional.empty()
                : Optional.of(new Held(proposal.displayNumber(), objections, missing));
    }

    /**
     * Names a part the way the template shows it.
     *
     * @param template the template
     * @param key      the part's key, or {@code title} or {@code group}
     * @return its name, or the key for the title, the group and parts the template does not know
     */
    @NotNull
    private static String nameOf(@NotNull final TemplateDefinition template, @NotNull final String key) {
        return template.sections().stream().filter(section -> section.key().equals(key))
                .map(SectionDefinition::title).findFirst()
                .or(() -> template.fields().stream().filter(field -> field.key().equals(key))
                        .map(FieldDefinition::name).findFirst())
                .orElse(key);
    }

    /**
     * Brings a text written for a template version to the project's current version, as reading a proposal does.
     *
     * @param project the project
     * @param content the text
     * @param version the template version it was written for
     * @return the text under the current version
     */
    @NotNull
    private ProposalContent current(@NotNull final Project project,
                                    @NotNull final ProposalContent content,
                                    final int version) {
        if (version == project.templateVersion()) {
            return content;
        }
        final List<List<TemplateChange>> steps = this.templates.steps(project.id(), project.templateVersion());
        final List<TemplateDefinition> targets = steps.stream().anyMatch(TemplateMigration::needsTarget)
                ? this.templates.targets(project.id(), project.templateVersion()) : List.of();
        return new TemplateMigration(steps, targets).migrate(content, version, project.templateVersion());
    }

    /**
     * A proposal that waits for a move.
     *
     * @param id            its id
     * @param displayNumber its display number
     * @param headRevision  its newest published version, 0 before the first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Waiting(@NotNull UUID id, @NotNull String displayNumber, int headRevision) {
    }

    /**
     * Counts the proposals of a project per state.
     *
     * @param project the project
     * @return the number of proposals by state key
     */
    @NotNull
    private Map<String, Integer> counts(@NotNull final Project project) {
        final Map<String, Integer> counts = new HashMap<>();
        this.database.sql("SELECT state, count(*) AS n FROM proposal WHERE project_id = ? GROUP BY state")
                .param(project.id())
                .query((row, index) -> Map.entry(row.getString("state"), row.getInt("n")))
                .list()
                .forEach(entry -> counts.put(entry.getKey(), entry.getValue()));
        return counts;
    }
}
