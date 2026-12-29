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

package de.splatgames.aether.proposals.server.project.people;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Finds the names of the people who acted in a project.
 *
 * <p>A person acted in a project when the project names them (owner, decider, template author, decider change) or
 * when they wrote anything in it: a proposal, a version, a position, a trail entry, a topic, a post, an edit, a
 * moderation, a resolution, a review round or its extension. A reader who may read the project sees every one of
 * these people in its entries, so naming them tells nothing new; anybody else stays unnamed.
 *
 * <p>The readers and members of a project are known as well, from the moment they are added, to everybody the
 * project names: they work together, so they know one another. In a private project only the people it names read
 * it, so there every reader knows its members. The member list of a public project is not public: to an outsider a
 * member is named only once they acted.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ProjectPeople {

    /**
     * The most people one lookup names.
     */
    public static final int MAX_LOOKUP = 100;

    /**
     * The most people one suggestion names.
     */
    public static final int MAX_SUGGESTIONS = 20;

    /**
     * The longest beginning a suggestion searches for: the longest username.
     */
    public static final int MAX_PREFIX = 32;

    /**
     * The identifiers of everybody who acted in the project given as the only parameter, named {@code project}.
     */
    @NotNull
    private static final String ACTED = """
            SELECT owner_id AS id FROM project WHERE id = :project
            UNION SELECT person_id FROM project_decider WHERE project_id = :project
            UNION SELECT actor_id FROM project_decider_change WHERE project_id = :project
            UNION SELECT unnest(deciders) FROM project_decider_change WHERE project_id = :project
            UNION SELECT created_by FROM template_version WHERE project_id = :project
            UNION SELECT created_by FROM proposal WHERE project_id = :project
            UNION SELECT draft_updated_by FROM proposal WHERE project_id = :project
            UNION SELECT a.person_id FROM proposal_author a JOIN proposal p ON p.id = a.proposal_id
                WHERE p.project_id = :project
            UNION SELECT r.author_id FROM revision r JOIN proposal p ON p.id = r.proposal_id
                WHERE p.project_id = :project
            UNION SELECT o.person_id FROM proposal_position o JOIN proposal p ON p.id = o.proposal_id
                WHERE p.project_id = :project
            UNION SELECT t.actor_id FROM trail_entry t JOIN proposal p ON p.id = t.proposal_id
                WHERE p.project_id = :project
            UNION SELECT created_by FROM discussion WHERE project_id = :project
            UNION SELECT resolved_by FROM discussion WHERE project_id = :project AND resolved_by IS NOT NULL
            UNION SELECT unnest(ARRAY[po.author_id, po.concern_by, po.addressed_by, po.hidden_by]) FROM post po
                JOIN discussion d ON d.id = po.discussion_id WHERE d.project_id = :project
            UNION SELECT v.actor_id FROM post_version v JOIN post po ON po.id = v.post_id
                JOIN discussion d ON d.id = po.discussion_id WHERE d.project_id = :project
            UNION SELECT m.actor_id FROM post_moderation m JOIN post po ON po.id = m.post_id
                JOIN discussion d ON d.id = po.discussion_id WHERE d.project_id = :project
            UNION SELECT s.actor_id FROM post_addressed s JOIN post po ON po.id = s.post_id
                JOIN discussion d ON d.id = po.discussion_id WHERE d.project_id = :project
            UNION SELECT r.actor_id FROM discussion_resolution r JOIN discussion d ON d.id = r.discussion_id
                WHERE d.project_id = :project
            UNION SELECT r.opened_by FROM review_round r JOIN discussion d ON d.id = r.discussion_id
                WHERE d.project_id = :project
            UNION SELECT e.actor_id FROM review_extension e JOIN discussion d ON d.id = e.discussion_id
                WHERE d.project_id = :project
            """;

    /**
     * The identifiers of everybody the asker knows in the project named {@code project}: the people who acted in it,
     * and its members if the parameter {@code members} is {@code true}. The column {@code acted} tells which.
     */
    @NotNull
    private static final String KNOWN = "SELECT id, true AS acted FROM (" + ACTED + ") acted "
            + "UNION ALL SELECT person_id, false FROM project_member WHERE project_id = :project AND :members";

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
    public ProjectPeople(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Names the people among the given ones whom the reader knows in a project: who acted in it, and its members if
     * the reader knows them.
     *
     * <p>The caller checks that the reader may read the project, and says whether the reader knows its members: in
     * a private project every reader does, in a public one only the people it names. People the reader does not
     * know, and identifiers that name no account, are left out without a word.
     *
     * @param project the project's identifier
     * @param people  the people to name, at most {@value #MAX_LOOKUP}
     * @param members whether the reader knows the project's members
     * @return the names, ordered by identifier
     * @throws NullPointerException     if an argument is or holds {@code null}
     * @throws IllegalArgumentException if more than {@value #MAX_LOOKUP} people are asked for
     */
    @NotNull
    public List<PersonName> named(@NotNull final UUID project, @NotNull final Collection<UUID> people,
                                  final boolean members) {
        Objects.requireNonNull(project, "project");
        if (people.size() > MAX_LOOKUP) {
            throw new IllegalArgumentException("At most " + MAX_LOOKUP + " people per lookup");
        }
        if (people.isEmpty()) {
            return List.of();
        }
        return this.database.sql("SELECT a.id, a.username, a.display_name FROM account a "
                        + "WHERE a.id = ANY(CAST(:people AS uuid[])) AND a.id IN (SELECT id FROM (" + KNOWN + ") k) "
                        + "ORDER BY a.id")
                .param("project", project)
                .param("members", members)
                .param("people", people.stream().map(UUID::toString).toArray(String[]::new))
                .query((row, index) -> new PersonName(row.getObject("id", UUID.class), row.getString("username"),
                        row.getString("display_name")))
                .list();
    }

    /**
     * Suggests people of a project whose username or a word of whose display name begins with the given letters, for
     * the person writing a mention.
     *
     * <p>Only people the writer knows in the project (as for {@link #named(UUID, Collection, boolean)}) and whose
     * account is active are suggested, as only they can be named to the writer and only active accounts are
     * notified of a mention. Upper and lower case do not matter, and {@code %} and {@code _} are matched as
     * themselves. People whose username begins with the letters come first, then people who already took part, then
     * by username.
     *
     * @param project the project's identifier
     * @param prefix  the letters typed after the at sign, possibly empty
     * @param limit   the most people to return, 1 to {@value #MAX_SUGGESTIONS}
     * @param members whether the writer knows the project's members
     * @return the people found, at most {@code limit}
     * @throws NullPointerException     if {@code project} or {@code prefix} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is out of range or {@code prefix} is longer than
     *                                  {@value #MAX_PREFIX} characters
     */
    @NotNull
    public List<PersonName> suggest(@NotNull final UUID project, @NotNull final String prefix, final int limit,
                                    final boolean members) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(prefix, "prefix");
        if (limit < 1 || limit > MAX_SUGGESTIONS) {
            throw new IllegalArgumentException("The limit is 1 to " + MAX_SUGGESTIONS);
        }
        if (prefix.length() > MAX_PREFIX) {
            throw new IllegalArgumentException("At most " + MAX_PREFIX + " characters");
        }
        final String start = escape(prefix.toLowerCase(Locale.ROOT)) + "%";
        return this.database.sql("SELECT a.id, a.username, a.display_name FROM account a "
                        + "JOIN (SELECT id, bool_or(acted) AS acted FROM (" + KNOWN + ") k GROUP BY id) k "
                        + "ON k.id = a.id WHERE a.state = 'ACTIVE' "
                        + "AND (a.username LIKE :start ESCAPE '\\' OR lower(a.display_name) LIKE :start ESCAPE '\\' "
                        + "OR lower(a.display_name) LIKE :word ESCAPE '\\') "
                        + "ORDER BY (a.username LIKE :start ESCAPE '\\') DESC, k.acted DESC, a.username LIMIT :limit")
                .param("project", project)
                .param("members", members)
                .param("start", start)
                .param("word", "% " + start)
                .param("limit", limit)
                .query((row, index) -> new PersonName(row.getObject("id", UUID.class), row.getString("username"),
                        row.getString("display_name")))
                .list();
    }

    /**
     * Makes the wildcards of a {@code LIKE} pattern stand for themselves.
     *
     * @param text the text
     * @return the text with backslash, {@code %} and {@code _} escaped by a backslash
     */
    @NotNull
    private static String escape(@NotNull final String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
