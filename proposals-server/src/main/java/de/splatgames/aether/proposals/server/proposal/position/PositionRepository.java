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


package de.splatgames.aether.proposals.server.proposal.position;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores positions, one per person and version.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class PositionRepository {

    /**
     * The stored stance of a row that ends a person's earlier position.
     */
    @NotNull
    static final String WITHDRAWN = "withdrawn";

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
    public PositionRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Sets a person's position on a version, replacing the one they held.
     *
     * @param proposal the proposal
     * @param revision the version, which must exist
     * @param actor    who sets it
     * @param stance   the stance
     * @param at       when
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public void set(@NotNull final UUID proposal,
                    final int revision,
                    @NotNull final Actor actor,
                    @NotNull final Stance stance,
                    @NotNull final Instant at) {
        this.write(proposal, revision, actor, stance.code(), at);
    }

    /**
     * Writes a person's row for a version, replacing one they set on it before.
     *
     * @param proposal the proposal id
     * @param revision the version
     * @param actor    who sets it
     * @param stance   the stance code, or {@link #WITHDRAWN}
     * @param at       when
     */
    private void write(@NotNull final UUID proposal,
                       final int revision,
                       @NotNull final Actor actor,
                       @NotNull final String stance,
                       @NotNull final Instant at) {
        this.database.sql("INSERT INTO proposal_position (proposal_id, revision, person_id, stance, actor_kind, "
                        + "agent, agent_token, set_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (proposal_id, "
                        + "revision, person_id) "
                        + "DO UPDATE SET stance = EXCLUDED.stance, actor_kind = EXCLUDED.actor_kind, "
                        + "agent = EXCLUDED.agent, agent_token = EXCLUDED.agent_token, set_at = EXCLUDED.set_at")
                .params(Objects.requireNonNull(proposal, "proposal"), revision, actor.person().value(),
                        stance, actor.kind().code(), actor.agent(), actor.token(), Timestamp.from(at))
                .update();
    }

    /**
     * Withdraws a person's position as of a version: from that version on, the person holds none, while what they
     * set on older versions stays readable for those versions.
     *
     * @param proposal the proposal
     * @param revision the version, which must exist
     * @param actor    who withdraws it
     * @param at       when
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public void withdraw(@NotNull final UUID proposal,
                         final int revision,
                         @NotNull final Actor actor,
                         @NotNull final Instant at) {
        this.write(proposal, revision, actor, WITHDRAWN, at);
    }

    /**
     * Returns the positions that count on a version: per person the newest one set on this version or an older
     * one, unless the person withdrew it since. A position whose {@link Position#revision()} is older than
     * {@code revision} is carried over.
     *
     * @param proposal the proposal
     * @param revision the version
     * @return the positions, ordered by person
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Position> list(@NotNull final UUID proposal, final int revision) {
        return this.database.sql("SELECT revision, person_id, stance, actor_kind, agent, agent_token, set_at FROM ("
                        + "SELECT DISTINCT ON (person_id) revision, person_id, stance, actor_kind, agent, "
                        + "agent_token, set_at "
                        + "FROM proposal_position WHERE proposal_id = ? AND revision <= ? "
                        + "ORDER BY person_id, revision DESC) latest WHERE stance <> '" + WITHDRAWN + "' "
                        + "ORDER BY person_id")
                .params(Objects.requireNonNull(proposal, "proposal"), revision)
                .query((row, index) -> new Position(row.getInt("revision"),
                        new Actor(new PersonId(row.getObject("person_id", UUID.class)),
                                ActorKind.fromCode(row.getString("actor_kind")), row.getString("agent"),
                                row.getObject("agent_token", UUID.class)),
                        Stance.fromCode(row.getString("stance")), row.getTimestamp("set_at").toInstant()))
                .list();
    }
}
