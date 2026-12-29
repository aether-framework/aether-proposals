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

package de.splatgames.aether.proposals.server.discussion;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorRows;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores discussions.
 *
 * <p>Locks: a write that adds a post or changes a discussion holds the discussion row with {@code FOR NO KEY UPDATE}
 * until it commits. That lock numbers the posts and orders every change of the discussion; it does not block the
 * foreign-key checks of posts being inserted, so no write waits on another for longer than its own statements.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class DiscussionRepository {

    /**
     * The columns of a discussion, with the numbers of the proposals and the topic it is linked to.
     */
    @NotNull
    private static final String SELECT = "SELECT d.id, d.project_id, d.number, d.kind, d.proposal_id, "
            + "p.number AS proposal_number, d.title, d.phase, d.last_seq, d.resolved_at, d.resolved_by, "
            + "d.resolved_actor_kind, d.resolved_agent, d.resolved_agent_token, "
            + "d.resolved_note, d.promoted_to, t.number AS promoted_number, d.origin_id, o.number AS origin_number, "
            + "d.created_at, d.created_by, d.actor_kind, d.agent, d.agent_token FROM discussion d "
            + "LEFT JOIN proposal p ON p.id = d.proposal_id LEFT JOIN proposal t ON t.id = d.promoted_to "
            + "LEFT JOIN discussion o ON o.id = d.origin_id ";

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the repository.
     *
     * @param database runs the statements
     * @throws NullPointerException if {@code database} is {@code null}
     */
    public DiscussionRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Takes the next discussion number of a project. The counter row stays locked until the transaction ends; a
     * transaction that rolls back gives its number back.
     *
     * @param project the project
     * @return the number
     * @throws NullPointerException if {@code project} is {@code null}
     */
    public int takeNumber(@NotNull final UUID project) {
        return this.database.sql("INSERT INTO discussion_numbering (project_id, next_number) VALUES (?, 2) "
                        + "ON CONFLICT (project_id) DO UPDATE SET next_number = discussion_numbering.next_number + 1 "
                        + "RETURNING next_number - 1")
                .param(Objects.requireNonNull(project, "project")).query(Integer.class).single();
    }

    /**
     * Inserts a topic.
     *
     * @param id      its identifier
     * @param project the project
     * @param number  its number, taken with {@link #takeNumber(UUID)} in the same transaction
     * @param title   its title
     * @param at      when it is opened
     * @param actor   who opens it
     * @throws NullPointerException if an argument is {@code null}
     */
    public void insertTopic(@NotNull final UUID id,
                            @NotNull final UUID project,
                            final int number,
                            @NotNull final String title,
                            @NotNull final Instant at,
                            @NotNull final Actor actor) {
        this.database.sql("INSERT INTO discussion (id, project_id, number, kind, title, created_at, created_by, "
                        + "actor_kind, agent, agent_token) VALUES (?, ?, ?, 'topic', ?, ?, ?, ?, ?, ?)")
                .params(Objects.requireNonNull(id, "id"), Objects.requireNonNull(project, "project"), number,
                        Objects.requireNonNull(title, "title"), Timestamp.from(at), actor.person().value(),
                        actor.kind().code(), actor.agent(), actor.token())
                .update();
    }

    /**
     * Finds a discussion by its number.
     *
     * @param project the project
     * @param number  the number
     * @return the discussion, empty if there is none
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public Optional<Discussion> find(@NotNull final UUID project, final int number) {
        return this.database.sql(SELECT + "WHERE d.project_id = ? AND d.number = ?")
                .params(Objects.requireNonNull(project, "project"), number).query(DiscussionRepository::row)
                .optional();
    }

    /**
     * Finds a discussion by its number and locks it until the transaction ends.
     *
     * @param project the project
     * @param number  the number
     * @return the discussion, empty if there is none
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public Optional<Discussion> lock(@NotNull final UUID project, final int number) {
        final Optional<UUID> id = this.database.sql("SELECT id FROM discussion WHERE project_id = ? AND number = ? "
                        + "FOR NO KEY UPDATE")
                .params(Objects.requireNonNull(project, "project"), number).query(UUID.class).optional();
        return id.flatMap(this::findById);
    }

    /**
     * Finds the discussion of a proposal.
     *
     * @param proposal the proposal
     * @return the discussion, empty if there is none
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    public Optional<Discussion> findByProposal(@NotNull final UUID proposal) {
        return this.database.sql(SELECT + "WHERE d.proposal_id = ?")
                .param(Objects.requireNonNull(proposal, "proposal")).query(DiscussionRepository::row).optional();
    }

    /**
     * Finds the discussion of a proposal and locks it until the transaction ends.
     *
     * @param proposal the proposal
     * @return the discussion, empty if there is none
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    public Optional<Discussion> lockByProposal(@NotNull final UUID proposal) {
        final Optional<UUID> id = this.database.sql("SELECT id FROM discussion WHERE proposal_id = ? "
                        + "FOR NO KEY UPDATE")
                .param(Objects.requireNonNull(proposal, "proposal")).query(UUID.class).optional();
        return id.flatMap(this::findById);
    }

    /**
     * Finds a discussion by its identifier.
     *
     * @param id the identifier
     * @return the discussion, empty if there is none
     */
    @NotNull
    private Optional<Discussion> findById(@NotNull final UUID id) {
        return this.database.sql(SELECT + "WHERE d.id = ?").param(id).query(DiscussionRepository::row).optional();
    }

    /**
     * Returns a page of the topics of a project, highest number first.
     *
     * <p>A query matches a topic whose title or one of whose posts that is not hidden contains it, in any case and
     * taken literally: {@code %} and {@code _} match only themselves. The words of a hidden post are never matched,
     * also not for its author or a moderator, so that a search never tells what a hidden post says.
     *
     * @param project  the project
     * @param below    only topics with a lower number than this, or {@code null} to start at the highest
     * @param resolved {@code true} for resolved topics only, {@code false} for open ones only, {@code null} for both
     * @param query    the words to look for, or {@code null} or blank for every topic
     * @param limit    the most topics to return
     * @return the topics
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Discussion> topics(@NotNull final UUID project,
                                   @Nullable final Integer below,
                                   @Nullable final Boolean resolved,
                                   @Nullable final String query,
                                   final int limit) {
        final String filter = resolved == null ? "" : resolved ? "AND d.resolved_at IS NOT NULL "
                : "AND d.resolved_at IS NULL ";
        final String words = query == null ? "" : query.strip();
        final List<Object> params = new ArrayList<>();
        params.add(Objects.requireNonNull(project, "project"));
        params.add(below == null ? Integer.MAX_VALUE : below);
        String match = "";
        if (!words.isEmpty()) {
            final String pattern = "%" + words.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                    .replace("_", "\\_") + "%";
            match = "AND (lower(d.title) LIKE ? ESCAPE '\\' OR EXISTS (SELECT 1 FROM post s "
                    + "WHERE s.discussion_id = d.id AND s.hidden_at IS NULL AND lower(s.body) LIKE ? ESCAPE '\\')) ";
            params.add(pattern);
            params.add(pattern);
        }
        params.add(limit);
        return this.database.sql(SELECT + "WHERE d.project_id = ? AND d.kind = 'topic' AND d.number < ? " + filter
                        + match + "ORDER BY d.number DESC LIMIT ?")
                .params(params)
                .query(DiscussionRepository::row).list();
    }

    /**
     * Returns the topics that were promoted to a proposal.
     *
     * @param proposal the proposal
     * @return the topics, oldest first; at most one in practice, as a topic becomes at most one proposal
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Discussion> promotedTo(@NotNull final UUID proposal) {
        return this.database.sql(SELECT + "WHERE d.promoted_to = ? ORDER BY d.number")
                .param(Objects.requireNonNull(proposal, "proposal")).query(DiscussionRepository::row).list();
    }

    /**
     * Gives the next post number of a discussion. The caller holds the discussion's lock.
     *
     * @param discussion the discussion
     * @return the number of the new post
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    public int nextSeq(@NotNull final UUID discussion) {
        return this.database.sql("UPDATE discussion SET last_seq = last_seq + 1 WHERE id = ? RETURNING last_seq")
                .param(Objects.requireNonNull(discussion, "discussion")).query(Integer.class).single();
    }

    /**
     * Sets the phase of a proposal discussion.
     *
     * @param discussion the discussion, locked by the caller
     * @param phase      the new phase
     * @throws NullPointerException if an argument is {@code null}
     */
    public void setPhase(@NotNull final UUID discussion, @NotNull final DiscussionPhase phase) {
        this.database.sql("UPDATE discussion SET phase = ? WHERE id = ?")
                .params(phase.code(), Objects.requireNonNull(discussion, "discussion")).update();
    }

    /**
     * Resolves a topic or opens it again, and appends the line to the resolution trace. The discussion row carries
     * only the newest resolution; the trace keeps every earlier note.
     *
     * @param discussion the topic, locked by the caller
     * @param resolved   {@code true} to resolve it, {@code false} to open it again
     * @param line       who, when and the note of this resolve or reopen
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public void setResolution(@NotNull final UUID discussion, final boolean resolved,
                              @NotNull final Resolution line) {
        Objects.requireNonNull(discussion, "discussion");
        Objects.requireNonNull(line, "line");
        final Actor by = line.by();
        this.database.sql("UPDATE discussion SET resolved_at = ?, resolved_by = ?, resolved_actor_kind = ?, "
                        + "resolved_agent = ?, resolved_agent_token = ?, resolved_note = ? WHERE id = ?")
                .params(resolved ? Timestamp.from(line.at()) : null, resolved ? by.person().value() : null,
                        resolved ? by.kind().code() : null, resolved ? by.agent() : null,
                        resolved ? by.token() : null, resolved ? line.note() : null, discussion)
                .update();
        this.database.sql("INSERT INTO discussion_resolution (discussion_id, seq, resolved, at, actor_id, actor_kind, "
                        + "agent, agent_token, note) SELECT ?, coalesce(max(seq), 0) + 1, ?, ?, ?, ?, ?, ?, ? "
                        + "FROM discussion_resolution WHERE discussion_id = ?")
                .params(discussion, resolved, Timestamp.from(line.at()), by.person().value(), by.kind().code(),
                        by.agent(), by.token(), line.note(), discussion)
                .update();
    }

    /**
     * Returns the resolution trace of a topic.
     *
     * @param discussion the topic
     * @return every resolve and reopen, oldest first
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ResolutionEntry> resolutions(@NotNull final UUID discussion) {
        return this.database.sql("SELECT seq, resolved, at, actor_id, actor_kind, agent, agent_token, note "
                        + "FROM discussion_resolution "
                        + "WHERE discussion_id = ? ORDER BY seq")
                .param(Objects.requireNonNull(discussion, "discussion"))
                .query((row, index) -> new ResolutionEntry(row.getInt("seq"), row.getBoolean("resolved"),
                        row.getTimestamp("at").toInstant(), ActorRows.require(row, "actor_id", ""),
                        row.getString("note"))).list();
    }

    /**
     * Records that a topic became a proposal, and links the proposal's discussion back to the topic.
     *
     * @param topic    the topic, locked by the caller
     * @param proposal the new proposal
     * @throws NullPointerException if an argument is {@code null}
     */
    public void promote(@NotNull final UUID topic, @NotNull final UUID proposal) {
        this.database.sql("UPDATE discussion SET promoted_to = ? WHERE id = ? AND promoted_to IS NULL")
                .params(Objects.requireNonNull(proposal, "proposal"), Objects.requireNonNull(topic, "topic"))
                .update();
        this.database.sql("UPDATE discussion SET origin_id = ? WHERE proposal_id = ?").params(topic, proposal)
                .update();
    }

    /**
     * Maps a row.
     *
     * @param row   the row
     * @param index its number
     * @return the discussion
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Discussion row(@NotNull final ResultSet row, final int index) throws SQLException {
        final Timestamp resolvedAt = row.getTimestamp("resolved_at");
        final Resolution resolution = resolvedAt == null ? null : new Resolution(resolvedAt.toInstant(),
                ActorRows.require(row, "resolved_by", "resolved_"), Objects.requireNonNullElse(
                row.getString("resolved_note"), ""));
        return new Discussion(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class),
                row.getInt("number"), DiscussionKind.fromCode(row.getString("kind")),
                row.getObject("proposal_id", UUID.class), row.getObject("proposal_number", Integer.class),
                row.getString("title"), DiscussionPhase.fromCode(row.getString("phase")), row.getInt("last_seq"),
                resolution, row.getObject("promoted_to", UUID.class), row.getObject("promoted_number", Integer.class),
                row.getObject("origin_id", UUID.class), row.getObject("origin_number", Integer.class),
                row.getTimestamp("created_at").toInstant(), ActorRows.require(row, "created_by", ""));
    }
}
