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

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.content.ContentCodec;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores proposals, their authors and their drafts.
 *
 * <p>A proposal row is never deleted and its number never changes (the database refuses both). The draft is saved
 * with a compare-and-set on its save count, so of two saves that started from the same draft exactly one wins.
 *
 * <p>Every change is told to the {@link ProposalChangeListener}s in the changing transaction, so a listener that
 * fails rolls the change back with it.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ProposalRepository {

    /**
     * The columns every read selects.
     */
    @NotNull
    private static final String COLUMNS = "id, project_id, number, title, state, state_entered_at, head_revision, "
            + "draft::text AS draft, draft_format, draft_template_version, draft_version, draft_updated_at, "
            + "draft_updated_by, created_at, created_by";

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Hear of every change in the changing transaction, so that what is derived from a proposal never lags behind it.
     */
    @NotNull
    @Unmodifiable
    private final List<ProposalChangeListener> listeners;

    /**
     * Creates the repository without listeners.
     *
     * @param database runs the statements
     * @throws NullPointerException if {@code database} is {@code null}
     */
    public ProposalRepository(@NotNull final JdbcClient database) {
        this(database, List.of());
    }

    /**
     * Creates the repository.
     *
     * @param database  runs the statements
     * @param listeners hear of every change in the changing transaction
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public ProposalRepository(@NotNull final JdbcClient database,
                              @NotNull final List<ProposalChangeListener> listeners) {
        this.database = Objects.requireNonNull(database, "database");
        this.listeners = List.copyOf(Objects.requireNonNull(listeners, "listeners"));
    }

    /**
     * Tells every listener of a change, in the caller's transaction.
     *
     * @param proposal the changed proposal
     * @param change   what changed
     */
    private void changed(@NotNull final UUID proposal, @NotNull final ProposalChangeListener.Change change) {
        for (final ProposalChangeListener listener : this.listeners) {
            listener.changed(proposal, change);
        }
    }

    /**
     * Stores a new proposal and its first author.
     *
     * @param proposal the proposal
     * @throws NullPointerException if {@code proposal} is {@code null}
     * @throws org.springframework.dao.DuplicateKeyException if the number is taken in the project
     */
    public void insert(@NotNull final Proposal proposal) {
        this.database.sql("INSERT INTO proposal (id, project_id, number, title, state, state_entered_at, "
                        + "head_revision, draft, draft_format, draft_template_version, draft_version, "
                        + "draft_updated_at, draft_updated_by, created_at, created_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?)")
                .params(proposal.id(), proposal.project(), proposal.number(), proposal.title(), proposal.state(),
                        Timestamp.from(proposal.stateEnteredAt()), proposal.headRevision(),
                        ContentCodec.write(proposal.draft()), ContentCodec.FORMAT.current(),
                        proposal.draftTemplateVersion(), proposal.draftVersion(),
                        Timestamp.from(proposal.draftUpdatedAt()), proposal.draftUpdatedBy().value(),
                        Timestamp.from(proposal.createdAt()), proposal.createdBy().value())
                .update();
        this.addAuthor(proposal.id(), proposal.createdBy(), proposal.createdAt());
        this.changed(proposal.id(), ProposalChangeListener.Change.CREATED);
    }

    /**
     * Adds an author; adding one twice changes nothing.
     *
     * @param proposal the proposal
     * @param person   the new author
     * @param at       when the person became an author
     * @throws NullPointerException if an argument is {@code null}
     */
    public void addAuthor(@NotNull final UUID proposal, @NotNull final PersonId person, @NotNull final Instant at) {
        final int added = this.database.sql("INSERT INTO proposal_author (proposal_id, person_id, added_at) "
                        + "VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                .params(proposal, person.value(), Timestamp.from(at)).update();
        if (added > 0) {
            this.changed(proposal, ProposalChangeListener.Change.AUTHORS);
        }
    }

    /**
     * Returns the authors of a proposal.
     *
     * @param proposal the proposal
     * @return the authors in the order they joined
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PersonId> authors(@NotNull final UUID proposal) {
        return this.database.sql("SELECT person_id FROM proposal_author WHERE proposal_id = ? "
                        + "ORDER BY added_at, person_id")
                .param(Objects.requireNonNull(proposal, "proposal"))
                .query((row, index) -> new PersonId(row.getObject("person_id", UUID.class))).list();
    }

    /**
     * Finds a proposal by its number.
     *
     * @param project the project
     * @param number  the number
     * @return the proposal, empty if there is none
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public Optional<Proposal> find(@NotNull final UUID project, final int number) {
        return this.database.sql("SELECT " + COLUMNS + " FROM proposal WHERE project_id = ? AND number = ?")
                .params(Objects.requireNonNull(project, "project"), number).query(ProposalRepository::row).optional();
    }

    /**
     * Finds a proposal by its number and locks it until the transaction ends.
     *
     * <p>An exclusive lock serializes everything that changes the proposal's state, newest version or draft; a shared
     * lock lets positions be taken side by side while keeping them out of a state change in progress, so a guard that
     * counts objections sees every objection that was committed before the change.
     *
     * @param project   the project
     * @param number    the number
     * @param exclusive {@code true} for an exclusive lock, {@code false} for a shared one
     * @return the proposal, empty if there is none
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public Optional<Proposal> lock(@NotNull final UUID project, final int number, final boolean exclusive) {
        return this.database.sql("SELECT " + COLUMNS + " FROM proposal WHERE project_id = ? AND number = ? FOR "
                        + (exclusive ? "UPDATE" : "SHARE"))
                .params(Objects.requireNonNull(project, "project"), number).query(ProposalRepository::row).optional();
    }

    /**
     * Returns a page of the proposals of a project.
     *
     * @param project the project
     * @param below   only proposals with a lower number than this, or {@code null} to start at the highest
     * @param limit   the most proposals to return
     * @param sight   which proposals without a published version the reader sees
     * @return the proposals by number, highest first
     * @throws NullPointerException if {@code project} or {@code sight} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Proposal> page(@NotNull final UUID project,
                               @Nullable final Integer below,
                               final int limit,
                               @NotNull final DraftSight sight) {
        final List<Object> params = new ArrayList<>(List.of(Objects.requireNonNull(project, "project"),
                below == null ? Integer.MAX_VALUE : below));
        params.addAll(sight.params());
        params.add(limit);
        return this.database.sql("SELECT " + COLUMNS + " FROM proposal p WHERE project_id = ? AND number < ? AND "
                        + sight.sql("p") + " ORDER BY number DESC LIMIT ?")
                .params(params).query(ProposalRepository::row).list();
    }

    /**
     * Tells whether a reader sees a proposal, by its identifier.
     *
     * @param proposal the proposal
     * @param sight    which proposals without a published version the reader sees
     * @return {@code true} if the proposal exists and the reader sees it
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean sees(@NotNull final UUID proposal, @NotNull final DraftSight sight) {
        final List<Object> params = new ArrayList<>();
        params.add(Objects.requireNonNull(proposal, "proposal"));
        params.addAll(sight.params());
        return this.database.sql("SELECT EXISTS (SELECT 1 FROM proposal p WHERE p.id = ? AND " + sight.sql("p") + ")")
                .params(params).query(Boolean.class).single();
    }

    /**
     * Returns the proposals of a project.
     *
     * @param project the project
     * @param limit   the most proposals to return
     * @return the proposals by number, highest first
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Proposal> list(@NotNull final UUID project, final int limit) {
        return this.database.sql("SELECT " + COLUMNS + " FROM proposal WHERE project_id = ? ORDER BY number DESC "
                        + "LIMIT ?")
                .params(Objects.requireNonNull(project, "project"), limit).query(ProposalRepository::row).list();
    }

    /**
     * Saves the draft if nobody saved it since the given save count.
     *
     * @param proposal        the proposal
     * @param expected        the save count the change started from
     * @param draft           the new text
     * @param templateVersion the template version the text is written for
     * @param title           the title to show for the proposal; the draft's title before the first version,
     *                        otherwise the newest version's
     * @param at              when
     * @param by              who
     * @return the new save count, empty if the draft was saved by someone else since {@code expected}
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public OptionalLong saveDraft(@NotNull final UUID proposal,
                                  final long expected,
                                  @NotNull final ProposalContent draft,
                                  final int templateVersion,
                                  @NotNull final String title,
                                  @NotNull final Instant at,
                                  @NotNull final PersonId by) {
        final OptionalLong saved = this.database.sql("UPDATE proposal SET draft = CAST(? AS jsonb), draft_format = ?, "
                        + "draft_template_version = ?, draft_version = draft_version + 1, draft_updated_at = ?, "
                        + "draft_updated_by = ?, title = ? WHERE id = ? AND draft_version = ? RETURNING draft_version")
                .params(ContentCodec.write(draft), ContentCodec.FORMAT.current(), templateVersion, Timestamp.from(at),
                        by.value(), title, Objects.requireNonNull(proposal, "proposal"), expected)
                .query(Long.class).optional().map(OptionalLong::of).orElse(OptionalLong.empty());
        if (saved.isPresent()) {
            this.changed(proposal, ProposalChangeListener.Change.DRAFT_SAVED);
        }
        return saved;
    }

    /**
     * Records a newly published version as the newest one.
     *
     * @param proposal the proposal, locked exclusively
     * @param head     the number of the new version
     * @param title    the title of the new version
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public void setHead(@NotNull final UUID proposal, final int head, @NotNull final String title) {
        this.database.sql("UPDATE proposal SET head_revision = ?, title = ? WHERE id = ?")
                .params(head, title, Objects.requireNonNull(proposal, "proposal")).update();
        this.changed(proposal, ProposalChangeListener.Change.PUBLISHED);
    }

    /**
     * Moves a proposal to a state.
     *
     * @param proposal the proposal, locked exclusively
     * @param state    the key of the new state
     * @param at       when it entered the state
     * @throws NullPointerException if an argument is {@code null}
     */
    public void setState(@NotNull final UUID proposal, @NotNull final String state, @NotNull final Instant at) {
        this.database.sql("UPDATE proposal SET state = ?, state_entered_at = ? WHERE id = ?")
                .params(state, Timestamp.from(at), Objects.requireNonNull(proposal, "proposal")).update();
        this.changed(proposal, ProposalChangeListener.Change.STATE_CHANGED);
    }

    /**
     * Returns the proposals of a project in a state, locked exclusively.
     *
     * @param project the project
     * @param state   the key of the state
     * @return the proposals by number
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Proposal> lockInState(@NotNull final UUID project, @NotNull final String state) {
        return this.database.sql("SELECT " + COLUMNS + " FROM proposal WHERE project_id = ? AND state = ? "
                        + "ORDER BY number FOR UPDATE")
                .params(Objects.requireNonNull(project, "project"), Objects.requireNonNull(state, "state"))
                .query(ProposalRepository::row).list();
    }

    /**
     * Changes the key of a state for one proposal, keeping when it entered the state.
     *
     * @param proposal the proposal, locked exclusively
     * @param state    the new key
     * @throws NullPointerException if an argument is {@code null}
     */
    public void renameState(@NotNull final UUID proposal, @NotNull final String state) {
        this.database.sql("UPDATE proposal SET state = ? WHERE id = ?")
                .params(Objects.requireNonNull(state, "state"), Objects.requireNonNull(proposal, "proposal"))
                .update();
        this.changed(proposal, ProposalChangeListener.Change.STATE_CHANGED);
    }

    /**
     * Maps a row.
     *
     * @param row   the row
     * @param index its number
     * @return the proposal
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Proposal row(@NotNull final ResultSet row, final int index) throws SQLException {
        return new Proposal(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class),
                row.getInt("number"), row.getString("title"), row.getString("state"),
                row.getTimestamp("state_entered_at").toInstant(), row.getInt("head_revision"),
                ContentCodec.read(row.getString("draft"), row.getInt("draft_format")),
                row.getInt("draft_template_version"), row.getLong("draft_version"),
                row.getTimestamp("draft_updated_at").toInstant(),
                new PersonId(row.getObject("draft_updated_by", UUID.class)),
                row.getTimestamp("created_at").toInstant(), new PersonId(row.getObject("created_by", UUID.class)));
    }
}
