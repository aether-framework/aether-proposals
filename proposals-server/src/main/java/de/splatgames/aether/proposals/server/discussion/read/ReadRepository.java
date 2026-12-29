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

package de.splatgames.aether.proposals.server.discussion.read;

import de.splatgames.aether.proposals.server.person.PersonId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores what each person has read of each discussion. A marker only moves forward; the database refuses to move it
 * back.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ReadRepository {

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
    public ReadRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Moves a person's marker forward to a post; a marker already further stays where it is. Two calls at the same
     * time leave the marker at the further of the two.
     *
     * @param discussion the discussion
     * @param person     the person
     * @param upTo       the number of the last post read
     * @param at         when
     * @return the marker's post number afterwards
     * @throws NullPointerException if an argument is {@code null}
     */
    public int mark(@NotNull final UUID discussion, @NotNull final PersonId person, final int upTo,
                    @NotNull final Instant at) {
        return this.database.sql("INSERT INTO discussion_read (discussion_id, person_id, last_seq, read_at) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT (discussion_id, person_id) DO UPDATE SET "
                        + "last_seq = GREATEST(discussion_read.last_seq, EXCLUDED.last_seq), "
                        + "read_at = EXCLUDED.read_at RETURNING last_seq")
                .params(Objects.requireNonNull(discussion, "discussion"), person.value(), upTo, Timestamp.from(at))
                .query(Integer.class).single();
    }

    /**
     * Returns a person's marker with the unread posts after it.
     *
     * @param discussion the discussion
     * @param person     the person
     * @param lastSeq    the number of the discussion's newest post
     * @return the marker
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ReadMarker marker(@NotNull final UUID discussion, @NotNull final PersonId person, final int lastSeq) {
        final int last = this.database.sql("SELECT coalesce((SELECT last_seq FROM discussion_read "
                        + "WHERE discussion_id = ? AND person_id = ?), 0)")
                .params(Objects.requireNonNull(discussion, "discussion"), person.value())
                .query(Integer.class).single();
        return this.database.sql("SELECT count(*) AS unread, min(seq) AS first FROM post WHERE discussion_id = ? "
                        + "AND seq > ? AND author_id <> ? AND hidden_at IS NULL")
                .params(discussion, last, person.value())
                .query((row, index) -> new ReadMarker(last, row.getInt("unread"),
                        row.getObject("first", Integer.class), lastSeq))
                .single();
    }
}
