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

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.PageLinks;
import de.splatgames.aether.proposals.server.project.DeciderChange;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.listing.ListedProject;
import de.splatgames.aether.proposals.server.project.listing.ProjectPage;
import de.splatgames.aether.proposals.server.project.people.PersonName;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The request and response bodies of the project API.
 *
 * <p>The class only groups the records; every record is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProjectBodies {

    /**
     * Not to be created: the class only groups records.
     */
    private ProjectBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A new project.
     *
     * @param key          the key in addresses
     * @param name         the name readers see
     * @param visibility   who can read the project
     * @param numberPrefix what proposal numbers start with
     * @param numberWidth  how many digits numbers show at least
     * @param deciders     the people who decide; absent or empty makes the creator the only decider
     * @param preset       the preset to start from; exactly one of {@code preset} and {@code template} is given
     * @param template     a complete template definition to start from
     * @param description  what the project is about, in one or two sentences; may be absent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewProject", description = "A new project. Give exactly one of preset and template.")
    public record NewProjectBody(
            @Schema(description = "The key in addresses: 2 to 40 lower-case letters, digits and hyphens, starting with "
                    + "a letter. It never changes.", example = "xini", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String key,
            @Schema(description = "The name readers see, 1 to 120 characters.", example = "XINI",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String name,
            @Schema(description = "Who can read the project: everybody (public) or its owner and deciders "
                    + "(private).", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Visibility visibility,
            @Schema(description = "What proposal numbers start with: an upper-case letter and up to 9 more "
                    + "upper-case letters or digits.", example = "XIP", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String numberPrefix,
            @Schema(description = "How many digits a proposal number shows at least, 1 to 8.", example = "4",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            int numberWidth,
            @Schema(description = "The people who decide on proposals, at most 50. Absent or empty: the "
                    + "creator becomes the only decider.")
            @Nullable List<PersonId> deciders,
            @Schema(description = "The preset to start from.")
            @Nullable Preset preset,
            @Schema(description = "A complete template definition to start from.",
                    implementation = TemplateDefinition.class)
            @Nullable JsonNode template,
            @Schema(description = "What the project is about, up to 500 characters; the project list shows it.",
                    example = "Proposals for the XINI configuration format.")
            @Nullable String description) {
    }

    /**
     * A project as readers see it.
     *
     * @param key             the key
     * @param name            the name
     * @param visibility      who can read it
     * @param numberPrefix    what numbers start with
     * @param numberWidth     how many digits numbers show
     * @param owner           who owns it
     * @param deciders        who decides
     * @param templateVersion   the current template version
     * @param createdAt         when it was created
     * @param createdBy         who created it, and whether an agent did it for them; {@code null} when not known
     * @param lastDeciderChange the newest change of the deciders, or {@code null} if they never changed
     * @param mayCreateProposal whether the asker may start a proposal in it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Project", description = "A project: a place for proposals with one current template.")
    public record ProjectView(
            @Schema(description = "The key in addresses.", example = "xini") @NotNull String key,
            @Schema(description = "The name readers see.", example = "XINI") @NotNull String name,
            @Schema(description = "Who can read the project.") @NotNull Visibility visibility,
            @Schema(description = "What proposal numbers start with.", example = "XIP") @NotNull String numberPrefix,
            @Schema(description = "How many digits a number shows at least.", example = "4") int numberWidth,
            @Schema(description = "Who owns the project: changes its template and deciders, and may make every "
                    + "state change the template gives the owner.") @NotNull PersonId owner,
            @Schema(description = "Who decides on proposals.") @NotNull List<PersonId> deciders,
            @Schema(description = "The current template version, from 1.", example = "1") int templateVersion,
            @Schema(description = "When the project was created.") @NotNull Instant createdAt,
            @Schema(description = "Who created the project, and whether an agent did it for them; null when not "
                    + "known.") @Nullable Actor createdBy,
            @Schema(description = "The newest change of the deciders: when, by whom and the deciders it left; null "
                    + "if they never changed since the project was created.") @Nullable DeciderChange
            lastDeciderChange,
            @Schema(description = "Whether the asker may start a proposal in the project, so that a client offers "
                    + "the step only to those who may take it.") boolean mayCreateProposal) {

        /**
         * Builds the view of a project.
         *
         * @param project           the project
         * @param lastDeciderChange the newest change of its deciders, or {@code null}
         * @param mayCreateProposal whether the asker may start a proposal in it
         * @return the view
         */
        @NotNull
        public static ProjectView of(@NotNull final Project project, @Nullable final DeciderChange lastDeciderChange,
                                     final boolean mayCreateProposal) {
            return new ProjectView(project.key(), project.name(), project.visibility(), project.numberPrefix(),
                    project.numberWidth(), project.owner(), List.copyOf(project.deciders()),
                    project.templateVersion(), project.createdAt(), project.creator(), lastDeciderChange,
                    mayCreateProposal);
        }
    }

    /**
     * A template version.
     *
     * @param version     the version number
     * @param definition  the definition
     * @param publishedBy who published it, and whether an agent did it for them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TemplateVersion", description = "A version of a project's template.")
    public record TemplateView(
            @Schema(description = "The version number, from 1.", example = "2") int version,
            @Schema(description = "The definition.") @NotNull TemplateDefinition definition,
            @Schema(description = "Who published it, and whether an agent did it for them.") @Nullable
            Actor publishedBy) {
    }

    /**
     * A new template version.
     *
     * @param baseVersion the current version the new one replaces, as the client saw it
     * @param definition  the new definition
     * @param changes     how it follows from the current one; may be absent when nothing disappears
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TemplateUpdate", description = "A new template version. Every section, field and group that the "
            + "current version has and the new one does not must be renamed or retired in changes, so no proposal "
            + "text is ever lost; a state that disappears without a rename must hold no proposals. A field kept under "
            + "its key whose new type or choices refuse values in drafts needs a retire-invalid-values change, which "
            + "moves exactly those values to the proposals' retired part.")
    public record TemplateUpdateBody(
            @Schema(description = "The current version as the client saw it; the update is refused if another "
                    + "version came first.", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Integer baseVersion,
            @Schema(description = "The new definition.", implementation = TemplateDefinition.class,
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable JsonNode definition,
            @Schema(description = "Renames, retirements and retire-invalid-values changes from the current version to "
                    + "the new one.")
            @Nullable List<TemplateChange> changes) {
    }

    /**
     * New deciders.
     *
     * @param deciders the deciders
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "DecidersUpdate", description = "The complete new list of deciders.")
    public record DecidersBody(
            @Schema(description = "The people who decide, at most 50.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable List<PersonId> deciders) {
    }

    /**
     * A template preset.
     *
     * @param preset     the preset
     * @param definition its definition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "TemplatePreset", description = "A ready template to start a project from.")
    public record PresetView(
            @Schema(description = "The preset's name.") @NotNull Preset preset,
            @Schema(description = "Its definition.") @NotNull TemplateDefinition definition) {
    }

    /**
     * A project in the list of projects.
     *
     * @param key           the key
     * @param name          the name
     * @param description   what it is about, or {@code null}
     * @param visibility    who can read it
     * @param openProposals how many proposals are still undecided
     * @param inReview      how many proposals are in review
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ListedProject", description = "A project as the list of projects shows it.")
    public record ListedProjectView(
            @Schema(description = "The key in addresses.", example = "xini") @NotNull String key,
            @Schema(description = "The name readers see.", example = "XINI") @NotNull String name,
            @Schema(description = "What the project is about; null if it has no description.",
                    example = "Proposals for the XINI configuration format.")
            @Nullable String description,
            @Schema(description = "Who can read the project.") @NotNull Visibility visibility,
            @Schema(description = "How many proposals are still undecided: not accepted, delivered or closed, drafts "
                    + "included.",
                    example = "7")
            int openProposals,
            @Schema(description = "How many proposals are in a review state.", example = "2") int inReview) {

        /**
         * Shows a listed project.
         *
         * @param project the project
         * @return the view
         */
        @NotNull
        public static ListedProjectView of(@NotNull final ListedProject project) {
            return new ListedProjectView(project.key(), project.name(), project.description(), project.visibility(),
                    project.openProposals(), project.inReview());
        }
    }

    /**
     * One page of the list of projects.
     *
     * @param items            the projects
     * @param nextCursor       the next page's cursor, or {@code null} on the last page
     * @param next             the next page's link, or {@code null} on the last page
     * @param mayCreateProject whether the asker may start a project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectPage", description = "One page of the projects the asker may read, ordered by key.")
    public record ProjectPageView(
            @Schema(description = "The projects on this page.") @NotNull List<ListedProjectView> items,
            @Schema(description = "The cursor of the next page; null on the last page.", example = "xini")
            @Nullable String nextCursor,
            @Schema(description = "The link of the next page; null on the last page.",
                    example = "/api/v1/projects?limit=50&cursor=xini") @Nullable String next,
            @Schema(description = "Whether the asker may start a project: exactly when creating one would be "
                    + "accepted. Clients offer the step only then.") boolean mayCreateProject) {

        /**
         * Shows a page of the request being served.
         *
         * @param page             the page
         * @param mayCreateProject whether the asker may start a project
         * @return the view
         */
        @NotNull
        public static ProjectPageView of(@NotNull final ProjectPage page, final boolean mayCreateProject) {
            return new ProjectPageView(page.projects().stream().map(ListedProjectView::of).toList(), page.next(),
                    PageLinks.next(page.next()), mayCreateProject);
        }
    }

    /**
     * A person's name.
     *
     * @param id          the identifier
     * @param username    the username
     * @param displayName the display name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PersonName", description = "How a person who acted in the project is named. Whether an agent "
            + "acted for them is told by each entry, not here.")
    public record PersonNameView(
            @Schema(description = "The person's identifier, as entries name it.") @NotNull UUID id,
            @Schema(description = "The username, unique on the server.", example = "erik") @NotNull String username,
            @Schema(description = "The name the person chose to be shown by.", example = "Erik")
            @NotNull String displayName) {

        /**
         * Shows a name.
         *
         * @param name the name
         * @return the view
         */
        @NotNull
        public static PersonNameView of(@NotNull final PersonName name) {
            return new PersonNameView(name.id(), name.username(), name.displayName());
        }
    }

    /**
     * The names a lookup found.
     *
     * @param people the names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PeopleLookup", description = "The names of the people asked for who acted in the project.")
    public record PeopleView(
            @Schema(description = "The names, ordered by identifier; people who never acted in the project are left "
                    + "out.") @NotNull List<PersonNameView> people) {
    }
}
