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


package de.splatgames.aether.proposals.server.project.web;

import de.splatgames.aether.proposals.server.notification.mail.SettingsStore;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectOpened;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.listing.ProjectListing;
import de.splatgames.aether.proposals.server.project.people.ProjectPeople;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.DecidersBody;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.NewProjectBody;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.PeopleView;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.PersonNameView;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.PresetView;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.ProjectPageView;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.ProjectView;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.TemplateUpdateBody;
import de.splatgames.aether.proposals.server.project.web.ProjectBodies.TemplateView;
import de.splatgames.aether.proposals.server.template.TemplateCodec;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * The REST API of projects, their templates and deciders.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Projects", description = "Projects hold proposals. Each has one current template that defines the "
        + "states, the state changes with their rules, the header fields, the sections and the groups of its "
        + "proposals. Templates are versioned: a new version names how it follows from the previous one, so the "
        + "text of every proposal moves along without loss.")
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectController {

    /**
     * Creates, finds and changes projects.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Tells who asks.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Runs each read in one snapshot, so that a change committed in between never mixes into it.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Lists the projects a person may read.
     */
    @NotNull
    private final ProjectListing listing;

    /**
     * Names the people who acted in a project.
     */
    @NotNull
    private final ProjectPeople people;

    /**
     * Tells the inbox that a person opened a project.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * The people's settings, for the language a person chose.
     */
    @NotNull
    private final SettingsStore settings;

    /**
     * Creates the controller.
     *
     * @param projects creates, finds and changes projects
     * @param actors   tells who asks
     * @param snapshot runs each read in one snapshot
     * @param listing  lists the projects a person may read
     * @param people   names the people who acted in a project
     * @param events   tells the inbox that a person opened a project
     * @param clock    the clock
     * @param settings the people's settings, for the language a person chose
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectController(@NotNull final ProjectService projects,
                             @NotNull final CurrentActor actors,
                             @NotNull final ReadSnapshot snapshot,
                             @NotNull final ProjectListing listing,
                             @NotNull final ProjectPeople people,
                             @NotNull final ApplicationEventPublisher events,
                             @NotNull final Clock clock,
                             @NotNull final SettingsStore settings) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.listing = Objects.requireNonNull(listing, "listing");
        this.people = Objects.requireNonNull(people, "people");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Lists the projects the asker may read.
     *
     * @param limit  the most projects on the page
     * @param cursor where the page starts, as the previous page named it, or {@code null} for the first page
     * @return the page
     */
    @NotNull
    @Operation(summary = "Lists projects", description = "Returns a page of the projects the asker may read, ordered "
            + "by key: public projects for everybody, signed in or not, and private projects for their members. Each "
            + "carries its description and how many of its proposals are open or in review. While more follow, the "
            + "page names the cursor of the next page; the last page names none. Pages never repeat a project.")
    @ApiResponse(responseCode = "200", description = "The page.", content = @Content(schema = @Schema(
            implementation = ProjectPageView.class)))
    @ApiResponse(responseCode = "422", description = "The limit is out of range, or the cursor is not one a page "
            + "named.")
    @GetMapping("/projects")
    public ProjectPageView list(@Parameter(description = "The most projects on the page, 1 to "
                                        + ProjectListing.MAX_PAGE + ".", example = "50")
                                @RequestParam(name = "limit", defaultValue = "50") final int limit,
                                @Parameter(description = "Where the page starts: the cursor the previous page "
                                        + "named. Left out, the page starts at the first project.")
                                @RequestParam(name = "cursor", required = false) @Nullable final String cursor) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> ProjectPageView.of(this.listing.page(actor, cursor, limit),
                this.projects.mayCreateProject(actor)));
    }

    /**
     * Names people of a project: who acted in it, and its members to the readers who know them.
     *
     * @param key the project key
     * @param ids the people to name
     * @return the names found
     */
    @NotNull
    @Operation(summary = "Names people", description = "Returns username and display name of each person asked for "
            + "who acted in the project: its owner, deciders and everybody who wrote a proposal, a version, a "
            + "position, a topic, a post or a trail entry in it. Readers see those people in the project's entries "
            + "by identifier; this names them. The project's readers and members are named from the moment they "
            + "are added to every reader of a private project and to the people a public project names (owner, "
            + "deciders, members); to anybody else a member of a public project is named only once they acted. "
            + "Other people are left out, and no e-mail address is ever returned. Readers of a public project need "
            + "not be signed in.")
    @ApiResponse(responseCode = "200", description = "The names found.", content = @Content(schema = @Schema(
            implementation = PeopleView.class)))
    @ApiResponse(responseCode = "400", description = "An identifier is malformed.")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "More than " + ProjectPeople.MAX_LOOKUP + " people are asked "
            + "for.")
    @GetMapping("/projects/{key}/people")
    public PeopleView people(@Parameter(description = "The project key.", example = "xini")
                             @PathVariable("key") @NotNull final String key,
                             @Parameter(description = "The people to name; repeat the parameter for each, at most "
                                     + ProjectPeople.MAX_LOOKUP + ".")
                             @RequestParam(name = "id", required = false) @Nullable final List<UUID> ids) {
        final Set<UUID> wanted = new LinkedHashSet<>(ids == null ? List.of() : ids);
        wanted.remove(null);
        if (wanted.size() > ProjectPeople.MAX_LOOKUP) {
            throw ApiException.invalid("Ask for at most " + ProjectPeople.MAX_LOOKUP + " people at once");
        }
        final Actor actor = this.actor();
        return this.snapshot.read(() -> {
            final Project project = this.projects.require(actor, key, ProposalAction.READ);
            return new PeopleView(this.people.named(project.id(), wanted, knowsMembers(actor, project)).stream()
                    .map(PersonNameView::of).toList());
        });
    }

    /**
     * Suggests people to mention in a project.
     *
     * @param key   the project key
     * @param words the letters typed after the at sign
     * @param limit the most people to return
     * @return the people found
     */
    @NotNull
    @Operation(summary = "Suggests people to mention", description = "Returns the people of the project named to "
            + "the asker (as for naming people) whose username, or a word of whose display name, begins with the "
            + "letters given, for completing a mention while a post is written. People whose username begins with the "
            + "letters come first, then people who already acted in the project. Disabled accounts are left out, "
            + "since a mention of them notifies nobody; upper and lower case do not matter. No e-mail address is ever "
            + "returned. Readers of a public project need not be signed in.")
    @ApiResponse(responseCode = "200", description = "The people found.", content = @Content(schema = @Schema(
            implementation = PeopleView.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The limit is not 1 to " + ProjectPeople.MAX_SUGGESTIONS
            + ", or the letters are longer than " + ProjectPeople.MAX_PREFIX + " characters.")
    @GetMapping("/projects/{key}/people/suggestions")
    public PeopleView suggestPeople(@Parameter(description = "The project key.", example = "xini")
                                    @PathVariable("key") @NotNull final String key,
                                    @Parameter(description = "The letters typed after the at sign; empty for anybody.",
                                            example = "ad")
                                    @RequestParam(name = "q", defaultValue = "") @NotNull final String words,
                                    @Parameter(description = "The most people to return, 1 to "
                                            + ProjectPeople.MAX_SUGGESTIONS + ".", example = "8")
                                    @RequestParam(name = "limit", defaultValue = "8") final int limit) {
        if (limit < 1 || limit > ProjectPeople.MAX_SUGGESTIONS) {
            throw ApiException.invalid("The limit is 1 to " + ProjectPeople.MAX_SUGGESTIONS);
        }
        if (words.length() > ProjectPeople.MAX_PREFIX) {
            throw ApiException.invalid("At most " + ProjectPeople.MAX_PREFIX + " characters");
        }
        final Actor actor = this.actor();
        return this.snapshot.read(() -> {
            final Project project = this.projects.require(actor, key, ProposalAction.READ);
            return new PeopleView(this.people.suggest(project.id(), words.strip(), limit,
                    knowsMembers(actor, project)).stream()
                    .map(PersonNameView::of).toList());
        });
    }

    /**
     * Lists the template presets.
     *
     * @param language the language to write them in, or {@code null} for the creator's language
     * @return the presets
     */
    @NotNull
    @Operation(summary = "Lists the template presets", description = "Returns the ready templates a project can "
            + "start from: simple (draft, review, decision), reviewed (with a revision state, a minimum review "
            + "period and a blocking objection rule) and staged (maturity stages 0 to 4). The texts of each "
            + "definition (its name, the states' names and descriptions, the fields' and sections' names and help "
            + "texts) are written in English or German; keys, steps and guards are the same in both. Without a "
            + "language the definitions are the ones creating a project would give the asker: in the request's "
            + "Accept-Language (the browser's screen language), else in the language the signed-in person chose "
            + "for mail, else in English; through an agent token in the language its person chose, else in English.")
    @ApiResponse(responseCode = "200", description = "The presets.", content = @Content(array = @ArraySchema(
            schema = @Schema(implementation = PresetView.class))))
    @GetMapping("/presets")
    public List<PresetView> presets(@Parameter(description = "The language to write the texts in, as a language "
                                            + "tag such as de or en-US; a language without texts gives English. Left "
                                            + "out, the language a new project of the asker would get.", example = "de")
                                    @RequestParam(name = "language", required = false)
                                    @Nullable final String language) {
        final Locale chosen = language == null || language.isBlank() ? this.creatorLanguage(this.actor())
                : Preset.language(Locale.forLanguageTag(language.strip()));
        return Arrays.stream(Preset.values()).map(preset -> new PresetView(preset, preset.definition(chosen)))
                .toList();
    }

    /**
     * Creates a project.
     *
     * @param body the project
     * @return the project
     */
    @NotNull
    @Operation(summary = "Creates a project", description = "Creates a project with its first template version, "
            + "from a preset or a complete definition. The person who creates it becomes its owner. A preset is "
            + "written in the language the creator sees: the request's Accept-Language (the browser's screen "
            + "language), else the language the person chose for mail, else English; through an agent token the "
            + "language its person chose, else English (the presets speak English and German). From then on the texts "
            + "belong to the project and change like any other part of its template.")
    @ApiResponse(responseCode = "201", description = "The project.", content = @Content(schema = @Schema(
            implementation = ProjectView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The person may not create projects.")
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "409", description = "The key is taken (project-key-taken).")
    @ApiResponse(responseCode = "422", description = "A setting or the description is invalid, neither or both of "
            + "preset and template are given, or the template breaks the rules (template-invalid, with problems).")
    @PostMapping(path = "/projects", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectView create(@RequestBody @NotNull final NewProjectBody body) {
        Required.in().value("key", body.key()).value("name", body.name()).value("visibility", body.visibility())
                .value("numberPrefix", body.numberPrefix()).elements("deciders", body.deciders()).check();
        if ((body.preset() == null) == (body.template() == null)) {
            throw ApiException.invalid("Give exactly one of preset and template");
        }
        final TemplateDefinition template = body.preset() != null
                ? body.preset().definition(this.creatorLanguage(this.actor()))
                : definition(Objects.requireNonNull(body.template()));
        final Project project = this.projects.create(this.actor(), new NewProject(Objects.requireNonNull(body.key()),
                Objects.requireNonNull(body.name()), Objects.requireNonNull(body.visibility()),
                Objects.requireNonNull(body.numberPrefix()), body.numberWidth(), new LinkedHashSet<>(
                body.deciders() == null ? List.of() : body.deciders()), template, body.description()));
        return ProjectView.of(project, null, this.projects.allows(this.actor(), ProposalAction.CREATE_PROPOSAL,
                project));
    }

    /**
     * Reads a project. A person who opens it in the browser has seen the news of being added to it.
     *
     * @param key the project key
     * @return the project
     */
    @NotNull
    @Operation(summary = "Reads a project", description = "Returns a project's settings, owner, deciders and current "
            + "template version.")
    @ApiResponse(responseCode = "200", description = "The project.", content = @Content(schema = @Schema(
            implementation = ProjectView.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @GetMapping("/projects/{key}")
    public ProjectView read(@Parameter(description = "The project key.", example = "xini")
                            @PathVariable("key") @NotNull final String key) {
        final Actor actor = this.actor();
        final Instant at = this.clock.instant();
        final Project[] read = new Project[1];
        final ProjectView view = this.snapshot.read(() -> {
            final Project project = this.projects.require(actor, key, ProposalAction.READ);
            read[0] = project;
            return ProjectView.of(project, this.projects.lastDeciderChange(project), this.projects.allows(actor,
                    ProposalAction.CREATE_PROPOSAL, project));
        });
        if (actor != null && actor.kind() == ActorKind.PERSON) {
            this.events.publishEvent(new ProjectOpened(read[0].id(), actor.person(), at));
        }
        return view;
    }

    /**
     * Reads the current template.
     *
     * @param key the project key
     * @return the template
     */
    @NotNull
    @Operation(summary = "Reads the current template", description = "Returns the project's current template "
            + "version with its number; a template update names that number.")
    @ApiResponse(responseCode = "200", description = "The template.", content = @Content(schema = @Schema(
            implementation = TemplateView.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @GetMapping("/projects/{key}/template")
    public TemplateView template(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> {
            final Project project = this.projects.require(actor, key, ProposalAction.READ);
            return new TemplateView(project.templateVersion(), this.projects.template(project,
                    project.templateVersion()), this.projects.templateAuthor(project, project.templateVersion()));
        });
    }

    /**
     * Reads a template version.
     *
     * @param key     the project key
     * @param version the version
     * @return the template version
     */
    @NotNull
    @Operation(summary = "Reads a template version", description = "Returns an earlier or the current template "
            + "version; every version stays readable, so old proposal versions can be shown as they were written.")
    @ApiResponse(responseCode = "200", description = "The template version.", content = @Content(schema = @Schema(
            implementation = TemplateView.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project or version, or the asker may not "
            + "read the project.")
    @GetMapping("/projects/{key}/template/versions/{version}")
    public TemplateView templateVersion(@Parameter(description = "The project key.", example = "xini")
                                        @PathVariable("key") @NotNull final String key,
                                        @Parameter(description = "The version number.", example = "1")
                                        @PathVariable("version") final int version) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> {
            final Project project = this.projects.require(actor, key, ProposalAction.READ);
            return new TemplateView(version, this.projects.template(project, version),
                    this.projects.templateAuthor(project, version));
        });
    }

    /**
     * Publishes a new template version.
     *
     * @param key  the project key
     * @param body the new version
     * @return the new current template
     */
    @NotNull
    @Operation(summary = "Publishes a new template version", description = "Makes a new template version current. "
            + "Only the owner may. Every section, field and group that disappears must be renamed or retired in "
            + "changes: renamed parts carry their text over, retired parts keep it as retired text that stays "
            + "readable. A renamed state moves its proposals along, with a trail entry each. A state that "
            + "disappears without a rename must hold no proposals. Drafts move to the new version the next time "
            + "they are read; published versions stay as they were written.")
    @ApiResponse(responseCode = "200", description = "The new current template.", content = @Content(schema =
            @Schema(implementation = TemplateView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is not the project's owner.")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "409", description = "Another version came first (version-conflict, with "
            + "currentVersion), or a state that disappears still holds proposals (state-in-use, with states).")
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "422", description = "The definition or the step from the current version breaks "
            + "the rules (template-invalid, with problems and, at the same index, their codes as rules), or a "
            + "field's new type or choices refuse values in drafts and no retire-invalid-values change names it "
            + "(values-invalidated, with fields and proposals).")
    @ApiResponse(responseCode = "428", description = "The base version is missing.")
    @PutMapping(path = "/projects/{key}/template", consumes = MediaType.APPLICATION_JSON_VALUE)
    public TemplateView publishTemplate(@Parameter(description = "The project key.", example = "xini")
                                        @PathVariable("key") @NotNull final String key,
                                        @RequestBody @NotNull final TemplateUpdateBody body) {
        if (body.baseVersion() == null) {
            throw ApiException.preconditionRequired("Name the template version you are replacing in baseVersion");
        }
        Required.in().value("definition", body.definition()).elements("changes", body.changes()).check();
        final TemplateDefinition next = definition(body.definition());
        final Project project = this.projects.publishTemplate(this.actor(), key, body.baseVersion(), next,
                body.changes() == null ? List.of() : body.changes());
        return new TemplateView(project.templateVersion(), next,
                this.projects.templateAuthor(project, project.templateVersion()));
    }

    /**
     * Replaces the deciders.
     *
     * @param key  the project key
     * @param body the deciders
     * @return the project
     */
    @NotNull
    @Operation(summary = "Replaces the deciders", description = "Sets the complete list of people who decide on the "
            + "project's proposals. Only the owner may.")
    @ApiResponse(responseCode = "200", description = "The project.", content = @Content(schema = @Schema(
            implementation = ProjectView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is not the project's owner.")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "422", description = "The list has more than 50 people.")
    @PutMapping(path = "/projects/{key}/deciders", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProjectView setDeciders(@Parameter(description = "The project key.", example = "xini")
                                   @PathVariable("key") @NotNull final String key,
                                   @RequestBody @NotNull final DecidersBody body) {
        Required.in().value("deciders", body.deciders()).elements("deciders", body.deciders()).check();
        final LinkedHashSet<PersonId> deciders = new LinkedHashSet<>(body.deciders());
        final Actor actor = this.actor();
        final Project project = this.projects.setDeciders(actor, key, deciders);
        return ProjectView.of(project, this.projects.lastDeciderChange(project), this.projects.allows(actor,
                ProposalAction.CREATE_PROPOSAL, project));
    }

    /**
     * Returns whether a reader knows a project's members by name: every reader of a private project does, since only
     * the people it names read it; of a public project only the people it names, who work in it together.
     *
     * @param actor   the reader, or {@code null} for nobody signed in
     * @param project the project, which the reader may read
     * @return {@code true} if the project's members are named to the reader
     */
    private static boolean knowsMembers(@Nullable final Actor actor, @NotNull final Project project) {
        return project.visibility() == Visibility.PRIVATE || (actor != null && project.names(actor.person()));
    }

    /**
     * Returns who asks.
     *
     * @return the actor, or {@code null} if nobody is signed in
     */
    @Nullable
    private Actor actor() {
        return this.actors.current().orElse(null);
    }

    /**
     * Returns the language a preset is written in for a person who creates a project: the language the person sees.
     * In a browser that is the language of its screens, which the web application sends as {@code Accept-Language};
     * a request without a language the presets speak falls back to the language the person chose for mail, then to
     * English. An agent has no screens: it writes in the language its token's person chose, else in English, whatever
     * its client sends. The answer is always one of {@link Preset#LANGUAGES}.
     *
     * @param actor who asks, or {@code null} if nobody is signed in
     * @return the language
     */
    @NotNull
    private Locale creatorLanguage(@Nullable final Actor actor) {
        if (actor != null && actor.kind() == ActorKind.AGENT) {
            return Preset.language(this.settings.languageOf(actor.person(), Locale.ENGLISH));
        }
        final Locale screen = requestLanguage();
        if (screen != null) {
            return screen;
        }
        return actor == null ? Locale.ENGLISH : Preset.language(this.settings.languageOf(actor.person(),
                Locale.ENGLISH));
    }

    /**
     * Returns the language the current request asks for in its {@code Accept-Language} header. The header is read
     * itself rather than through the request's locale, which falls back to the server's default locale and would
     * make the answer depend on the machine.
     *
     * @return the first language of the header the presets speak, or {@code null} for a request without a header,
     *         with a malformed one or with none of those languages
     */
    @Nullable
    private static Locale requestLanguage() {
        if (RequestContextHolder.getRequestAttributes() instanceof final ServletRequestAttributes attributes) {
            final String header = attributes.getRequest().getHeader(HttpHeaders.ACCEPT_LANGUAGE);
            if (header != null && !header.isBlank()) {
                try {
                    final Locale found = Locale.lookup(Locale.LanguageRange.parse(header), Preset.LANGUAGES);
                    return found == null ? null : Preset.language(found);
                } catch (final IllegalArgumentException malformed) {
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * Reads a template definition from a request.
     *
     * @param json the definition
     * @return the definition
     * @throws ApiException {@code 422} with {@link ProblemType#TEMPLATE_INVALID} if it is no definition
     */
    @NotNull
    private static TemplateDefinition definition(@NotNull final JsonNode json) {
        try {
            return TemplateCodec.read(json.toString(), TemplateCodec.FORMAT.current());
        } catch (final JacksonException | IllegalArgumentException | NullPointerException exception) {
            throw ApiException.invalid(ProblemType.TEMPLATE_INVALID, "The template is no valid definition: "
                    + Objects.requireNonNullElse(exception.getMessage(), exception.getClass().getSimpleName()))
                    .with("problems", List.of(Objects.requireNonNullElse(exception.getMessage(), "unreadable")));
        }
    }
}
