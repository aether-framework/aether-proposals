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


package de.splatgames.aether.proposals.server.search.view;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores the saved views.
 *
 * <p>Every method runs in the caller's transaction. {@link #lock} takes the person's lock in a project, which every
 * write takes first, so the checks of a write (name taken, limit, order) see every committed view.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class SavedViewRepository {

    /**
     * The columns of a view.
     */
    @NotNull
    private static final String COLUMNS = "number, name, query, position, version, created_at, updated_at";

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
    public SavedViewRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Takes the person's lock in a project until the transaction ends, creating the counter on first use.
     *
     * @param project the project
     * @param person  the person
     * @return the last number given so far
     * @throws NullPointerException if an argument is {@code null}
     */
    public int lock(@NotNull final UUID project, @NotNull final UUID person) {
        this.database.sql("INSERT INTO saved_view_counter (project_id, person_id, last_number) VALUES (?, ?, 0) "
                        + "ON CONFLICT DO NOTHING")
                .params(project, person).update();
        return this.database.sql("SELECT last_number FROM saved_view_counter WHERE project_id = ? AND person_id = ? "
                        + "FOR UPDATE")
                .params(project, person).query(Integer.class).single();
    }

    /**
     * Gives the next number; the caller holds the lock.
     *
     * @param project the project
     * @param person  the person
     * @return the new number, never given before
     * @throws NullPointerException if an argument is {@code null}
     */
    public int nextNumber(@NotNull final UUID project, @NotNull final UUID person) {
        return this.database.sql("UPDATE saved_view_counter SET last_number = last_number + 1 "
                        + "WHERE project_id = ? AND person_id = ? RETURNING last_number")
                .params(project, person).query(Integer.class).single();
    }

    /**
     * Lists a person's views in a project in tab order.
     *
     * @param project the project
     * @param person  the person
     * @return the views
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<SavedView> list(@NotNull final UUID project, @NotNull final UUID person) {
        return this.database.sql("SELECT " + COLUMNS + " FROM saved_view WHERE project_id = ? AND person_id = ? "
                        + "ORDER BY position, number")
                .params(project, person).query(SavedViewRepository::row).list();
    }

    /**
     * Finds a view.
     *
     * @param project the project
     * @param person  the person
     * @param number  the view's number
     * @return the view, empty if there is none
     * @throws NullPointerException if {@code project} or {@code person} is {@code null}
     */
    @NotNull
    public Optional<SavedView> find(@NotNull final UUID project, @NotNull final UUID person, final int number) {
        return this.database.sql("SELECT " + COLUMNS + " FROM saved_view WHERE project_id = ? AND person_id = ? "
                        + "AND number = ?")
                .params(project, person, number).query(SavedViewRepository::row).optional();
    }

    /**
     * Stores a new view.
     *
     * @param project the project
     * @param person  the person
     * @param view    the view
     * @throws NullPointerException if an argument is {@code null}
     */
    public void insert(@NotNull final UUID project, @NotNull final UUID person, @NotNull final SavedView view) {
        this.database.sql("INSERT INTO saved_view (project_id, person_id, number, name, query, position, version, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(project, person, view.number(), view.name(), view.query(), view.position(), view.version(),
                        Timestamp.from(view.createdAt()), Timestamp.from(view.updatedAt()))
                .update();
    }

    /**
     * Changes the name and the search of a view and raises its version.
     *
     * @param project the project
     * @param person  the person
     * @param number  the view's number
     * @param name    the new name
     * @param query   the new search
     * @param at      when
     * @return the changed view
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    public SavedView update(@NotNull final UUID project,
                            @NotNull final UUID person,
                            final int number,
                            @NotNull final String name,
                            @NotNull final String query,
                            @NotNull final Instant at) {
        return this.database.sql("UPDATE saved_view SET name = ?, query = ?, version = version + 1, updated_at = ? "
                        + "WHERE project_id = ? AND person_id = ? AND number = ? RETURNING " + COLUMNS)
                .params(name, query, Timestamp.from(at), project, person, number)
                .query(SavedViewRepository::row).single();
    }

    /**
     * Moves a view to a position without raising its version.
     *
     * @param project  the project
     * @param person   the person
     * @param number   the view's number
     * @param position the new position
     * @throws NullPointerException if {@code project} or {@code person} is {@code null}
     */
    public void move(@NotNull final UUID project, @NotNull final UUID person, final int number, final int position) {
        this.database.sql("UPDATE saved_view SET position = ? WHERE project_id = ? AND person_id = ? AND number = ?")
                .params(position, project, person, number).update();
    }

    /**
     * Deletes a view.
     *
     * @param project the project
     * @param person  the person
     * @param number  the view's number
     * @throws NullPointerException if {@code project} or {@code person} is {@code null}
     */
    public void delete(@NotNull final UUID project, @NotNull final UUID person, final int number) {
        this.database.sql("DELETE FROM saved_view WHERE project_id = ? AND person_id = ? AND number = ?")
                .params(project, person, number).update();
    }

    /**
     * Reads a view from a row.
     *
     * @param row   the row
     * @param index the row's index
     * @return the view
     * @throws java.sql.SQLException if the row cannot be read
     */
    @NotNull
    private static SavedView row(@NotNull final java.sql.ResultSet row, final int index) throws java.sql.SQLException {
        return new SavedView(row.getInt("number"), row.getString("name"), row.getString("query"),
                row.getInt("position"), row.getLong("version"), row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }
}
