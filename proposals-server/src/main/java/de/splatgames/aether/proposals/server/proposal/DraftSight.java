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

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.Project;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Which proposals of one project a reader sees while they have no published version yet: all of them, or only those
 * the reader writes.
 *
 * <p>A proposal with at least one published version is visible to everyone who reads its project. One without is
 * visible only to those who see the project's unpublished texts and to its own authors; for everyone else it does not
 * exist. Queries over many proposals take the condition from {@link #sql(String)} and its values from
 * {@link #params()}, so that a list, a search, a count or a feed hides exactly what a lookup of one proposal hides.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param drafts {@code true} if the reader sees every proposal without a published version
 * @param reader the reader, or {@code null} if nobody is signed in
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DraftSight(boolean drafts, @Nullable PersonId reader) {

    /**
     * Stands in for a reader who is not signed in, so that the author condition always has a value of the right type
     * and matches no row: no person has the all-zero id.
     */
    @NotNull
    private static final UUID NOBODY = new UUID(0L, 0L);

    /**
     * Returns the sight of someone who sees every proposal, published or not: for work of the server itself.
     *
     * @return the sight
     */
    @NotNull
    public static DraftSight everything() {
        return new DraftSight(true, null);
    }

    /**
     * Returns the sight of an actor.
     *
     * @param drafts {@code true} if the actor sees every unpublished text of the project, as
     *               {@link de.splatgames.aether.proposals.server.project.ProjectService#mayReadDrafts(Actor, Project)}
     *               answers
     * @param actor  who reads, or {@code null} if nobody is signed in
     * @return the sight
     */
    @NotNull
    public static DraftSight of(final boolean drafts, @Nullable final Actor actor) {
        return new DraftSight(drafts, actor == null ? null : actor.person());
    }

    /**
     * Tells whether this reader sees a proposal.
     *
     * @param headRevision the number of the proposal's newest published version, {@code 0} for none
     * @param authors      the proposal's authors; asked only when it has no published version
     * @return {@code true} if the proposal has a published version, the reader sees every unpublished text, or the
     *         reader is one of the authors
     * @throws NullPointerException if {@code authors} is {@code null}
     */
    public boolean sees(final int headRevision, @NotNull final Supplier<List<PersonId>> authors) {
        Objects.requireNonNull(authors, "authors");
        return headRevision > 0 || this.drafts || (this.reader != null && authors.get().contains(this.reader));
    }

    /**
     * Returns the SQL condition that keeps the proposals this reader sees: those with a published version, all of
     * them if the reader sees unpublished texts, and those the reader is an author of. It takes two values, from
     * {@link #params()}, in this order.
     *
     * @param proposal the alias of the {@code proposal} table in the query, for example {@code p}
     * @return the condition in parentheses
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    public String sql(@NotNull final String proposal) {
        Objects.requireNonNull(proposal, "proposal");
        return "(" + proposal + ".head_revision > 0 OR ? OR EXISTS (SELECT 1 FROM proposal_author sight_author "
                + "WHERE sight_author.proposal_id = " + proposal + ".id AND sight_author.person_id = ?))";
    }

    /**
     * Returns the two values of {@link #sql(String)}.
     *
     * @return whether every unpublished proposal is seen, and the reader's id (the all-zero id for nobody)
     */
    @NotNull
    @Unmodifiable
    public List<Object> params() {
        return List.of(this.drafts, this.reader == null ? NOBODY : this.reader.value());
    }
}
