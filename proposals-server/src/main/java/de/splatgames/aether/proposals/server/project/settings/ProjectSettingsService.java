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

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.platform.web.RuleBreach;
import de.splatgames.aether.proposals.server.project.MemberRole;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import de.splatgames.aether.proposals.server.project.ProjectService;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.settings.MemberDirectory.Listing;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Changes a project after it was created: the settings readers see, the archive, deleting it, and its members.
 *
 * <p>Every change runs in one transaction with the project row locked and checks the owner again under the lock, so
 * two changes never interleave and a change never acts on a project that was deleted in between.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProjectSettingsService {

    /**
     * The most members a project has.
     */
    public static final int MEMBERS = 500;

    /**
     * Finds projects and checks permissions.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Stores projects.
     */
    @NotNull
    private final ProjectRepository rows;

    /**
     * Finds the people owners add as members.
     */
    @NotNull
    private final MemberDirectory directory;

    /**
     * Runs the writes in transactions.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Tells the rest of the application about new members, as {@link MemberAdded}.
     */
    @NotNull
    private final ApplicationEventPublisher published;

    /**
     * Creates the service; Spring calls it, with the application's clock if one is defined and the system clock in
     * UTC otherwise.
     *
     * @param projects     finds projects and checks permissions
     * @param rows         stores projects
     * @param directory    finds the people owners add as members
     * @param transactions runs the writes in transactions
     * @param clock        the application's clock, if any
     * @param published    tells the rest of the application about new members
     */
    @Autowired
    public ProjectSettingsService(@NotNull final ProjectService projects,
                                  @NotNull final ProjectRepository rows,
                                  @NotNull final MemberDirectory directory,
                                  @NotNull final TransactionTemplate transactions,
                                  @NotNull final ObjectProvider<Clock> clock,
                                  @NotNull final ApplicationEventPublisher published) {
        this(projects, rows, directory, transactions, clock.getIfAvailable(Clock::systemUTC), published);
    }

    /**
     * Creates the service with a given clock.
     *
     * @param projects     finds projects and checks permissions
     * @param rows         stores projects
     * @param directory    finds the people owners add as members
     * @param transactions runs the writes in transactions
     * @param clock        tells the time
     * @param published    tells the rest of the application about new members, inside the transaction that adds
     *                     them
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectSettingsService(@NotNull final ProjectService projects,
                                  @NotNull final ProjectRepository rows,
                                  @NotNull final MemberDirectory directory,
                                  @NotNull final TransactionTemplate transactions,
                                  @NotNull final Clock clock,
                                  @NotNull final ApplicationEventPublisher published) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.directory = Objects.requireNonNull(directory, "directory");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.published = Objects.requireNonNull(published, "published");
    }

    /**
     * Returns the description of a project.
     *
     * @param project the project
     * @return the description, or {@code null} if it has none
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @Nullable
    public String description(@NotNull final Project project) {
        return this.rows.descriptions(List.of(Objects.requireNonNull(project, "project").id())).get(project.id());
    }

    /**
     * Returns the number the next proposal of a project gets, as the settings preview its numbering with it.
     *
     * @param project the project
     * @return the next number, from 1
     * @throws NullPointerException if {@code project} is {@code null}
     */
    public int nextNumber(@NotNull final Project project) {
        return this.rows.nextNumber(Objects.requireNonNull(project, "project").id());
    }

    /**
     * Changes the settings readers see. A new number prefix or width changes how every proposal's number is shown;
     * the numbers themselves stay.
     *
     * @param actor  who asks, or {@code null} if nobody is signed in
     * @param key    the project key
     * @param change the values to change
     * @return the project as changed
     * @throws NullPointerException if {@code key} or {@code change} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} (also for anyone but the owner), {@code 422}
     *                              with {@code problems} for invalid values
     */
    @NotNull
    public Project change(@Nullable final Actor actor, @NotNull final String key,
                          @NotNull final SettingsChange change) {
        Objects.requireNonNull(change, "change");
        return this.locked(actor, key, project -> {
            final String name = change.name() == null ? project.name() : change.name().strip();
            final String description;
            if (change.description() == null) {
                description = this.description(project);
            } else {
                description = change.description().isBlank() ? null : change.description().strip();
            }
            final String prefix = Objects.requireNonNullElse(change.numberPrefix(), project.numberPrefix());
            final int width = Objects.requireNonNullElse(change.numberWidth(), project.numberWidth());
            final List<RuleBreach> problems = ProjectService.settingsProblems(name, description, prefix, width);
            if (!problems.isEmpty()) {
                throw RuleBreach.refusal(ApiException.invalid(RuleBreach.joined(problems)), problems);
            }
            this.rows.changeSettings(project.id(), name, description,
                    Objects.requireNonNullElse(change.visibility(), project.visibility()), prefix, width);
            return this.reread(key);
        });
    }

    /**
     * Archives a project or takes it out of the archive. An archived project stays readable; nobody writes, takes
     * positions, changes states or posts in it. Doing what is already done changes nothing.
     *
     * @param actor    who asks, or {@code null} if nobody is signed in
     * @param key      the project key
     * @param archived whether the project is to be archived
     * @return the project as changed
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} (also for anyone but the owner)
     */
    @NotNull
    public Project archive(@Nullable final Actor actor, @NotNull final String key, final boolean archived) {
        return this.locked(actor, key, project -> {
            if (project.archived() != archived) {
                this.rows.archive(project.id(), archived ? this.clock.instant() : null);
            }
            return this.reread(key);
        });
    }

    /**
     * Deletes a project: it disappears for everyone, its address answers 404 and its key stays taken. Its proposals,
     * versions and trail are kept in the database, never erased.
     *
     * @param actor   who asks, or {@code null} if nobody is signed in
     * @param key     the project key
     * @param confirm the key once more, typed by the owner
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} (also for anyone but the owner), {@code 422}
     *                              with {@link ProblemType#CONFIRMATION_MISMATCH} if {@code confirm} is not the key
     */
    public void delete(@Nullable final Actor actor, @NotNull final String key, @Nullable final String confirm) {
        this.locked(actor, key, project -> {
            if (!project.key().equals(confirm == null ? null : confirm.strip())) {
                throw ApiException.invalid(ProblemType.CONFIRMATION_MISMATCH, "Type the project key "
                        + project.key() + " to confirm that the project is deleted");
            }
            this.rows.delete(project.id(), this.clock.instant());
            return project;
        });
    }

    /**
     * Returns the members of a project; only its owner reads them.
     *
     * @param actor who asks, or {@code null} if nobody is signed in
     * @param key   the project key
     * @return the members with their roles, in the order they were added
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} (also for anyone but the owner)
     */
    @NotNull
    @Unmodifiable
    public List<Member> members(@Nullable final Actor actor, @NotNull final String key) {
        final Map<PersonId, MemberRole> members = this.projects.require(actor, key, ProposalAction.CONFIGURE)
                .members();
        final Map<PersonId, Listing> names = this.directory.names(members.keySet());
        return members.entrySet().stream().map(entry -> {
            final Listing listing = names.get(entry.getKey());
            return new Member(entry.getKey(), listing == null ? null : listing.username(),
                    listing == null ? null : listing.displayName(), entry.getValue());
        }).toList();
    }

    /**
     * Finds the active account a username or an e-mail address names, for the owner who adds a member or a decider.
     *
     * @param actor who asks, or {@code null} if nobody is signed in
     * @param key   the project key
     * @param login the username or e-mail address
     * @return the person
     * @throws NullPointerException if {@code key} or {@code login} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} (also for anyone but the owner), checked
     *                              before the account is looked up; {@code 404} with
     *                              {@link ProblemType#ACCOUNT_UNKNOWN} if no active account has that name or address
     */
    @NotNull
    public Listing lookup(@Nullable final Actor actor, @NotNull final String key, @NotNull final String login) {
        Objects.requireNonNull(login, "login");
        this.projects.require(actor, key, ProposalAction.CONFIGURE);
        return this.directory.byLogin(login).orElseThrow(() -> ApiException.notFound(ProblemType.ACCOUNT_UNKNOWN,
                "No active account has the username or e-mail address " + login.strip()));
    }

    /**
     * A member of a project, named.
     *
     * @param person      the person
     * @param username    the username, or {@code null} if the account is gone
     * @param displayName the display name, or {@code null} if the account is gone
     * @param role        the role
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Member(@NotNull PersonId person, @Nullable String username, @Nullable String displayName,
                         @NotNull MemberRole role) {

        /**
         * Checks the values.
         *
         * @param person      the person
         * @param username    the username, or {@code null}
         * @param displayName the display name, or {@code null}
         * @param role        the role
         * @throws NullPointerException if {@code person} or {@code role} is {@code null}
         */
        public Member {
            Objects.requireNonNull(person, "person");
            Objects.requireNonNull(role, "role");
        }
    }

    /**
     * Adds a person as a member, or gives a member another role. The owner is never a member of their own project.
     *
     * @param actor who asks, or {@code null} if nobody is signed in
     * @param key   the project key
     * @param login the person's username or e-mail address
     * @param role  the role
     * @return the member, named
     * @throws NullPointerException if {@code key}, {@code login} or {@code role} is {@code null}
     * @throws ApiException         {@code 404}, {@code 401}/{@code 403} (also for anyone but the owner), {@code 404}
     *                              with {@link ProblemType#ACCOUNT_UNKNOWN} if no active account has that name or
     *                              address, {@code 422} for the owner or past {@value #MEMBERS} members
     */
    @NotNull
    public Member add(@Nullable final Actor actor, @NotNull final String key, @NotNull final String login,
                      @NotNull final MemberRole role) {
        Objects.requireNonNull(role, "role");
        final Listing found = this.lookup(actor, key, login);
        this.put(actor, key, found.person(), role, true);
        return new Member(found.person(), found.username(), found.displayName(), role);
    }

    /**
     * Gives a member another role.
     *
     * @param actor  who asks, or {@code null} if nobody is signed in
     * @param key    the project key
     * @param person the member
     * @param role   the new role
     * @throws NullPointerException if {@code key}, {@code person} or {@code role} is {@code null}
     * @throws ApiException         {@code 404} also if the person is no member, {@code 401}/{@code 403} (also for
     *                              anyone but the owner)
     */
    public void changeRole(@Nullable final Actor actor, @NotNull final String key, @NotNull final PersonId person,
                           @NotNull final MemberRole role) {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(role, "role");
        this.put(actor, key, person, role, false);
    }

    /**
     * Removes a member. Their posts, positions and proposals stay; in a private project they no longer read it unless
     * they are a decider.
     *
     * @param actor  who asks, or {@code null} if nobody is signed in
     * @param key    the project key
     * @param person the member
     * @throws NullPointerException if {@code key} or {@code person} is {@code null}
     * @throws ApiException         {@code 404} also if the person is no member, {@code 401}/{@code 403} (also for
     *                              anyone but the owner)
     */
    public void remove(@Nullable final Actor actor, @NotNull final String key, @NotNull final PersonId person) {
        Objects.requireNonNull(person, "person");
        this.locked(actor, key, project -> {
            if (!this.rows.removeMember(project.id(), person)) {
                throw ApiException.notFound("The person is no member of the project " + key);
            }
            return project;
        });
    }

    /**
     * Adds the person an accepted invitation brought into a project, inside the transaction that accepts it, so the
     * account and the membership are stored together or not at all.
     *
     * <p>Locks the project row as every other membership change does. No permission is checked: the administrator
     * who sent the invitation chose the project and the role, and the members limit of {@value #MEMBERS} was not
     * reached when the invitation was sent. Publishes {@link MemberAdded} with the inviter as actor (the person
     * themself when the inviter's account is gone) and, when the inviter's account still exists, {@link MemberJoined}.
     * A deleted project, the project's owner and someone who is a member already are left as they are.
     *
     * @param project the project's id
     * @param person  the person who accepted
     * @param role    the role the invitation names
     * @param inviter who sent the invitation, or {@code null} if that account is gone
     * @param at      when the invitation was accepted
     * @return {@code true} if the person became a member
     * @throws NullPointerException if an argument other than {@code inviter} is {@code null}
     * @see MemberJoined
     */
    public boolean join(@NotNull final UUID project, @NotNull final PersonId person, @NotNull final MemberRole role,
                        @Nullable final PersonId inviter, @NotNull final Instant at) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(at, "at");
        final Optional<Project> found = this.rows.findForUpdate(project);
        if (found.isEmpty() || found.get().owner().equals(person) || found.get().members().containsKey(person)) {
            return false;
        }
        final PersonId by = inviter == null ? person : inviter;
        if (!this.rows.putMember(project, person, role, at, by)) {
            return false;
        }
        this.published.publishEvent(new MemberAdded(project, person, role, Actor.person(by), at));
        if (inviter != null) {
            this.published.publishEvent(new MemberJoined(project, person, role, inviter, at));
        }
        return true;
    }

    /**
     * Stores a member's role.
     *
     * @param actor  who asks
     * @param key    the project key
     * @param person the person
     * @param role   the role
     * @param adding whether a new member may be added, or only an existing one changed
     */
    private void put(@Nullable final Actor actor, @NotNull final String key, @NotNull final PersonId person,
                     @NotNull final MemberRole role, final boolean adding) {
        this.locked(actor, key, project -> {
            if (project.owner().equals(person)) {
                throw ApiException.invalid("The owner of the project " + key + " takes part in it already and is "
                        + "never one of its members");
            }
            final boolean member = project.members().containsKey(person);
            if (!adding && !member) {
                throw ApiException.notFound("The person is no member of the project " + key);
            }
            if (!member && project.members().size() >= MEMBERS) {
                throw ApiException.invalid("A project has at most " + MEMBERS + " members");
            }
            final Instant now = this.clock.instant();
            final MemberRole before = project.members().get(person);
            if (this.rows.putMember(project.id(), person, role, now, Objects.requireNonNull(actor).person())) {
                this.published.publishEvent(new MemberAdded(project.id(), person, role, actor, now));
            } else if (before != null && before != role) {
                this.published.publishEvent(new MemberRoleChanged(project.id(), person, before, role, actor, now));
            }
            return project;
        });
    }

    /**
     * Runs a change with the project row locked, after checking the owner before and under the lock.
     *
     * @param actor  who asks
     * @param key    the project key
     * @param change the change; gets the locked project
     * @return what the change returns
     */
    @NotNull
    private Project locked(@Nullable final Actor actor, @NotNull final String key,
                           @NotNull final Function<Project, Project> change) {
        Objects.requireNonNull(key, "key");
        this.projects.require(actor, key, ProposalAction.CONFIGURE);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project project = this.rows.findForUpdate(key).orElseThrow(() -> ApiException.notFound(
                    "There is no project " + key));
            this.projects.recheck(actor, project, ProposalAction.CONFIGURE);
            return change.apply(project);
        }));
    }

    /**
     * Reads a project again after a change in the same transaction.
     *
     * @param key the project key
     * @return the project
     */
    @NotNull
    private Project reread(@NotNull final String key) {
        return this.rows.find(key).orElseThrow(() -> ApiException.notFound("There is no project " + key));
    }
}
