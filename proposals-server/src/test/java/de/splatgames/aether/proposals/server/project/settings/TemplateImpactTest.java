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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.settings.TemplateImpact.Held;
import de.splatgames.aether.proposals.server.project.settings.TemplateImpact.ReviewChange;
import de.splatgames.aether.proposals.server.project.settings.TemplateImpact.StateMove;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.InvalidatedValues;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.proposal.XipFixture;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.Guards;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import de.splatgames.aether.proposals.server.template.change.ChangeKind;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tests the preview of a template change, and that template changes never lose a proposal's text: renamed sections
 * keep it, retired sections move it to the retired part, across any sequence of versions.
 *
 * <p>The number of seeds comes from {@code proposals.seeds}: a number, or {@code all} for {@value #ALL_SEEDS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class TemplateImpactTest {

    /**
     * A member who objects.
     */
    private static final Actor CRITIC = Actor.person(new PersonId(UUID.randomUUID()));

    /**
     * The project's owner.
     */
    private static final Actor OWNER = Actor.person(new PersonId(UUID.fromString(
            "00000000-0000-0000-0000-0000000000e2")));

    /**
     * The seeds of a normal run.
     */
    private static final int DEFAULT_SEEDS = 6;

    /**
     * The seeds of a long run.
     */
    private static final int ALL_SEEDS = 60;

    /**
     * The template versions one seed publishes.
     */
    private static final int STEPS = 5;

    /**
     * The database of the test server.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Its transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

    /**
     * The services.
     */
    private ProposalRig rig;

    /**
     * The service under test.
     */
    private TemplateImpactService impacts;

    /**
     * The XINI project with XIP-0007 published once and in review.
     */
    private Project project;

    /**
     * Creates the project and the proposal.
     */
    @BeforeEach
    void xini() {
        this.rig = new ProposalRig(this.database, this.transactions, new TestClock(Instant.parse(
                "2026-12-27T09:00:00Z")));
        final TemplateStore templates = new TemplateStore(this.database);
        this.impacts = new TemplateImpactService(this.rig.projects, templates,
                new InvalidatedValues(this.rig.proposalRows, templates), this.database, this.transactions,
                this.rig.revisionRows, this.rig.positionRows, this.rig.clock);
        this.project = this.rig.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("imp"), "XINI",
                Visibility.PUBLIC, "XIP", 4, Set.of(), XiniTemplate.definition()));
        final ProposalContent xip = XipFixture.xip7();
        this.rig.proposals.create(OWNER, this.project.key(), xip.title(), xip.group());
        this.rig.proposals.saveDraft(OWNER, this.project.key(), 1, new DraftEdit(1, 1, xip.title(), xip.group(),
                xip.fields(), xip.sections()));
        this.rig.proposals.publish(OWNER, this.project.key(), 1, 2, "");
        this.rig.states.change(OWNER, this.project.key(), 1, "draft", "review", "");
    }

    @Test
    @DisplayName("the preview tells which proposals move and what retires, and writes nothing")
    void preview() {
        final TemplateDefinition next = renamed(XiniTemplate.definition(), "review", "discussion", "prior-art");
        final List<TemplateChange> changes = List.of(TemplateChange.retire(ChangeKind.RETIRE_SECTION, "prior-art"),
                TemplateChange.rename(ChangeKind.RENAME_STATE, "review", "discussion"));

        final TemplateImpact impact = this.impacts.impact(OWNER, this.project.key(), 1, next, changes);

        assertThat(impact.publishable()).isTrue();
        assertThat(impact.stale()).isFalse();
        assertThat(impact.nextVersion()).isEqualTo(2);
        assertThat(impact.proposals()).isEqualTo(1);
        assertThat(impact.stateMoves()).containsExactly(new StateMove("review", "discussion", 1));
        assertThat(impact.retirements()).containsExactly(TemplateChange.retire(ChangeKind.RETIRE_SECTION,
                "prior-art"));
        assertThat(this.rig.projectRows.find(this.project.key()).orElseThrow().templateVersion()).isEqualTo(1);
        assertThat(this.rig.proposalRows.find(this.project.id(), 1).orElseThrow().state()).isEqualTo("review");
        this.rig.projects.publishTemplate(OWNER, this.project.key(), 1, next, changes);
        assertThat(this.rig.proposalRows.find(this.project.id(), 1).orElseThrow().state()).isEqualTo("discussion");
    }

    @Test
    @DisplayName("the preview names a dropped state that holds proposals, a missing step and a stale base")
    void refusals() {
        final TemplateDefinition next = renamed(XiniTemplate.definition(), "review", "discussion", null);

        final TemplateImpact dropped = this.impacts.impact(OWNER, this.project.key(), 1, next, List.of());
        assertThat(dropped.publishable()).isFalse();
        assertThat(dropped.blockedStates()).containsExactly(new StateMove("review", "review", 1));

        final TemplateDefinition noSection = renamed(XiniTemplate.definition(), "review", "review", "prior-art");
        final TemplateImpact unexplained = this.impacts.impact(OWNER, this.project.key(), 1, noSection, List.of());
        assertThat(unexplained.publishable()).isFalse();
        assertThat(unexplained.problems()).isNotEmpty();

        final TemplateImpact stale = this.impacts.impact(OWNER, this.project.key(), 7, XiniTemplate.definition(),
                List.of());
        assertThat(stale.stale()).isTrue();
        assertThat(stale.publishable()).isFalse();
    }

    @Test
    @DisplayName("every problem of the step carries its code at the same index, in the preview and in the refusal "
            + "of publishing")
    void stepRules() {
        final TemplateDefinition noSection = renamed(XiniTemplate.definition(), "review", "review", "prior-art");
        final List<TemplateChange> changes = List.of(TemplateChange.retire(ChangeKind.RETIRE_SECTION, "design"));

        final TemplateImpact impact = this.impacts.impact(OWNER, this.project.key(), 1, noSection, changes);
        assertThat(impact.problems()).hasSize(2);
        assertThat(impact.rules()).hasSameSizeAs(impact.problems());
        assertThat(impact.rules().get(0)).isEqualTo(Map.of("rule", "template-change-still-present",
                "change", "retire-section", "key", "design", "part", "section", "name", "Design"));
        assertThat(impact.rules().get(1)).isEqualTo(Map.of("rule", "template-part-missing", "key", "prior-art",
                "part", "section", "name", "Prior art"));

        final ApiException refusal = catchThrowableOfType(ApiException.class, () -> this.rig.projects
                .publishTemplate(OWNER, this.project.key(), 1, noSection, changes));
        assertThat(refusal.type()).isEqualTo(ProblemType.TEMPLATE_INVALID);
        assertThat(refusal.properties()).containsEntry("problems", impact.problems())
                .containsEntry("rules", impact.rules());
        assertThat(this.rig.projectRows.find(this.project.key()).orElseThrow().templateVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("a shorter review names the proposals that need not wait any longer, a longer one names none")
    void reviewTime() {
        final TemplateDefinition fortnight = waiting(XiniTemplate.definition(), 14);
        this.rig.projects.publishTemplate(OWNER, this.project.key(), 1, fortnight, List.of());
        final String xip = this.project.formatNumber(1);

        final TemplateImpact none = this.impacts.impact(OWNER, this.project.key(), 2,
                waiting(XiniTemplate.definition(), 0), List.of());
        assertThat(none.reviewChanges()).containsExactly(new ReviewChange("review", "accepted", 14, 0, List.of(xip)));

        this.rig.clock.advance(Duration.ofDays(5));
        assertThat(this.impacts.impact(OWNER, this.project.key(), 2, waiting(XiniTemplate.definition(), 5),
                List.of()).reviewChanges()).containsExactly(new ReviewChange("review", "accepted", 14, 5,
                List.of(xip)));
        assertThat(this.impacts.impact(OWNER, this.project.key(), 2, waiting(XiniTemplate.definition(), 6),
                List.of()).reviewChanges()).containsExactly(new ReviewChange("review", "accepted", 14, 6,
                List.of()));
        assertThat(this.impacts.impact(OWNER, this.project.key(), 2, waiting(XiniTemplate.definition(), 20),
                List.of()).reviewChanges()).containsExactly(new ReviewChange("review", "accepted", 14, 20,
                List.of()));
        assertThat(this.impacts.impact(OWNER, this.project.key(), 2, fortnight, List.of()).reviewChanges())
                .isEmpty();

        final TemplateDefinition moved = renamed(waiting(XiniTemplate.definition(), 0), "review", "discussion",
                null);
        assertThat(this.impacts.impact(OWNER, this.project.key(), 2, moved, List.of(TemplateChange.rename(
                ChangeKind.RENAME_STATE, "review", "discussion"))).reviewChanges())
                .containsExactly(new ReviewChange("discussion", "accepted", 14, 0, List.of(xip)));
        assertThat(this.rig.proposalRows.find(this.project.id(), 1).orElseThrow().state()).isEqualTo("review");
    }

    @Test
    @DisplayName("a proposal the review time no longer holds is named with the open objection that still holds it")
    void reviewTimeRespectsObjections() {
        final TemplateDefinition fortnight = strict(14);
        this.rig.projects.publishTemplate(OWNER, this.project.key(), 1, fortnight, List.of());
        final String xip = this.project.formatNumber(1);
        this.rig.positions.set(CRITIC, this.project.key(), 1, 1, Stance.OBJECTION);

        final TemplateImpact objected = this.impacts.impact(OWNER, this.project.key(), 2,
                strict(0), List.of());
        assertThat(objected.reviewChanges()).containsExactly(new ReviewChange("review", "accepted", 14, 0,
                List.of(xip), List.of(new Held(xip, 1, List.of()))));

        this.rig.positions.set(CRITIC, this.project.key(), 1, 1, Stance.SUPPORT);
        assertThat(this.impacts.impact(OWNER, this.project.key(), 2, strict(0),
                List.of()).reviewChanges()).containsExactly(new ReviewChange("review", "accepted", 14, 0,
                List.of(xip), List.of()));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("any sequence of section renames and retirements keeps every text of the proposal")
    void templateChangesKeepText(final long seed) {
        final Random random = new Random(seed);
        final ProposalContent original = XipFixture.xip7();
        final Map<String, Integer> texts = count(original.sections(), Map.of());
        TemplateDefinition current = XiniTemplate.definition();
        for (int step = 0; step < STEPS; step++) {
            final List<SectionDefinition> sections = new ArrayList<>();
            final List<TemplateChange> changes = new ArrayList<>();
            for (int index = 0; index < current.sections().size(); index++) {
                final SectionDefinition section = current.sections().get(index);
                final int choice = random.nextInt(4);
                if (choice == 0 && current.sections().size() - changes.size() > 1) {
                    changes.add(TemplateChange.retire(ChangeKind.RETIRE_SECTION, section.key()));
                } else if (choice == 1) {
                    final String key = "s" + step + "x" + index;
                    changes.add(TemplateChange.rename(ChangeKind.RENAME_SECTION, section.key(), key));
                    sections.add(new SectionDefinition(key, section.title() + " " + step, section.help(),
                            section.requiredFrom()));
                } else {
                    sections.add(section);
                }
            }
            if (random.nextBoolean()) {
                sections.add(new SectionDefinition("n" + step, "New " + step, "", null));
            }
            final TemplateDefinition next = new TemplateDefinition(current.name(), current.states(),
                    current.transitions(), current.fields(), sections, current.groups());
            final int base = step + 1;
            final TemplateImpact impact = this.impacts.impact(OWNER, this.project.key(), base, next, changes);
            assertThat(impact.publishable()).as("seed %d step %d: %s", seed, step, impact.problems()).isTrue();
            this.rig.projects.publishTemplate(OWNER, this.project.key(), base, next, changes);
            current = next;

            final ProposalContent draft = this.rig.proposals.draft(OWNER, this.project.key(), 1).content();
            assertThat(count(draft.sections(), draft.retired().sections()))
                    .as("seed %d step %d: every text is in a section or in the retired part", seed, step)
                    .isEqualTo(texts);
            assertThat(this.rig.revisionRows.find(this.rig.proposalRows.find(this.project.id(), 1).orElseThrow()
                    .id(), 1).orElseThrow().content()).as("seed %d step %d: the published version", seed, step)
                    .isEqualTo(original);
        }
    }

    /**
     * Returns the seeds to run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    /**
     * Counts the texts of sections and retired sections.
     *
     * @param sections the section texts
     * @param retired  the retired section texts
     * @return how often each text occurs
     */
    @NotNull
    private static Map<String, Integer> count(@NotNull final Map<String, String> sections,
                                              @NotNull final Map<String, String> retired) {
        final Map<String, Integer> counts = new HashMap<>();
        sections.values().forEach(text -> counts.merge(text, 1, Integer::sum));
        retired.values().forEach(text -> counts.merge(text, 1, Integer::sum));
        return counts;
    }

    /**
     * Returns a template whose move from review to accepted waits the given number of days.
     *
     * @param base the template
     * @param days the days under discussion at least
     * @return the template
     */
    @NotNull
    private static TemplateDefinition waiting(@NotNull final TemplateDefinition base, final int days) {
        final List<TransitionDefinition> transitions = base.transitions().stream().map(transition ->
                transition.from().equals("review") && transition.to().equals("accepted")
                        ? new TransitionDefinition(transition.from(), transition.to(), transition.who(),
                        new Guards(transition.guards().requiredFilled(), transition.guards().decisionNote(),
                                transition.guards().noOpenObjections(), days), transition.ask())
                        : transition).toList();
        return new TemplateDefinition(base.name(), base.states(), transitions, base.fields(), base.sections(),
                base.groups());
    }

    /**
     * Returns the XINI template whose move from review to accepted asks for no open objection and a minimum review.
     *
     * @param days the minimum review in days
     * @return the template
     */
    @NotNull
    private static TemplateDefinition strict(final int days) {
        final TemplateDefinition base = waiting(XiniTemplate.definition(), days);
        final List<TransitionDefinition> transitions = base.transitions().stream().map(transition ->
                transition.from().equals("review") && transition.to().equals("accepted")
                        ? new TransitionDefinition(transition.from(), transition.to(), transition.who(),
                        new Guards(transition.guards().requiredFilled(), transition.guards().decisionNote(), true,
                                days), transition.ask())
                        : transition).toList();
        return new TemplateDefinition(base.name(), base.states(), transitions, base.fields(), base.sections(),
                base.groups());
    }

    /**
     * Returns a template with a state renamed and a section left out.
     *
     * @param base    the template
     * @param from    the state to rename
     * @param to      its new key
     * @param without the section to leave out, or {@code null}
     * @return the template
     */
    @NotNull
    private static TemplateDefinition renamed(@NotNull final TemplateDefinition base, @NotNull final String from,
                                              @NotNull final String to, @Nullable final String without) {
        final List<SectionDefinition> sections = base.sections().stream()
                .filter(section -> !section.key().equals(without))
                .map(section -> new SectionDefinition(section.key(), section.title(), section.help(),
                        from.equals(section.requiredFrom()) ? to : section.requiredFrom()))
                .toList();
        final List<StateDefinition> states = base.states().stream().map(state -> state.key().equals(from)
                ? new StateDefinition(to, "Discussion", state.kind(), state.text(), null) : state).toList();
        final List<TransitionDefinition> transitions = base.transitions().stream().map(transition ->
                new TransitionDefinition(transition.from().equals(from) ? to : transition.from(),
                        transition.to().equals(from) ? to : transition.to(), transition.who(),
                        transition.guards(), transition.ask())).toList();
        return new TemplateDefinition(base.name(), states, transitions, base.fields(), sections, base.groups());
    }
}
