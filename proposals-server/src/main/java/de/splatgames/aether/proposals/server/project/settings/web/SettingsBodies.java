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

package de.splatgames.aether.proposals.server.project.settings.web;

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.MemberRole;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.settings.MemberDirectory.Listing;
import de.splatgames.aether.proposals.server.project.settings.ProjectSettingsService.Member;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of a project's settings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SettingsBodies {

    /**
     * Not instantiable: only a holder of records.
     */
    private SettingsBodies() {
        throw new UnsupportedOperationException("A holder of records");
    }

    /**
     * A project's settings as its owner changes them.
     *
     * @param key             the key
     * @param name            the name
     * @param description     the description, or {@code null}
     * @param visibility      who can read it
     * @param numberPrefix    what numbers start with
     * @param numberWidth     how many digits numbers show
     * @param archived        whether it is archived
     * @param owner           who owns it
     * @param deciders        who decides
     * @param templateVersion the current template version
     * @param nextNumber      the number the next proposal gets
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectSettings", description = "A project's settings as its owner changes them.")
    public record SettingsView(
            @Schema(description = "The key in addresses; it never changes.", example = "xini") @NotNull String key,
            @Schema(description = "The name readers see.", example = "XINI") @NotNull String name,
            @Schema(description = "What the project is about, or null.") @Nullable String description,
            @Schema(description = "Who can read the project.") @NotNull Visibility visibility,
            @Schema(description = "What proposal numbers start with.", example = "XIP") @NotNull String numberPrefix,
            @Schema(description = "How many digits a number shows at least.", example = "4") int numberWidth,
            @Schema(description = "Whether the project is archived: readable, and read only for everyone.")
            boolean archived,
            @Schema(description = "Who owns the project.") @NotNull PersonId owner,
            @Schema(description = "Who decides on proposals.") @NotNull List<PersonId> deciders,
            @Schema(description = "The current template version, from 1.", example = "3") int templateVersion,
            @Schema(description = "The number the next proposal gets, from 1; shown with the prefix and width.",
                    example = "44") int nextNumber) {

        /**
         * Builds the view of a project.
         *
         * @param project     the project
         * @param description its description, or {@code null}
         * @param nextNumber  the number the next proposal gets
         * @return the view
         */
        @NotNull
        public static SettingsView of(@NotNull final Project project, @Nullable final String description,
                                      final int nextNumber) {
            return new SettingsView(project.key(), project.name(), description, project.visibility(),
                    project.numberPrefix(), project.numberWidth(), project.archived(), project.owner(),
                    List.copyOf(project.deciders()), project.templateVersion(), nextNumber);
        }
    }

    /**
     * A change of the settings; every value left out stays as it is.
     *
     * @param name         the new name, or {@code null}
     * @param description  the new description, an empty text to remove it, or {@code null}
     * @param visibility   the new visibility, or {@code null}
     * @param numberPrefix the new number prefix, or {@code null}
     * @param numberWidth  the new number width, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectSettingsChange", description = "A change of a project's settings; every value left out "
            + "stays as it is.")
    public record SettingsChangeBody(
            @Schema(description = "The new name, 1 to 120 characters.", example = "XINI") @Nullable String name,
            @Schema(description = "The new description, at most 500 characters; an empty text removes it.")
            @Nullable String description,
            @Schema(description = "The new visibility. Making a project private hides it from everyone it does not "
                    + "name.") @Nullable Visibility visibility,
            @Schema(description = "The new number prefix: an upper-case letter, then up to 9 upper-case letters or "
                    + "digits. Every proposal shows its number with it.", example = "XIP") @Nullable
            String numberPrefix,
            @Schema(description = "The new number width, 1 to 8 digits.", example = "4") @Nullable
            Integer numberWidth) {
    }

    /**
     * Whether a project is to be archived.
     *
     * @param archived {@code true} to archive, {@code false} to take it out of the archive
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectArchive", description = "Whether a project is archived.")
    public record ArchiveBody(
            @Schema(description = "True to archive the project, false to take it out of the archive.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Boolean archived) {
    }

    /**
     * A member of a project.
     *
     * @param person      the person
     * @param username    the username, or {@code null} if the account is gone
     * @param displayName the display name, or {@code null} if the account is gone
     * @param role        the role
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectMember", description = "A member of a project.")
    public record MemberView(
            @Schema(description = "The person.") @NotNull PersonId person,
            @Schema(description = "The username; missing if the account is gone.", example = "ada") @Nullable
            String username,
            @Schema(description = "The display name; missing if the account is gone.", example = "Ada Lovelace")
            @Nullable String displayName,
            @Schema(description = "reader: reads a private project; member: also writes, takes positions and "
                    + "posts there.") @NotNull MemberRole role) {

        /**
         * Shows a member.
         *
         * @param member the member
         * @return the view
         * @throws NullPointerException if {@code member} is {@code null}
         */
        @NotNull
        public static MemberView of(@NotNull final Member member) {
            return new MemberView(member.person(), member.username(), member.displayName(), member.role());
        }
    }

    /**
     * The members of a project.
     *
     * @param members the members, in the order they were added
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectMembers", description = "The members of a project, in the order they were added.")
    public record MembersView(@Schema(description = "The members.") @NotNull List<MemberView> members) {

        /**
         * Shows members.
         *
         * @param members the members
         * @return the view
         * @throws NullPointerException if {@code members} is {@code null}
         */
        @NotNull
        public static MembersView of(@NotNull final List<Member> members) {
            return new MembersView(members.stream().map(MemberView::of).toList());
        }
    }

    /**
     * A person the owner looked up by username or e-mail address.
     *
     * @param person      the person
     * @param username    the username
     * @param displayName the display name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FoundPerson", description = "A person found by username or e-mail address; the address is never "
            + "returned.")
    public record FoundPersonView(
            @Schema(description = "The person.") @NotNull PersonId person,
            @Schema(description = "The username.", example = "ada") @NotNull String username,
            @Schema(description = "The display name.", example = "Ada Lovelace") @NotNull String displayName) {

        /**
         * Shows a listing.
         *
         * @param listing the listing
         * @return the view
         * @throws NullPointerException if {@code listing} is {@code null}
         */
        @NotNull
        public static FoundPersonView of(@NotNull final Listing listing) {
            return new FoundPersonView(listing.person(), listing.username(), listing.displayName());
        }
    }

    /**
     * A person to add as a member.
     *
     * @param login the username, or the e-mail address
     * @param role  the role
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewProjectMember", description = "A person to add to a project, by username or e-mail address.")
    public record NewMemberBody(
            @Schema(description = "The person's username, or their e-mail address.", example = "ada",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String login,
            @Schema(description = "The role.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable MemberRole role) {
    }

    /**
     * A member's new role.
     *
     * @param role the role
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ProjectMemberRole", description = "A member's new role.")
    public record RoleBody(
            @Schema(description = "The role.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable MemberRole role) {
    }
}
