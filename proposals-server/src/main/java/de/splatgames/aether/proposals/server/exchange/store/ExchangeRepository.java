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


package de.splatgames.aether.proposals.server.exchange.store;

import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormatCodec;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorRows;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores the exchange formats of projects, the files kept beside their proposals and the sync points of imports.
 *
 * <p>Every method runs in the caller's transaction. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ExchangeRepository {

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the repository.
     *
     * @param database the database
     * @throws NullPointerException if {@code database} is {@code null}
     */
    public ExchangeRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Finds the format a project's owner stored.
     *
     * @param project the project
     * @return the format, brought to the current version, or empty if none was stored
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public Optional<ExchangeFormat> findFormat(@NotNull final UUID project) {
        return this.database.sql("SELECT format, definition::text AS definition FROM exchange_format "
                        + "WHERE project_id = ?")
                .param(Objects.requireNonNull(project, "project"))
                .query((row, index) -> ExchangeFormatCodec.read(row.getString("definition"), row.getInt("format")))
                .optional();
    }

    /**
     * Stores a project's format, replacing the one before.
     *
     * @param project the project
     * @param format  the format, already checked
     * @param at      when
     * @param by      who
     * @throws NullPointerException if an argument is {@code null}
     */
    public void saveFormat(@NotNull final UUID project,
                           @NotNull final ExchangeFormat format,
                           @NotNull final Instant at,
                           @NotNull final Actor by) {
        this.database.sql("INSERT INTO exchange_format (project_id, format, definition, updated_at, updated_by, "
                        + "actor_kind, agent, agent_token) VALUES (?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (project_id) DO UPDATE SET format = excluded.format, "
                        + "definition = excluded.definition, updated_at = excluded.updated_at, "
                        + "updated_by = excluded.updated_by, actor_kind = excluded.actor_kind, "
                        + "agent = excluded.agent, agent_token = excluded.agent_token")
                .params(Objects.requireNonNull(project, "project"), ExchangeFormatCodec.FORMAT.current(),
                        ExchangeFormatCodec.write(format), Timestamp.from(at), by.person().value(),
                        by.kind().code(), by.agent(), by.token())
                .update();
    }

    /**
     * Returns who last stored a project's exchange format.
     *
     * @param project the project
     * @return who stored it, and whether an agent did it for them; empty if the project stores no format
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public Optional<Actor> formatAuthor(@NotNull final UUID project) {
        return this.database.sql("SELECT updated_by, actor_kind, agent, agent_token FROM exchange_format "
                        + "WHERE project_id = ?")
                .param(Objects.requireNonNull(project, "project"))
                .query((row, index) -> ActorRows.require(row, "updated_by", ""))
                .optional();
    }

    /**
     * Returns the files kept beside a project's proposals.
     *
     * @param project the project
     * @return the bytes by file name, sorted by name
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<String, byte[]> files(@NotNull final UUID project) {
        final TreeMap<String, byte[]> files = new TreeMap<>();
        this.database.sql("SELECT name, content FROM exchange_file WHERE project_id = ? ORDER BY name")
                .param(Objects.requireNonNull(project, "project"))
                .query((ResultSet row) -> {
                    files.put(row.getString("name"), row.getBytes("content"));
                });
        return Collections.unmodifiableSortedMap(files);
    }

    /**
     * Keeps a file beside a project's proposals, replacing the one of the same name.
     *
     * @param project the project
     * @param name    the plain file name
     * @param content the bytes
     * @param at      when
     * @param by      who
     * @throws NullPointerException if an argument is {@code null}
     */
    public void saveFile(@NotNull final UUID project,
                         @NotNull final String name,
                         @NotNull final byte[] content,
                         @NotNull final Instant at,
                         @NotNull final Actor by) {
        this.database.sql("INSERT INTO exchange_file (project_id, name, content, updated_at, updated_by, "
                        + "actor_kind, agent, agent_token) VALUES (?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (project_id, name) DO UPDATE SET content = excluded.content, "
                        + "updated_at = excluded.updated_at, updated_by = excluded.updated_by, "
                        + "actor_kind = excluded.actor_kind, agent = excluded.agent, agent_token = "
                        + "excluded.agent_token")
                .params(Objects.requireNonNull(project, "project"), Objects.requireNonNull(name, "name"),
                        Objects.requireNonNull(content, "content"), Timestamp.from(at), by.person().value(),
                        by.kind().code(), by.agent(), by.token())
                .update();
    }

    /**
     * Returns the sync points of a project's proposals.
     *
     * @param project the project
     * @return the points by proposal
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, SyncPoint> syncPoints(@NotNull final UUID project) {
        final Map<UUID, SyncPoint> points = new TreeMap<>();
        this.database.sql("SELECT s.proposal_id, s.file_name, s.file_sha256, s.revision, s.draft_version, s.state, "
                        + "s.synced_at FROM exchange_sync s JOIN proposal p ON p.id = s.proposal_id "
                        + "WHERE p.project_id = ?")
                .param(Objects.requireNonNull(project, "project"))
                .query((ResultSet row) -> {
                    final SyncPoint point = point(row);
                    points.put(point.proposal(), point);
                });
        return Collections.unmodifiableMap(points);
    }

    /**
     * Stores the sync point of a proposal, replacing the one before.
     *
     * @param point the point
     * @throws NullPointerException if {@code point} is {@code null}
     */
    public void saveSyncPoint(@NotNull final SyncPoint point) {
        this.database.sql("INSERT INTO exchange_sync (proposal_id, file_name, file_sha256, revision, draft_version, "
                        + "state, synced_at) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (proposal_id) DO UPDATE SET "
                        + "file_name = excluded.file_name, file_sha256 = excluded.file_sha256, "
                        + "revision = excluded.revision, draft_version = excluded.draft_version, "
                        + "state = excluded.state, synced_at = excluded.synced_at")
                .params(point.proposal(), point.fileName(), point.fileHash(), point.revision(), point.draftVersion(),
                        point.state(), Timestamp.from(point.at()))
                .update();
    }

    /**
     * Returns the known file texts of a project's proposals.
     *
     * @param project the project
     * @return the texts by proposal, each list ordered by the time it was recorded
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, List<KnownText>> knownTexts(@NotNull final UUID project) {
        final Map<UUID, List<KnownText>> known = new TreeMap<>();
        this.database.sql("SELECT b.proposal_id, b.file_sha256, b.file_text, b.revision, b.draft_version, b.state "
                        + "FROM exchange_base b JOIN proposal p ON p.id = b.proposal_id WHERE p.project_id = ? "
                        + "ORDER BY b.recorded_at, b.file_sha256")
                .param(Objects.requireNonNull(project, "project"))
                .query((ResultSet row) -> {
                    final KnownText text = new KnownText(row.getObject("proposal_id", UUID.class),
                            row.getString("file_sha256"), row.getString("file_text"), row.getInt("revision"),
                            row.getLong("draft_version"), row.getString("state"));
                    known.computeIfAbsent(text.proposal(), ignored -> new ArrayList<>()).add(text);
                });
        known.replaceAll((proposal, texts) -> List.copyOf(texts));
        return Collections.unmodifiableMap(known);
    }

    /**
     * Records file texts the server handed out or took in. A text already known for its proposal keeps its first
     * record, so recording the same text again writes nothing.
     *
     * @param texts the texts
     * @param at    when
     * @throws NullPointerException if an argument is {@code null}
     */
    public void rememberTexts(@NotNull final Collection<KnownText> texts, @NotNull final Instant at) {
        Objects.requireNonNull(at, "at");
        for (final KnownText text : Objects.requireNonNull(texts, "texts")) {
            this.database.sql("INSERT INTO exchange_base (proposal_id, file_sha256, file_text, revision, "
                            + "draft_version, state, recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?) "
                            + "ON CONFLICT (proposal_id, file_sha256) DO NOTHING")
                    .params(text.proposal(), text.fileHash(), text.text(), text.revision(), text.draftVersion(),
                            text.state(), Timestamp.from(at))
                    .update();
        }
    }

    /**
     * Raises the number the project's next proposal gets, so that it is above every imported number. The number never
     * goes down.
     *
     * @param project the project, locked by the caller
     * @param atLeast the lowest number the next proposal may get
     * @throws NullPointerException if {@code project} is {@code null}
     */
    public void raiseNextNumber(@NotNull final UUID project, final int atLeast) {
        this.database.sql("UPDATE project SET next_number = greatest(next_number, ?) WHERE id = ?")
                .params(atLeast, Objects.requireNonNull(project, "project")).update();
    }

    /**
     * Reads a sync point.
     *
     * @param row the row
     * @return the point
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static SyncPoint point(@NotNull final ResultSet row) throws SQLException {
        return new SyncPoint(row.getObject("proposal_id", UUID.class), row.getString("file_name"),
                row.getString("file_sha256"), row.getInt("revision"), row.getLong("draft_version"),
                row.getString("state"), row.getTimestamp("synced_at").toInstant());
    }
}
