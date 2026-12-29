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


package de.splatgames.aether.proposals.server.proposal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.content.RetiredContent;
import de.splatgames.aether.proposals.server.proposal.position.Position;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.workflow.HeldPosition;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailEntry;
import de.splatgames.aether.proposals.server.proposal.workflow.TrailKind;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TransitionDefinition;
import de.splatgames.aether.proposals.server.template.change.ChangeKind;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Drives the proposal process with random sequences of creations, draft saves, publishes, state changes, positions,
 * template changes and passing time, under the Reviewed template, and checks after every step that:
 * <ul>
 *   <li>proposal numbers are 1 to n without gaps or repeats;</li>
 *   <li>every published version is still exactly what was published, and the draft and title are what the model
 *       says, in the shape of the current template;</li>
 *   <li>the trail equals the model's trail entry by entry: kind, time, actor, states, reason, version, template
 *       version and the positions open at that moment;</li>
 *   <li>the positions that count on every version, carried over from older versions, are the model's;</li>
 *   <li>a write passes exactly when the rules, judged here from the model, allow it, and a refused write is refused
 *       with exactly the expected status and problem type and changes nothing.</li>
 * </ul>
 * The rules are written out here from the Reviewed template, not computed the way the server computes them. The
 * template evolves during a sequence: the design section is renamed, the alternatives section retired, and the
 * revision state renamed; the model keeps canonical keys and maps them to the current ones.
 *
 * <p>The number of seeds comes from {@code proposals.seeds}: a number, or {@code all} for {@value #ALL_SEEDS}.
 * A failure names the seed and step. With at least {@value #DEFAULT_SEEDS} seeds, every state change of the
 * template must have passed at least once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProposalModelTest {

    /**
     * The seeds of a long run.
     */
    private static final int ALL_SEEDS = 200;

    /**
     * The seeds of a normal run, and the fewest that must cover every state change.
     */
    private static final int DEFAULT_SEEDS = 6;

    /**
     * The steps of one seed.
     */
    private static final int STEPS = 220;

    /**
     * The most proposals one seed keeps open at a time.
     */
    private static final int PROPOSALS = 3;

    /**
     * The most proposals one seed creates.
     */
    private static final int CREATED = 20;

    /**
     * Every state of the Reviewed template, by canonical key.
     */
    private static final List<String> STATES = List.of("draft", "review", "revision", "accepted", "implemented",
            "rejected", "withdrawn");

    /**
     * The decided and final states, which only a decision reaches.
     */
    private static final Set<String> DECIDED = Set.of("accepted", "implemented", "rejected", "withdrawn");

    /**
     * The sections a draft may fill, by canonical key.
     */
    private static final List<String> SECTIONS = List.of("summary", "motivation", "design", "alternatives");

    /**
     * Every stance, support twice: objections are carried over to later versions until withdrawn and would
     * otherwise block most acceptances.
     */
    private static final List<Stance> STANCES = List.of(Stance.SUPPORT, Stance.SUPPORT, Stance.CONCERN,
            Stance.OBJECTION);

    /**
     * The owner of the project.
     */
    private static final PersonId OWNER = new PersonId(UUID.fromString("00000000-0000-0000-0000-00000000000a"));

    /**
     * A decider.
     */
    private static final PersonId DECIDER = new PersonId(UUID.fromString("00000000-0000-0000-0000-00000000000d"));

    /**
     * Someone who writes proposals.
     */
    private static final PersonId WRITER = new PersonId(UUID.fromString("00000000-0000-0000-0000-0000000000a1"));

    /**
     * Someone who only takes part.
     */
    private static final PersonId GUEST = new PersonId(UUID.fromString("00000000-0000-0000-0000-0000000000b2"));

    /**
     * Everybody, by index.
     */
    private static final List<PersonId> PEOPLE = List.of(OWNER, DECIDER, WRITER, GUEST);
    /**
     * The refusal of a call about a proposal the caller may not see, the same as for one that does not exist.
     */
    private static final Refused MISSING = new Refused(HttpStatus.NOT_FOUND, null);

    /**
     * Every state change of the Reviewed template, by canonical keys.
     */
    private static final Set<String> TRANSITIONS = Set.of("draft>review", "review>draft", "review>accepted",
            "review>rejected", "review>revision", "revision>review", "accepted>implemented", "draft>withdrawn",
            "review>withdrawn", "revision>withdrawn", "accepted>withdrawn");

    /**
     * The states each state can change to; most attempts pick one of them, so that the sequences get deep into the
     * process instead of stopping at the first refusal. Acceptance has the most guards and is listed twice, so that
     * it is tried often enough to pass now and then.
     */
    private static final Map<String, List<String>> NEXT = Map.of(
            "draft", List.of("review", "review", "review", "review", "withdrawn"),
            "review", List.of("draft", "accepted", "accepted", "accepted", "accepted", "revision", "revision",
                    "rejected", "withdrawn"),
            "revision", List.of("review", "review", "withdrawn"),
            "accepted", List.of("implemented", "withdrawn", "withdrawn"),
            "implemented", List.of(),
            "rejected", List.of(),
            "withdrawn", List.of());

    /**
     * The state changes that passed in this run, across seeds, by canonical keys.
     */
    private static final Set<String> PASSED = ConcurrentHashMap.newKeySet();

    /**
     * The seeds that ran.
     */
    private static final AtomicInteger RAN = new AtomicInteger();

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
     * The services under test.
     */
    private ProposalRig rig;

    /**
     * An expected refusal: the exact status and problem type.
     *
     * @param status the status
     * @param type   the problem type; {@code null} only for a plain {@code 404}
     */
    private record Refused(@NotNull HttpStatus status, @Nullable ProblemType type) {

        /**
         * Returns a refusal with a type.
         *
         * @param type the type
         * @return the refusal with the type's usual status
         */
        @NotNull
        static Refused of(@NotNull final ProblemType type) {
            return new Refused(switch (type) {
                case CONTENT_INVALID, MESSAGE_REQUIRED -> HttpStatus.UNPROCESSABLE_CONTENT;
                case NOT_A_WRITER, OWN_PROPOSAL -> HttpStatus.FORBIDDEN;
                case VERSION_NOT_FOUND -> HttpStatus.NOT_FOUND;
                default -> HttpStatus.CONFLICT;
            }, type);
        }
    }

    /**
     * A position written or withdrawn.
     *
     * @param person   who
     * @param revision the version it was written on
     * @param stance   the stance, or {@code null} for a withdrawal
     */
    private record Write(@NotNull PersonId person, int revision, @Nullable Stance stance) {
    }

    /**
     * The project as the model sees it.
     */
    private static final class Model {

        /**
         * The project key.
         */
        private final String key;

        /**
         * How many template steps were taken, 0 to 3.
         */
        private int level;

        /**
         * The proposals.
         */
        private final List<Expected> proposals = new ArrayList<>();

        /**
         * Creates the model.
         *
         * @param key the project key
         */
        Model(@NotNull final String key) {
            this.key = key;
        }

        /**
         * Returns the current template version.
         *
         * @return the version
         */
        int templateVersion() {
            return this.level + 1;
        }

        /**
         * Returns the current key of a section.
         *
         * @param canonical the canonical key
         * @return the key in the current template
         */
        @NotNull
        String section(@NotNull final String canonical) {
            return canonical.equals("design") && this.level >= 1 ? "specification" : canonical;
        }

        /**
         * Returns the current key of a state.
         *
         * @param canonical the canonical key
         * @return the key in the current template
         */
        @NotNull
        String state(@NotNull final String canonical) {
            return canonical.equals("revision") && this.level >= 3 ? "rework" : canonical;
        }
    }

    /**
     * What one proposal should look like.
     */
    private static final class Expected {

        /**
         * Its number.
         */
        private final int number;

        /**
         * Who created it, its only author.
         */
        private final PersonId creator;

        /**
         * Its state, by canonical key.
         */
        private String state = "draft";

        /**
         * When it entered its state.
         */
        private Instant entered;

        /**
         * Its draft save count.
         */
        private long draftVersion = 1;

        /**
         * Its draft, in the shape of the current template.
         */
        private ProposalContent draft;

        /**
         * Its published texts as written, version 1 first.
         */
        private final List<ProposalContent> revisions = new ArrayList<>();

        /**
         * The newest version in the shape of the current template, or {@code null} before the first.
         */
        private ProposalContent head;

        /**
         * Every position written and withdrawn, in order.
         */
        private final List<Write> writes = new ArrayList<>();

        /**
         * The trail.
         */
        private final List<TrailEntry> trail = new ArrayList<>();

        /**
         * Creates the expectation of a new proposal.
         *
         * @param number  its number
         * @param creator who created it
         * @param title   its title
         * @param at      when
         */
        Expected(final int number, @NotNull final PersonId creator, @NotNull final String title,
                 @NotNull final Instant at) {
            this.number = number;
            this.creator = creator;
            this.draft = ProposalContent.titled(title);
            this.entered = at;
        }

        /**
         * Returns the newest version number.
         *
         * @return 0 before the first
         */
        int headNumber() {
            return this.revisions.size();
        }

        /**
         * Returns the positions that count on a version.
         *
         * @param revision the version
         * @return each person's stance and the version it was taken on
         */
        @NotNull
        Map<PersonId, Write> held(final int revision) {
            final Map<PersonId, Write> latest = new HashMap<>();
            for (final Write write : this.writes) {
                final Write before = latest.get(write.person());
                if (write.revision() <= revision && (before == null || write.revision() >= before.revision())) {
                    latest.put(write.person(), write);
                }
            }
            latest.values().removeIf(write -> write.stance() == null);
            return latest;
        }

        /**
         * Appends an entry to the expected trail with the next number.
         *
         * @param kind     the kind
         * @param at       when
         * @param actor    who
         * @param from     the state before, or {@code null}
         * @param to       the state after
         * @param reason   the reason
         * @param template the template version
         * @param open     the positions open at that moment
         */
        void log(@NotNull final TrailKind kind, @NotNull final Instant at, @NotNull final Actor actor,
                 @Nullable final String from, @NotNull final String to, @NotNull final String reason,
                 final int template, @NotNull final List<HeldPosition> open) {
            this.trail.add(new TrailEntry(this.trail.size() + 1, kind, at, actor, from, to, reason,
                    this.headNumber() == 0 ? null : this.headNumber(), template, open));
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
     * Checks that the random sequences reached every state change of the template, so that no rule went untested.
     */
    @AfterAll
    static void coverage() {
        if (RAN.get() >= DEFAULT_SEEDS) {
            assertThat(PASSED).containsExactlyInAnyOrderElementsOf(TRANSITIONS);
        }
    }

    /**
     * Wires the services with a fresh clock.
     */
    @BeforeEach
    void wire() {
        this.rig = new ProposalRig(this.database, this.transactions,
                new TestClock(Instant.parse("2026-12-01T09:00:00Z")));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random sequences keep every invariant of the proposal process")
    void randomSequences(final long seed) {
        final Random random = new Random(seed);
        final Model model = new Model(ProposalRig.uniqueKey("model"));
        final TestClock clock = this.rig.clock;
        final Project project = this.rig.projects.create(Actor.person(OWNER), new NewProject(model.key,
                "Model " + seed, Visibility.PUBLIC, "MP", 3, Set.of(DECIDER), definition(0)));
        for (int step = 0; step < STEPS; step++) {
            final String where = "seed " + seed + ", step " + step;
            Expected touched = null;
            final int choice = random.nextInt(100);
            final PersonId person = PEOPLE.get(random.nextInt(PEOPLE.size()));
            final Actor actor = random.nextInt(5) == 0 ? Actor.agent(person, "helper") : Actor.person(person);
            final List<Expected> open = model.proposals.stream().filter(proposal -> !NEXT.get(proposal.state)
                    .isEmpty()).toList();
            if (model.proposals.size() < CREATED && (open.isEmpty() || (choice < 5 && open.size() < PROPOSALS))) {
                this.create(random, model, actor, where);
            } else if (choice < 8) {
                this.evolve(random, model, where);
                touched = null;
            } else if (choice < 22) {
                clock.advance(Duration.ofDays(random.nextInt(30)).plusHours(random.nextInt(24)));
            } else {
                final List<Expected> pool = open.isEmpty() || random.nextInt(10) == 0 ? model.proposals : open;
                final Expected target = pool.get(random.nextInt(pool.size()));
                touched = target;
                if (choice < 34) {
                    this.save(random, model, fitting(random, actor, target, false), target, where);
                } else if (choice < 46) {
                    this.publish(random, model, fitting(random, actor, target, false), target, where);
                } else if (choice < 82) {
                    this.change(random, model, actor, target, where);
                } else {
                    this.position(random, model, actor, target, where);
                }
            }
            this.check(project, model, where, touched);
        }
        this.check(project, model, "seed " + seed + ", end", null);
        RAN.incrementAndGet();
    }

    /**
     * Mostly replaces a random actor by one who holds the role a write needs, so that sequences get deep into the
     * process; a quarter of the writes keep the random actor and test the refusals.
     *
     * @param random  the random source
     * @param actor   the random actor
     * @param target  the proposal
     * @param decider whether the write needs a decider rather than an author
     * @return the actor to use, keeping whether an agent acts
     */
    @NotNull
    private static Actor fitting(@NotNull final Random random, @NotNull final Actor actor,
                                 @NotNull final Expected target, final boolean decider) {
        if (random.nextInt(4) == 0) {
            return actor;
        }
        final PersonId person = random.nextInt(3) == 0 ? OWNER : decider ? DECIDER : target.creator;
        return actor.agent() == null ? Actor.person(person) : Actor.agent(person, actor.agent());
    }

    /**
     * Returns the Reviewed template after a number of template steps: 1 renames design to specification, 2 retires
     * alternatives, 3 renames revision to rework.
     *
     * @param level how many steps were taken
     * @return the definition
     */
    @NotNull
    static TemplateDefinition definition(final int level) {
        final TemplateDefinition base = Preset.REVIEWED.definition();
        final List<SectionDefinition> sections = new ArrayList<>();
        for (final SectionDefinition section : base.sections()) {
            if (section.key().equals("alternatives") && level >= 2) {
                continue;
            }
            sections.add(section.key().equals("design") && level >= 1 ? new SectionDefinition("specification",
                    "Specification", section.help(), section.requiredFrom()) : section);
        }
        final List<StateDefinition> states = base.states().stream().map(state -> state.key().equals("revision")
                && level >= 3 ? new StateDefinition("rework", "Rework", state.kind(), state.text(),
                state.description()) : state).toList();
        final List<TransitionDefinition> transitions = base.transitions().stream().map(transition ->
                new TransitionDefinition(rework(transition.from(), level), rework(transition.to(), level),
                        transition.who(), transition.guards(), transition.ask())).toList();
        return new TemplateDefinition(base.name(), states, transitions, base.fields(), sections, base.groups());
    }

    /**
     * Renames revision to rework from the third template step on.
     *
     * @param state a state key
     * @param level how many steps were taken
     * @return the key at that level
     */
    @NotNull
    private static String rework(@NotNull final String state, final int level) {
        return state.equals("revision") && level >= 3 ? "rework" : state;
    }

    /**
     * Returns the changes of a template step.
     *
     * @param level the level the step leads to, 1 to 3
     * @return the changes
     */
    @NotNull
    static List<TemplateChange> changes(final int level) {
        return switch (level) {
            case 1 -> List.of(TemplateChange.rename(ChangeKind.RENAME_SECTION, "design", "specification"));
            case 2 -> List.of(TemplateChange.retire(ChangeKind.RETIRE_SECTION, "alternatives"));
            default -> List.of(TemplateChange.rename(ChangeKind.RENAME_STATE, "revision", "rework"));
        };
    }

    /**
     * Applies a template step to a text in the shape of the previous version, as the model understands it.
     *
     * @param content the text
     * @param level   the level the step leads to
     * @return the text in the new shape
     */
    @NotNull
    private static ProposalContent migrate(@NotNull final ProposalContent content, final int level) {
        final Map<String, String> sections = new TreeMap<>(content.sections());
        RetiredContent retired = content.retired();
        if (level == 1 && sections.containsKey("design")) {
            sections.put("specification", sections.remove("design"));
        } else if (level == 2 && sections.containsKey("alternatives")) {
            final Map<String, String> old = new TreeMap<>(retired.sections());
            old.put("alternatives", sections.remove("alternatives"));
            retired = new RetiredContent(retired.fields(), old, retired.groups());
        }
        return new ProposalContent(content.title(), content.group(), content.fields(), sections, retired);
    }

    /**
     * Publishes the next template version, sometimes from a stale base version.
     *
     * @param random the random source
     * @param model  the model
     * @param where  the seed and step
     */
    private void evolve(@NotNull final Random random, @NotNull final Model model, @NotNull final String where) {
        if (model.level == 3) {
            return;
        }
        final int level = model.level + 1;
        final boolean stale = random.nextInt(5) == 0;
        final int base = stale ? model.templateVersion() - 1 : model.templateVersion();
        final Instant now = this.rig.clock.instant();
        final ApiException refused = attempt(() -> this.rig.projects.publishTemplate(Actor.person(OWNER), model.key,
                base, definition(level), changes(level)));
        if (stale) {
            assertRefused(refused, where, Refused.of(ProblemType.VERSION_CONFLICT));
            return;
        }
        assertThat(refused).as(where).isNull();
        model.level = level;
        for (final Expected proposal : model.proposals) {
            proposal.draft = migrate(proposal.draft, level);
            if (proposal.head != null) {
                proposal.head = migrate(proposal.head, level);
            }
            if (level == 3 && proposal.state.equals("revision")) {
                proposal.log(TrailKind.RENAMED, now, Actor.person(OWNER), "revision", "rework",
                        "Template version 4 renamed the state", model.templateVersion(), List.of());
            }
        }
    }

    /**
     * Creates a proposal, sometimes with an invalid title.
     *
     * @param random the random source
     * @param model  the model
     * @param actor  who creates it
     * @param where  the seed and step
     */
    private void create(@NotNull final Random random, @NotNull final Model model, @NotNull final Actor actor,
                        @NotNull final String where) {
        final String title = random.nextInt(6) == 0 ? " " : "Proposal " + random.nextInt(1000);
        final Instant now = this.rig.clock.instant();
        final ApiException refused = attempt(() -> this.rig.proposals.create(actor, model.key, title, null));
        if (title.isBlank()) {
            assertRefused(refused, where, Refused.of(ProblemType.CONTENT_INVALID));
            return;
        }
        assertThat(refused).as(where).isNull();
        final Expected created = new Expected(model.proposals.size() + 1, actor.person(), title, now);
        created.log(TrailKind.CREATED, now, actor, null, "draft", "", model.templateVersion(), List.of());
        model.proposals.add(created);
    }

    /**
     * Saves a random draft, sometimes from a stale save count, for an old template version or with invalid text.
     *
     * @param random the random source
     * @param model  the model
     * @param actor  who saves
     * @param target the proposal
     * @param where  the seed and step
     */
    private void save(@NotNull final Random random, @NotNull final Model model, @NotNull final Actor actor,
                      @NotNull final Expected target, @NotNull final String where) {
        final long base = random.nextInt(4) == 0 ? target.draftVersion - 1 - random.nextInt(2) : target.draftVersion;
        final int template = model.level > 0 && random.nextInt(8) == 0 ? random.nextInt(model.templateVersion()) + 1
                : model.templateVersion();
        final Map<String, String> sections = new TreeMap<>();
        for (final String section : SECTIONS) {
            if (random.nextInt(12) > 0 && !(section.equals("alternatives") && model.level >= 2)) {
                sections.put(model.section(section), "Text of " + section + " " + random.nextInt(5));
            }
        }
        final boolean invalid = random.nextInt(8) == 0;
        if (invalid) {
            sections.put(random.nextBoolean() ? "ghost" : model.level >= 1 ? "design" : "specification", "No such");
        }
        final Map<String, String> fields = random.nextBoolean() ? Map.of("target", "0.2.0") : Map.of();
        final String title = "Proposal " + target.number + "." + random.nextInt(3);
        final Refused expected;
        if (hidden(actor, target)) {
            expected = MISSING;
        } else if (!writer(actor, target)) {
            expected = Refused.of(ProblemType.NOT_A_WRITER);
        } else if (frozen(target.state)) {
            expected = Refused.of(ProblemType.TEXT_FROZEN);
        } else if (base != target.draftVersion) {
            expected = Refused.of(ProblemType.VERSION_CONFLICT);
        } else if (template != model.templateVersion()) {
            expected = Refused.of(ProblemType.TEMPLATE_CHANGED);
        } else if (invalid) {
            expected = Refused.of(ProblemType.CONTENT_INVALID);
        } else {
            expected = null;
        }
        final ApiException refused = attempt(() -> this.rig.proposals.saveDraft(actor, model.key, target.number,
                new DraftEdit(base, template, title, null, fields, sections)));
        if (expected == null) {
            assertThat(refused).as(where).isNull();
            target.draftVersion++;
            target.draft = new ProposalContent(title, null, fields, sections, target.draft.retired());
        } else {
            assertRefused(refused, where, expected);
        }
    }

    /**
     * Publishes the draft, sometimes from a stale save count or without a message.
     *
     * @param random the random source
     * @param model  the model
     * @param actor  who publishes
     * @param target the proposal
     * @param where  the seed and step
     */
    private void publish(@NotNull final Random random, @NotNull final Model model, @NotNull final Actor actor,
                         @NotNull final Expected target, @NotNull final String where) {
        final long base = random.nextInt(5) == 0 ? target.draftVersion + 1 : target.draftVersion;
        final String message = random.nextBoolean() ? "" : "Changes " + random.nextInt(9);
        final Refused expected;
        if (hidden(actor, target)) {
            expected = MISSING;
        } else if (!writer(actor, target)) {
            expected = Refused.of(ProblemType.NOT_A_WRITER);
        } else if (frozen(target.state)) {
            expected = Refused.of(ProblemType.TEXT_FROZEN);
        } else if (amendmentOnly(target.state) && message.isEmpty()) {
            expected = Refused.of(ProblemType.MESSAGE_REQUIRED);
        } else if (base != target.draftVersion) {
            expected = Refused.of(ProblemType.VERSION_CONFLICT);
        } else if (target.draft.equals(target.head)) {
            expected = Refused.of(ProblemType.NOTHING_TO_PUBLISH);
        } else {
            expected = null;
        }
        final ApiException refused = attempt(() -> this.rig.proposals.publish(actor, model.key, target.number, base,
                message));
        if (expected == null) {
            assertThat(refused).as(where).isNull();
            target.revisions.add(target.draft);
            target.head = target.draft;
        } else {
            assertRefused(refused, where, expected);
        }
    }

    /**
     * Tries a random state change, sometimes from a stale state, as a plain change or as a decision, and checks the
     * verdict against the rules: a plain change into a decided or final state is refused.
     *
     * @param random the random source
     * @param model  the model
     * @param actor  who changes it
     * @param target the proposal
     * @param where  the seed and step
     */
    private void change(@NotNull final Random random, @NotNull final Model model, @NotNull final Actor actor,
                        @NotNull final Expected target, @NotNull final String where) {
        final List<String> next = NEXT.get(target.state);
        final String to = next.isEmpty() || random.nextInt(6) == 0 ? STATES.get(random.nextInt(STATES.size()))
                : next.get(random.nextInt(next.size()));
        final String from = random.nextInt(8) == 0 ? STATES.get(random.nextInt(STATES.size())) : target.state;
        final String reason = random.nextInt(5) == 0 ? "" : "Because " + random.nextInt(9);
        final Instant now = this.rig.clock.instant();
        final Actor mover = fitting(random, actor, target, List.of("accepted", "implemented", "rejected", "revision")
                .contains(to));
        final boolean decision = DECIDED.contains(to) ? random.nextInt(4) != 0 : random.nextInt(4) == 0;
        final ApiException refused = attempt(() -> {
            if (decision) {
                this.rig.decide(mover, model.key, target.number, model.state(from), model.state(to), reason);
            } else {
                this.rig.states.change(mover, model.key, target.number, model.state(from), model.state(to), reason);
            }
        });
        if (hidden(mover, target)) {
            assertRefused(refused, where, MISSING);
            return;
        }
        if (!from.equals(target.state)) {
            assertRefused(refused, where, Refused.of(ProblemType.STATE_CHANGED));
            return;
        }
        if (this.allowed(mover.person(), model, target, to, reason, now)) {
            if (!decision && DECIDED.contains(to)) {
                assertRefused(refused, where + ": " + target.state + " -> " + to, Refused.of(
                        ProblemType.DECISION_REQUIRED));
                return;
            }
            assertThat(refused).as(where + ": %s -> %s by %s", target.state, to, mover).isNull();
            PASSED.add(target.state + ">" + to);
            final List<HeldPosition> open = target.held(target.headNumber()).values().stream()
                    .filter(write -> write.stance() != Stance.SUPPORT)
                    .sorted(Comparator.comparing(write -> write.person().value()))
                    .map(write -> new HeldPosition(write.person(), write.stance(), write.revision())).toList();
            target.log(TrailKind.TRANSITION, now, mover, model.state(target.state), model.state(to), reason,
                    model.templateVersion(), open);
            target.state = to;
            target.entered = now;
        } else {
            assertRefused(refused, where + ": " + target.state + " -> " + to, Refused.of(
                    ProblemType.TRANSITION_REFUSED));
        }
    }

    /**
     * Sets or withdraws a position on a random version.
     *
     * @param random the random source
     * @param model  the model
     * @param actor  who takes it
     * @param target the proposal
     * @param where  the seed and step
     */
    private void position(@NotNull final Random random, @NotNull final Model model, @NotNull final Actor actor,
                          @NotNull final Expected target, @NotNull final String where) {
        final int revision = random.nextInt(target.headNumber() + 2);
        final boolean exists = revision >= 1 && revision <= target.headNumber();
        final Refused expected = hidden(actor, target) ? MISSING
                : !exists ? Refused.of(ProblemType.VERSION_NOT_FOUND)
                : revision != target.headNumber() ? Refused.of(ProblemType.NOT_NEWEST_VERSION) : null;
        if (random.nextInt(5) < 2) {
            final boolean[] result = new boolean[1];
            final ApiException refused = attempt(() -> result[0] = this.rig.positions.withdraw(actor, model.key,
                    target.number, revision));
            if (expected != null) {
                assertRefused(refused, where, expected);
                return;
            }
            assertThat(refused).as(where).isNull();
            final boolean held = target.held(revision).containsKey(actor.person());
            assertThat(result[0]).as(where).isEqualTo(held);
            if (held) {
                target.writes.add(new Write(actor.person(), revision, null));
            }
            return;
        }
        final Stance stance = STANCES.get(random.nextInt(STANCES.size()));
        final ApiException refused = attempt(() -> this.rig.positions.set(actor, model.key, target.number, revision,
                stance));
        // Its author takes no new position on a proposal; only one already held could still be changed.
        final Refused own = expected == null && actor.person().equals(target.creator)
                && !target.held(revision).containsKey(actor.person()) ? Refused.of(ProblemType.OWN_PROPOSAL) : null;
        if (expected != null || own != null) {
            assertRefused(refused, where, Objects.requireNonNullElse(expected, own));
        } else {
            assertThat(refused).as(where).isNull();
            target.writes.add(new Write(actor.person(), revision, stance));
        }
    }

    /**
     * Decides from the Reviewed template, written out here, whether a state change may pass.
     *
     * @param person who asks
     * @param model  the model
     * @param target the proposal
     * @param to     the target state, by canonical key
     * @param reason the reason
     * @param now    the time
     * @return whether every rule passes
     */
    private boolean allowed(@NotNull final PersonId person, @NotNull final Model model, @NotNull final Expected target,
                            @NotNull final String to, @NotNull final String reason, @NotNull final Instant now) {
        final boolean author = person.equals(target.creator) || person.equals(OWNER);
        final boolean decider = person.equals(DECIDER) || person.equals(OWNER);
        final boolean note = !reason.isBlank();
        final boolean filled = target.head != null && filled(model, target.head);
        final String from = target.state;
        if (to.equals("withdrawn")) {
            return List.of("draft", "review", "revision", "accepted").contains(from) && author && note;
        }
        return switch (from + ">" + to) {
            case "draft>review", "revision>review" -> author && filled;
            case "review>draft" -> author && note;
            case "review>rejected", "review>revision" -> decider && note;
            case "accepted>implemented" -> decider;
            case "review>accepted" -> decider && filled && note && objections(target) == 0
                    && !now.isBefore(target.entered.plus(Duration.ofDays(14)));
            default -> false;
        };
    }

    /**
     * Tells whether a text has everything the Reviewed template requires from review on.
     *
     * @param model   the model
     * @param content the text, in the shape of the current template
     * @return whether title and required sections hold more than white space
     */
    private static boolean filled(@NotNull final Model model, @NotNull final ProposalContent content) {
        return !content.title().isBlank() && List.of("summary", "motivation", "design").stream()
                .noneMatch(section -> content.section(model.section(section)).isBlank());
    }

    /**
     * Counts the objections that count on the newest version.
     *
     * @param target the proposal
     * @return the count
     */
    private static long objections(@NotNull final Expected target) {
        return target.held(target.headNumber()).values().stream().filter(write -> write.stance() == Stance.OBJECTION)
                .count();
    }

    /**
     * Tells whether a person may change the text of a proposal.
     *
     * @param actor  the actor
     * @param target the proposal
     * @return whether the person is its author or the owner
     */
    private static boolean writer(@NotNull final Actor actor, @NotNull final Expected target) {
        return actor.person().equals(target.creator) || actor.person().equals(OWNER);
    }

    /**
     * Tells whether a proposal is hidden from a person: nothing of it is published yet, and the person is neither a
     * member of the project nor its author, so every call about it answers as if it did not exist.
     *
     * @param actor  the actor
     * @param target the proposal
     * @return whether the proposal is hidden from the actor
     */
    private static boolean hidden(@NotNull final Actor actor, @NotNull final Expected target) {
        return target.headNumber() == 0 && !List.of(OWNER, DECIDER, target.creator).contains(actor.person());
    }

    /**
     * Tells whether a state of the Reviewed template freezes the text.
     *
     * @param state the canonical state
     * @return whether it does
     */
    private static boolean frozen(@NotNull final String state) {
        return state.equals("rejected") || state.equals("withdrawn");
    }

    /**
     * Tells whether a state of the Reviewed template only allows amendments.
     *
     * @param state the canonical state
     * @return whether it does
     */
    private static boolean amendmentOnly(@NotNull final String state) {
        return state.equals("accepted") || state.equals("implemented");
    }

    /**
     * Checks every invariant against the database: the numbers and template version always, and the full state of
     * the proposal a step wrote to, or of every proposal after a creation, a template change, a passing of time and
     * at the end of a sequence.
     *
     * @param project the project
     * @param model   the model
     * @param where   the seed and step
     * @param only    the proposal the step wrote to, or {@code null} to check every proposal
     */
    private void check(@NotNull final Project project, @NotNull final Model model, @NotNull final String where,
                       @Nullable final Expected only) {
        assertThat(this.rig.projectRows.find(model.key).orElseThrow().templateVersion()).as(where)
                .isEqualTo(model.templateVersion());
        final List<Proposal> stored = this.rig.proposalRows.list(project.id(), 100);
        assertThat(stored).as(where).extracting(Proposal::number).containsExactlyElementsOf(
                model.proposals.stream().map(proposal -> proposal.number).sorted((left, right) -> right - left)
                        .toList());
        final Map<Integer, Proposal> byNumber = new LinkedHashMap<>();
        stored.forEach(proposal -> byNumber.put(proposal.number(), proposal));
        for (final Expected proposal : only == null ? model.proposals : List.of(only)) {
            final Proposal row = byNumber.get(proposal.number);
            final String at = where + ", proposal " + proposal.number;
            assertThat(row.state()).as(at).isEqualTo(model.state(proposal.state));
            assertThat(row.stateEnteredAt()).as(at).isEqualTo(proposal.entered);
            assertThat(row.headRevision()).as(at).isEqualTo(proposal.headNumber());
            assertThat(row.title()).as(at).isEqualTo(proposal.headNumber() == 0 ? proposal.draft.title()
                    : proposal.revisions.getLast().title());
            assertThat(row.draftVersion()).as(at).isEqualTo(proposal.draftVersion);
            assertThat(this.rig.proposals.draft(Actor.person(OWNER), model.key, proposal.number).content()).as(at)
                    .isEqualTo(proposal.draft);
            assertThat(this.rig.revisionRows.list(row.id())).as(at).extracting(Revision::content)
                    .containsExactlyElementsOf(proposal.revisions);
            assertThat(this.rig.trailRows.list(row.id())).as(at).containsExactlyElementsOf(proposal.trail);
            for (int revision = 1; revision <= proposal.headNumber(); revision++) {
                final Map<PersonId, Write> held = new HashMap<>();
                for (final Position position : this.rig.positionRows.list(row.id(), revision)) {
                    held.put(position.actor().person(), new Write(position.actor().person(), position.revision(),
                            position.stance()));
                }
                assertThat(held).as(at + ", version " + revision).isEqualTo(proposal.held(revision));
            }
        }
    }

    /**
     * Runs a call and returns its refusal.
     *
     * @param call the call
     * @return the refusal, {@code null} if the call passed
     */
    @Nullable
    private static ApiException attempt(@NotNull final Runnable call) {
        try {
            call.run();
            return null;
        } catch (final ApiException refusal) {
            return refusal;
        }
    }

    /**
     * Checks that a call was refused with exactly the expected status and problem type.
     *
     * @param refused  the refusal, or {@code null}
     * @param where    the seed and step
     * @param expected the expected refusal
     */
    private static void assertRefused(@Nullable final ApiException refused, @NotNull final String where,
                                      @NotNull final Refused expected) {
        if (refused == null) {
            fail(where + ": expected the refusal " + expected);
            return;
        }
        assertThat(new Refused(refused.status(), refused.type())).as(where + ": " + refused.getMessage())
                .isEqualTo(expected);
    }
}
