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


package de.splatgames.aether.proposals.server.proposal.workflow;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Stores the decision trail. Entries are only ever appended; the database refuses updates and deletes.
 *
 * <p>Callers append while holding the proposal's exclusive lock, so the next number is computed without a race; the
 * primary key on (proposal, number) would refuse a second entry with the same number anyway.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class TrailRepository {

    /**
     * Reads and writes the list of held positions.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the repository.
     *
     * @param database runs the statements
     */
    public TrailRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Appends an entry with the next number.
     *
     * @param proposal the proposal, locked exclusively by the caller
     * @param entry    the entry; its {@code seq} is ignored
     * @return the entry with its number
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public TrailEntry append(@NotNull final UUID proposal, @NotNull final TrailEntry entry) {
        Objects.requireNonNull(proposal, "proposal");
        final int seq = this.database.sql("SELECT coalesce(max(seq), 0) + 1 FROM trail_entry WHERE proposal_id = ?")
                .param(proposal).query(Integer.class).single();
        final ArrayNode positions = JsonNodeFactory.instance.arrayNode();
        for (final HeldPosition held : entry.openPositions()) {
            positions.addObject().put("person", held.person().toString()).put("stance", held.stance().code())
                    .put("revision", held.revision());
        }
        this.database.sql("INSERT INTO trail_entry (proposal_id, seq, kind, at, actor_id, actor_kind, agent, "
                        + "agent_token, from_state, to_state, reason, revision, template_version, open_positions) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))")
                .params(proposal, seq, entry.kind().code(), Timestamp.from(entry.at()),
                        entry.actor().person().value(), entry.actor().kind().code(), entry.actor().agent(),
                        entry.actor().token(), entry.from(), entry.to(), entry.reason(), entry.revision(),
                        entry.templateVersion(),
                        JSON.writeValueAsString(positions))
                .update();
        return new TrailEntry(seq, entry.kind(), entry.at(), entry.actor(), entry.from(), entry.to(), entry.reason(),
                entry.revision(), entry.templateVersion(), entry.openPositions());
    }

    /**
     * Returns a proposal's trail.
     *
     * @param proposal the proposal
     * @return the entries, oldest first
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<TrailEntry> list(@NotNull final UUID proposal) {
        return this.database.sql("SELECT seq, kind, at, actor_id, actor_kind, agent, agent_token, from_state, "
                + "to_state, reason, "
                        + "revision, template_version, open_positions::text AS open_positions FROM trail_entry "
                        + "WHERE proposal_id = ? ORDER BY seq")
                .param(Objects.requireNonNull(proposal, "proposal")).query(TrailRepository::row).list();
    }

    /**
     * Returns the trail entries of a proposal that belong to a decision whose post a moderator hid.
     *
     * @param proposal the proposal's identifier
     * @return the numbers of those entries
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Set<Integer> hiddenDecisions(@NotNull final UUID proposal) {
        return Set.copyOf(this.database.sql("SELECT d.trail_seq FROM decision d JOIN post po "
                        + "ON po.discussion_id = d.discussion_id AND po.seq = d.post_seq "
                        + "WHERE d.proposal_id = ? AND po.hidden_at IS NOT NULL")
                .param(Objects.requireNonNull(proposal, "proposal")).query(Integer.class).list());
    }

    /**
     * Maps a row.
     *
     * @param row   the row
     * @param index its number
     * @return the entry
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static TrailEntry row(@NotNull final ResultSet row, final int index) throws SQLException {
        final List<HeldPosition> held = new ArrayList<>();
        for (final JsonNode node : JSON.readTree(row.getString("open_positions"))) {
            held.add(new HeldPosition(PersonId.parse(node.path("person").asString()),
                    Stance.fromCode(node.path("stance").asString()), node.path("revision").asInt()));
        }
        final Integer revision = row.getObject("revision", Integer.class);
        return new TrailEntry(row.getInt("seq"), TrailKind.fromCode(row.getString("kind")),
                row.getTimestamp("at").toInstant(), new Actor(new PersonId(row.getObject("actor_id", UUID.class)),
                ActorKind.fromCode(row.getString("actor_kind")), row.getString("agent"),
                row.getObject("agent_token", UUID.class)), row.getString("from_state"), row.getString("to_state"),
                row.getString("reason"),
                revision, row.getInt("template_version"), held);
    }
}
