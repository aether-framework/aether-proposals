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

package de.splatgames.aether.proposals.server.person;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads an {@link Actor} from the columns a table stores it in.
 *
 * <p>A table stores an actor as a person column plus three marker columns that share a prefix:
 * {@code <prefix>actor_kind}, {@code <prefix>agent} and {@code <prefix>agent_token}. A row written before its table
 * kept the kind has none; it reads as the named person acting themself.
 *
 * <p>Thread safety: stateless; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ActorRows {

    /**
     * Not instantiable.
     */
    private ActorRows() {
    }

    /**
     * Reads the actor of the current row.
     *
     * @param row    the row
     * @param person the name of the person column
     * @param prefix what the names of the marker columns start with, often empty
     * @return the actor, or {@code null} if the person column is {@code null}
     * @throws NullPointerException     if an argument is {@code null}
     * @throws SQLException             if a column cannot be read
     * @throws IllegalArgumentException if the stored parts do not form an actor
     */
    @Nullable
    public static Actor read(@NotNull final ResultSet row, @NotNull final String person, @NotNull final String prefix)
            throws SQLException {
        Objects.requireNonNull(row, "row");
        Objects.requireNonNull(prefix, "prefix");
        final UUID id = row.getObject(Objects.requireNonNull(person, "person"), UUID.class);
        if (id == null) {
            return null;
        }
        final String kind = row.getString(prefix + "actor_kind");
        if (kind == null) {
            return Actor.person(new PersonId(id));
        }
        return Actor.stored(new PersonId(id), kind, row.getString(prefix + "agent"),
                row.getObject(prefix + "agent_token", UUID.class));
    }

    /**
     * Reads the actor of the current row, whose person column is never {@code null}.
     *
     * @param row    the row
     * @param person the name of the person column
     * @param prefix what the names of the marker columns start with, often empty
     * @return the actor
     * @throws NullPointerException     if an argument is {@code null}
     * @throws SQLException             if a column cannot be read
     * @throws IllegalStateException    if the person column is {@code null}
     * @throws IllegalArgumentException if the stored parts do not form an actor
     */
    @NotNull
    public static Actor require(@NotNull final ResultSet row, @NotNull final String person,
                                @NotNull final String prefix) throws SQLException {
        final Actor actor = read(row, person, prefix);
        if (actor == null) {
            throw new IllegalStateException("The column " + person + " is null");
        }
        return actor;
    }
}
