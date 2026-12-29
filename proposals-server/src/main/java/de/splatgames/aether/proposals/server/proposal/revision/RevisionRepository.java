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


package de.splatgames.aether.proposals.server.proposal.revision;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.content.ContentCodec;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores published versions. Rows are only ever inserted; the database refuses updates and deletes.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class RevisionRepository {

    /**
     * The columns every read selects.
     */
    @NotNull
    private static final String COLUMNS = "proposal_id, number, template_version, format, content::text AS content, "
            + "message, author_id, actor_kind, agent, agent_token, created_at";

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
    public RevisionRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Stores a version.
     *
     * @param revision the version
     * @throws NullPointerException if {@code revision} is {@code null}
     * @throws org.springframework.dao.DuplicateKeyException if the proposal has a version with this number
     */
    public void insert(@NotNull final Revision revision) {
        this.database.sql("INSERT INTO revision (proposal_id, number, template_version, format, content, message, "
                        + "author_id, actor_kind, agent, agent_token, created_at) "
                        + "VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?)")
                .params(revision.proposal(), revision.number(), revision.templateVersion(),
                        ContentCodec.FORMAT.current(), ContentCodec.write(revision.content()), revision.message(),
                        revision.author().person().value(), revision.author().kind().code(), revision.author().agent(),
                        revision.author().token(), Timestamp.from(revision.createdAt()))
                .update();
    }

    /**
     * Finds a version.
     *
     * @param proposal the proposal
     * @param number   the version number
     * @return the version, empty if there is none
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    public Optional<Revision> find(@NotNull final UUID proposal, final int number) {
        return this.database.sql("SELECT " + COLUMNS + " FROM revision WHERE proposal_id = ? AND number = ?")
                .params(Objects.requireNonNull(proposal, "proposal"), number).query(RevisionRepository::row)
                .optional();
    }

    /**
     * Returns every version of a proposal.
     *
     * @param proposal the proposal
     * @return the versions, oldest first
     * @throws NullPointerException if {@code proposal} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Revision> list(@NotNull final UUID proposal) {
        return this.database.sql("SELECT " + COLUMNS + " FROM revision WHERE proposal_id = ? ORDER BY number")
                .param(Objects.requireNonNull(proposal, "proposal")).query(RevisionRepository::row).list();
    }

    /**
     * Maps a row.
     *
     * @param row   the row
     * @param index its number
     * @return the version
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Revision row(@NotNull final ResultSet row, final int index) throws SQLException {
        return new Revision(row.getObject("proposal_id", UUID.class), row.getInt("number"),
                row.getInt("template_version"), ContentCodec.read(row.getString("content"), row.getInt("format")),
                row.getString("message"), new Actor(new PersonId(row.getObject("author_id", UUID.class)),
                ActorKind.fromCode(row.getString("actor_kind")), row.getString("agent"),
                row.getObject("agent_token", UUID.class)), row.getTimestamp("created_at").toInstant());
    }
}
