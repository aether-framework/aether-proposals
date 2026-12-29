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


package de.splatgames.aether.proposals.server.project;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A project as stored.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id              the identifier
 * @param key             the key in addresses, for example {@code xini}
 * @param name            the name readers see
 * @param visibility      who can read it
 * @param numberPrefix    what proposal numbers start with, for example {@code XIP}
 * @param numberWidth     how many digits a number shows at least, for example 4 for {@code XIP-0007}
 * @param owner           the person who configures the project
 * @param deciders        the people who decide on its proposals, in the order they were named
 * @param templateVersion the current template version
 * @param createdAt       when the project was created
 * @param creator         who created it: its owner, and whether an agent did it for them; {@code null} when not
 *                        known
 * @param members         the people the owner added besides the deciders, with their roles, in the order they were
 *                        added
 * @param archived        whether the owner archived it: it stays readable, and nobody writes, takes positions or
 *                        posts in it
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Project(@NotNull UUID id,
                      @NotNull String key,
                      @NotNull String name,
                      @NotNull Visibility visibility,
                      @NotNull String numberPrefix,
                      int numberWidth,
                      @NotNull PersonId owner,
                      @NotNull @Unmodifiable Set<PersonId> deciders,
                      int templateVersion,
                      @NotNull Instant createdAt,
                      @Nullable Actor creator,
                      @NotNull @Unmodifiable Map<PersonId, MemberRole> members,
                      boolean archived) {

    /**
     * Checks the values and copies the deciders.
     *
     * @param id              the identifier
     * @param key             the key
     * @param name            the name
     * @param visibility      the visibility
     * @param numberPrefix    the number prefix
     * @param numberWidth     the number width
     * @param owner           the owner
     * @param deciders        the deciders
     * @param templateVersion the current template version
     * @param createdAt       the creation time
     * @param creator         who created it, or {@code null}
     * @param members         the members with their roles
     * @param archived        whether it is archived
     * @throws NullPointerException     if a non-null argument is {@code null}, or {@code deciders} or {@code members}
     *                                  holds {@code null}
     * @throws IllegalArgumentException if the creator is not the owner
     */
    public Project {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(numberPrefix, "numberPrefix");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(createdAt, "createdAt");
        final LinkedHashSet<PersonId> copy = new LinkedHashSet<>();
        Objects.requireNonNull(deciders, "deciders").forEach(decider -> copy.add(Objects.requireNonNull(decider,
                "decider")));
        deciders = Collections.unmodifiableSet(copy);
        final LinkedHashMap<PersonId, MemberRole> roles = new LinkedHashMap<>();
        Objects.requireNonNull(members, "members").forEach((person, role) -> roles.put(Objects.requireNonNull(person,
                "member"), Objects.requireNonNull(role, "role")));
        members = Collections.unmodifiableMap(roles);
        if (creator != null && !creator.person().equals(owner)) {
            throw new IllegalArgumentException("The project " + key + " was created by its owner");
        }
    }

    /**
     * Creates a project in use, without members.
     *
     * @param id              the identifier
     * @param key             the key
     * @param name            the name
     * @param visibility      the visibility
     * @param numberPrefix    the number prefix
     * @param numberWidth     the number width
     * @param owner           the owner
     * @param deciders        the deciders
     * @param templateVersion the current template version
     * @param createdAt       the creation time
     * @param creator         who created it, or {@code null}
     * @throws NullPointerException     if a non-null argument is {@code null} or {@code deciders} holds {@code null}
     * @throws IllegalArgumentException if the creator is not the owner
     */
    public Project(@NotNull final UUID id, @NotNull final String key, @NotNull final String name,
                   @NotNull final Visibility visibility, @NotNull final String numberPrefix, final int numberWidth,
                   @NotNull final PersonId owner, @NotNull final Set<PersonId> deciders, final int templateVersion,
                   @NotNull final Instant createdAt, @Nullable final Actor creator) {
        this(id, key, name, visibility, numberPrefix, numberWidth, owner, deciders, templateVersion, createdAt, creator,
                Map.of(), false);
    }

    /**
     * Creates a project whose creator is not known.
     *
     * @param id              the identifier
     * @param key             the key
     * @param name            the name
     * @param visibility      the visibility
     * @param numberPrefix    the number prefix
     * @param numberWidth     the number width
     * @param owner           the owner
     * @param deciders        the deciders
     * @param templateVersion the current template version
     * @param createdAt       the creation time
     * @throws NullPointerException if a reference argument is {@code null} or {@code deciders} holds {@code null}
     */
    public Project(@NotNull final UUID id, @NotNull final String key, @NotNull final String name,
                   @NotNull final Visibility visibility, @NotNull final String numberPrefix, final int numberWidth,
                   @NotNull final PersonId owner, @NotNull final Set<PersonId> deciders, final int templateVersion,
                   @NotNull final Instant createdAt) {
        this(id, key, name, visibility, numberPrefix, numberWidth, owner, deciders, templateVersion, createdAt, null);
    }

    /**
     * Returns this project with other deciders.
     *
     * @param next the new deciders
     * @return the changed copy
     * @throws NullPointerException if {@code next} is {@code null} or holds {@code null}
     */
    @NotNull
    public Project withDeciders(@NotNull final Set<PersonId> next) {
        return new Project(this.id, this.key, this.name, this.visibility, this.numberPrefix, this.numberWidth,
                this.owner, next, this.templateVersion, this.createdAt, this.creator, this.members, this.archived);
    }

    /**
     * Returns this project at another template version.
     *
     * @param version the new current template version
     * @return the changed copy
     */
    @NotNull
    public Project withTemplateVersion(final int version) {
        return new Project(this.id, this.key, this.name, this.visibility, this.numberPrefix, this.numberWidth,
                this.owner, this.deciders, version, this.createdAt, this.creator, this.members, this.archived);
    }

    /**
     * Returns whether a person may read this project because the owner named them: the owner, a decider or a member
     * in any role.
     *
     * @param person the person
     * @return {@code true} if the project names them
     * @throws NullPointerException if {@code person} is {@code null}
     */
    public boolean names(@NotNull final PersonId person) {
        Objects.requireNonNull(person, "person");
        return this.owner.equals(person) || this.deciders.contains(person) || this.members.containsKey(person);
    }

    /**
     * Returns whether a person takes part in this project beyond reading because the owner named them: the owner, a
     * decider or a member with the role {@link MemberRole#MEMBER}.
     *
     * @param person the person
     * @return {@code true} if they take part
     * @throws NullPointerException if {@code person} is {@code null}
     */
    public boolean takesPart(@NotNull final PersonId person) {
        Objects.requireNonNull(person, "person");
        return this.owner.equals(person) || this.deciders.contains(person)
                || this.members.get(person) == MemberRole.MEMBER;
    }

    /**
     * Returns whether the owner named a person only to read: a member with the role {@link MemberRole#READER} who is
     * neither the owner nor a decider. Such a person reads the project, public or private, and writes nothing in it.
     *
     * @param person the person
     * @return {@code true} if they only read
     * @throws NullPointerException if {@code person} is {@code null}
     */
    public boolean readsOnly(@NotNull final PersonId person) {
        Objects.requireNonNull(person, "person");
        return this.members.get(person) == MemberRole.READER && !this.owner.equals(person)
                && !this.deciders.contains(person);
    }

    /**
     * Returns how a proposal of this project is named.
     *
     * @param number the proposal's number
     * @return for example {@code XIP-0007}; a number longer than the width keeps all its digits
     */
    @NotNull
    public String formatNumber(final int number) {
        return this.numberPrefix + "-" + String.format(Locale.ROOT, "%0" + this.numberWidth + "d", number);
    }
}
