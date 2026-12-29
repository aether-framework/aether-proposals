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

package de.splatgames.aether.proposals.server.discussion.post;

import de.splatgames.aether.proposals.server.discussion.anchor.Anchor;
import de.splatgames.aether.proposals.server.discussion.concern.Addressed;
import de.splatgames.aether.proposals.server.discussion.concern.Concern;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorRows;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores posts, their wordings and their moderation trace.
 *
 * <p>The database refuses to delete a post, to change its words without keeping them as a new wording first, and to
 * change or delete a wording or a moderation line; this class only ever adds. The class is thread-safe; every method
 * runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class PostRepository {

    /**
     * How the post a post quotes stands now: its author, its newest wording and whether it is hidden. Read beside the
     * post, so a page of posts needs no second query; the quoted post is found by its key, one index lookup each.
     */
    private static final String QUOTED_SOURCE = "(SELECT q.author_id FROM post q WHERE q.discussion_id = "
            + "post.discussion_id AND q.seq = post.quoted_seq) AS quoted_author, (SELECT q.version FROM post q WHERE "
            + "q.discussion_id = post.discussion_id AND q.seq = post.quoted_seq) AS quoted_now, (SELECT q.hidden_at "
            + "IS NOT NULL FROM post q WHERE q.discussion_id = post.discussion_id AND q.seq = post.quoted_seq) "
            + "AS quoted_hidden";

    /**
     * How the post a reply answers stands: its author, the wording the reply answers, its newest wording and whether
     * it is hidden. Read beside the post from the answered post's key and the kept wordings, one index lookup each.
     */
    private static final String REPLIED_SOURCE = "(SELECT a.author_id FROM post a WHERE a.discussion_id = "
            + "post.discussion_id AND a.seq = post.reply_to) AS replied_author, (SELECT v.body FROM post a JOIN "
            + "post_version v ON v.post_id = a.id AND v.version = post.reply_version WHERE a.discussion_id = "
            + "post.discussion_id AND a.seq = post.reply_to) AS replied_words, (SELECT a.version FROM post a WHERE "
            + "a.discussion_id = post.discussion_id AND a.seq = post.reply_to) AS replied_now, (SELECT a.hidden_at "
            + "IS NOT NULL FROM post a WHERE a.discussion_id = post.discussion_id AND a.seq = post.reply_to) "
            + "AS replied_hidden";

    /**
     * The columns of a post.
     */
    private static final String SELECT = "SELECT id, discussion_id, seq, kind, reply_to, author_id, actor_kind, agent, "
            + "agent_token, body, version, created_at, edited_at, after_decision, anchor_section, anchor_revision, "
            + "anchor_start, "
            + "anchor_end, anchor_quote, anchor_prefix, anchor_suffix, concern, concern_note, concern_revision, "
            + "concern_at, concern_by, concern_actor_kind, concern_agent, concern_agent_token, concern_decision, "
            + "addressed_in, addressed_note, addressed_by, addressed_actor_kind, addressed_agent, "
            + "addressed_agent_token, addressed_at, hidden_at, hidden_by, hidden_reason, quoted_seq, quoted_version, "
            + "quoted_excerpt, reply_version, " + QUOTED_SOURCE + ", " + REPLIED_SOURCE + " FROM post ";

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
    public PostRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Marks a post as the reason of a position, so the notifications tell it as the position and not as a plain
     * post.
     *
     * @param post   the post's id
     * @param stance the stance code of the position
     * @throws NullPointerException if an argument is {@code null}
     */
    public void markPosition(@NotNull final UUID post, @NotNull final String stance) {
        this.database.sql("INSERT INTO position_post (post_id, stance) VALUES (?, ?)")
                .params(Objects.requireNonNull(post, "post"), Objects.requireNonNull(stance, "stance")).update();
    }

    /**
     * Stores a new post and its first wording.
     *
     * @param post the post; its version must be 1
     * @throws NullPointerException     if {@code post} is {@code null}
     * @throws IllegalArgumentException if the post is not in its first wording
     */
    public void insert(@NotNull final Post post) {
        if (post.version() != 1) {
            throw new IllegalArgumentException("A new post starts with its first wording");
        }
        final Anchor anchor = post.anchor();
        final Concern concern = post.concern();
        final QuotedPost quoted = post.quotedPost();
        this.database.sql("INSERT INTO post (id, discussion_id, seq, kind, reply_to, author_id, actor_kind, agent, "
                        + "agent_token, body, version, created_at, after_decision, anchor_section, anchor_revision, "
                        + "anchor_start, "
                        + "anchor_end, anchor_quote, anchor_prefix, anchor_suffix, concern, concern_note, "
                        + "quoted_seq, quoted_version, quoted_excerpt, reply_version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(post.id(), post.discussion(), post.seq(), post.kind().code(), post.replyTo(),
                        post.author().person().value(), post.author().kind().code(), post.author().agent(),
                        post.author().token(), post.body(), Timestamp.from(post.createdAt()), post.afterDecision(),
                        anchor == null ? null : anchor.section(), anchor == null ? null : anchor.revision(),
                        anchor == null ? null : anchor.start(), anchor == null ? null : anchor.end(),
                        anchor == null ? null : anchor.quote(), anchor == null ? null : anchor.prefix(),
                        anchor == null ? null : anchor.suffix(), concern == null ? null : concern.state().code(),
                        concern == null ? null : concern.note(), quoted == null ? null : quoted.seq(),
                        quoted == null ? null : quoted.version(), quoted == null ? null : quoted.excerpt(),
                        post.replied() == null ? null : post.replied().version())
                .update();
        this.insertVersion(post.id(), new PostVersion(1, post.body(), post.createdAt(), post.author()));
    }

    /**
     * Stores a new wording of a post: first as a kept version, then as the post's words. The caller holds the post's
     * lock and has checked that {@code version} follows the post's current one.
     *
     * @param post    the identifier of the post
     * @param version the new wording
     * @throws NullPointerException if an argument is {@code null}
     */
    public void edit(@NotNull final UUID post, @NotNull final PostVersion version) {
        this.insertVersion(post, version);
        this.database.sql("UPDATE post SET body = ?, version = ?, edited_at = ? WHERE id = ?")
                .params(version.body(), version.version(), Timestamp.from(version.at()), post).update();
    }

    /**
     * Stores a wording.
     *
     * @param post    the identifier of the post
     * @param version the wording
     */
    private void insertVersion(@NotNull final UUID post, @NotNull final PostVersion version) {
        this.database.sql("INSERT INTO post_version (post_id, version, body, at, actor_id, actor_kind, agent, "
                        + "agent_token) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .params(post, version.version(), version.body(), Timestamp.from(version.at()),
                        version.actor().person().value(), version.actor().kind().code(), version.actor().agent(),
                        version.actor().token())
                .update();
    }

    /**
     * Returns a post by its number.
     *
     * @param discussion the discussion
     * @param seq        the number
     * @return the post, empty if there is none
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    public Optional<Post> find(@NotNull final UUID discussion, final int seq) {
        return this.database.sql(SELECT + "WHERE discussion_id = ? AND seq = ?")
                .params(Objects.requireNonNull(discussion, "discussion"), seq).query(PostRepository::row).optional();
    }

    /**
     * Returns a post by its number and locks it until the transaction ends.
     *
     * @param discussion the discussion
     * @param seq        the number
     * @return the post, empty if there is none
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    public Optional<Post> lock(@NotNull final UUID discussion, final int seq) {
        return this.database.sql(SELECT + "WHERE discussion_id = ? AND seq = ? FOR NO KEY UPDATE")
                .params(Objects.requireNonNull(discussion, "discussion"), seq).query(PostRepository::row).optional();
    }

    /**
     * Returns posts of a discussion in the order they were written.
     *
     * @param discussion the discussion
     * @param after      only posts with a higher number than this; 0 to start at the first
     * @param limit      the most posts to return
     * @return the posts
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Post> page(@NotNull final UUID discussion, final int after, final int limit) {
        return this.database.sql(SELECT + "WHERE discussion_id = ? AND seq > ? ORDER BY seq LIMIT ?")
                .params(Objects.requireNonNull(discussion, "discussion"), after, limit)
                .query(PostRepository::row).list();
    }

    /**
     * Returns posts of a discussion by their numbers.
     *
     * @param discussion the discussion
     * @param seqs       the numbers
     * @return the posts that exist, in order of their numbers
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Post> bySeq(@NotNull final UUID discussion, @NotNull final List<Integer> seqs) {
        if (seqs.isEmpty()) {
            return List.of();
        }
        return this.database.sql(SELECT + "WHERE discussion_id = ? AND seq = ANY (?) ORDER BY seq")
                .params(Objects.requireNonNull(discussion, "discussion"), seqs.toArray(Integer[]::new))
                .query(PostRepository::row).list();
    }

    /**
     * Locks the posts of a discussion with an open concern, so no concern can be resolved, hidden or answered while
     * a decision reads them.
     *
     * @param discussion the discussion
     * @return the posts with an open concern, hidden ones included, in order of their numbers
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Post> lockOpenConcerns(@NotNull final UUID discussion) {
        return this.database.sql(SELECT + "WHERE discussion_id = ? AND concern = 'open' ORDER BY seq "
                        + "FOR NO KEY UPDATE")
                .param(Objects.requireNonNull(discussion, "discussion")).query(PostRepository::row).list();
    }

    /**
     * Returns the posts of a discussion with a concern, open or settled.
     *
     * @param discussion the discussion
     * @return the posts, in order of their numbers
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Post> concerns(@NotNull final UUID discussion) {
        return this.database.sql(SELECT + "WHERE discussion_id = ? AND concern IS NOT NULL ORDER BY seq")
                .param(Objects.requireNonNull(discussion, "discussion")).query(PostRepository::row).list();
    }

    /**
     * Returns how many replies the top-level posts of a page have.
     *
     * @param discussion the discussion
     * @param seqs       the numbers of the top-level posts
     * @return the counts by post number; posts without replies are missing
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<Integer, Integer> replyCounts(@NotNull final UUID discussion,
                                                       @NotNull final List<Integer> seqs) {
        if (seqs.isEmpty()) {
            return Map.of();
        }
        final Map<Integer, Integer> counts = new HashMap<>();
        this.database.sql("SELECT reply_to, count(*) AS replies FROM post WHERE discussion_id = ? "
                        + "AND reply_to = ANY (?) GROUP BY reply_to")
                .params(Objects.requireNonNull(discussion, "discussion"), seqs.toArray(Integer[]::new))
                .query((row, index) -> counts.put(row.getInt("reply_to"), row.getInt("replies"))).list();
        return Map.copyOf(counts);
    }

    /**
     * Returns every wording of a post.
     *
     * @param post the identifier of the post
     * @return the wordings, oldest first
     * @throws NullPointerException if {@code post} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<PostVersion> versions(@NotNull final UUID post) {
        return this.database.sql("SELECT version, body, at, actor_id, actor_kind, agent, agent_token FROM post_version "
                        + "WHERE post_id = ? ORDER BY version")
                .param(Objects.requireNonNull(post, "post"))
                .query((row, index) -> new PostVersion(row.getInt("version"), row.getString("body"),
                        row.getTimestamp("at").toInstant(), actor(row, "actor_id"))).list();
    }

    /**
     * Hides a post and writes the line of its moderation trace.
     *
     * @param post  the identifier of the post, locked by the caller
     * @param entry the line; its action must be {@link ModerationEntry.Action#HIDDEN}
     * @throws NullPointerException if an argument is {@code null}
     */
    public void hide(@NotNull final UUID post, @NotNull final ModerationEntry entry) {
        this.trace(post, entry);
        this.database.sql("UPDATE post SET hidden_at = ?, hidden_by = ?, hidden_reason = ? WHERE id = ?")
                .params(Timestamp.from(entry.at()), entry.actor().person().value(), entry.reason(), post).update();
    }

    /**
     * Shows a hidden post again and writes the line of its moderation trace.
     *
     * @param post  the identifier of the post, locked by the caller
     * @param entry the line; its action must be {@link ModerationEntry.Action#RESTORED}
     * @throws NullPointerException if an argument is {@code null}
     */
    public void restore(@NotNull final UUID post, @NotNull final ModerationEntry entry) {
        this.trace(post, entry);
        this.database.sql("UPDATE post SET hidden_at = NULL, hidden_by = NULL, hidden_reason = NULL WHERE id = ?")
                .param(post).update();
    }

    /**
     * Writes a line of a moderation trace.
     *
     * @param post  the identifier of the post
     * @param entry the line
     */
    private void trace(@NotNull final UUID post, @NotNull final ModerationEntry entry) {
        this.database.sql("INSERT INTO post_moderation (post_id, seq, action, at, actor_id, actor_kind, agent, "
                        + "agent_token, reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(Objects.requireNonNull(post, "post"), entry.seq(), entry.action().code(),
                        Timestamp.from(entry.at()), entry.actor().person().value(), entry.actor().kind().code(),
                        entry.actor().agent(), entry.actor().token(), entry.reason())
                .update();
    }

    /**
     * Returns the moderation trace of a post.
     *
     * @param post the identifier of the post
     * @return the lines, oldest first
     * @throws NullPointerException if {@code post} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ModerationEntry> moderation(@NotNull final UUID post) {
        return this.database.sql("SELECT seq, action, at, actor_id, actor_kind, agent, agent_token, reason FROM "
                + "post_moderation "
                        + "WHERE post_id = ? ORDER BY seq")
                .param(Objects.requireNonNull(post, "post"))
                .query((row, index) -> new ModerationEntry(row.getInt("seq"),
                        ModerationEntry.Action.fromCode(row.getString("action")), row.getTimestamp("at").toInstant(),
                        actor(row, "actor_id"), row.getString("reason"))).list();
    }

    /**
     * Settles a concern.
     *
     * @param post    the identifier of the post, locked by the caller
     * @param concern the settled concern
     * @throws NullPointerException if an argument is {@code null}
     */
    public void settle(@NotNull final UUID post, @NotNull final Concern concern) {
        this.database.sql("UPDATE post SET concern = ?, concern_note = ?, concern_revision = ?, concern_at = ?, "
                        + "concern_by = ?, concern_actor_kind = ?, concern_agent = ?, concern_agent_token = ?, "
                        + "concern_decision = ? WHERE id = ?")
                .params(concern.state().code(), concern.note(), concern.revision(),
                        concern.at() == null ? null : Timestamp.from(concern.at()),
                        concern.by() == null ? null : concern.by().person().value(),
                        concern.by() == null ? null : concern.by().kind().code(),
                        concern.by() == null ? null : concern.by().agent(),
                        concern.by() == null ? null : concern.by().token(), concern.decision(),
                        Objects.requireNonNull(post, "post"))
                .update();
    }

    /**
     * Marks a post as answered in a version, and appends the mark to the post's marks. The post row carries only the
     * newest mark; the marks keep every earlier one with its note.
     *
     * @param post      the identifier of the post, locked by the caller
     * @param addressed the mark
     * @throws NullPointerException if an argument is {@code null}
     */
    public void address(@NotNull final UUID post, @NotNull final Addressed addressed) {
        Objects.requireNonNull(post, "post");
        this.database.sql("UPDATE post SET addressed_in = ?, addressed_note = ?, addressed_by = ?, "
                        + "addressed_actor_kind = ?, addressed_agent = ?, addressed_agent_token = ?, addressed_at = ? "
                        + "WHERE id = ?")
                .params(addressed.revision(), addressed.note(), addressed.by().person().value(),
                        addressed.by().kind().code(), addressed.by().agent(), addressed.by().token(),
                        Timestamp.from(addressed.at()), post)
                .update();
        this.database.sql("INSERT INTO post_addressed (post_id, seq, revision, note, at, actor_id, actor_kind, "
                        + "agent, agent_token) SELECT ?, coalesce(max(seq), 0) + 1, ?, ?, ?, ?, ?, ?, ? "
                        + "FROM post_addressed WHERE post_id = ?")
                .params(post, addressed.revision(), addressed.note(), Timestamp.from(addressed.at()),
                        addressed.by().person().value(), addressed.by().kind().code(), addressed.by().agent(),
                        addressed.by().token(), post)
                .update();
    }

    /**
     * Returns every "answered in version" mark of a post.
     *
     * @param post the identifier of the post
     * @return the marks, oldest first
     * @throws NullPointerException if {@code post} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Addressed> addressed(@NotNull final UUID post) {
        return this.database.sql("SELECT revision, note, at, actor_id, actor_kind, agent, agent_token FROM "
                + "post_addressed "
                        + "WHERE post_id = ? "
                        + "ORDER BY seq")
                .param(Objects.requireNonNull(post, "post"))
                .query((row, index) -> new Addressed(row.getInt("revision"), row.getString("note"),
                        ActorRows.require(row, "actor_id", ""), row.getTimestamp("at").toInstant()))
                .list();
    }

    /**
     * Maps a row.
     *
     * @param row   the row
     * @param index its number
     * @return the post
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Post row(@NotNull final ResultSet row, final int index) throws SQLException {
        final String section = row.getString("anchor_section");
        final Anchor anchor = section == null ? null : new Anchor(section, row.getInt("anchor_revision"),
                row.getInt("anchor_start"), row.getInt("anchor_end"), row.getString("anchor_quote"),
                row.getString("anchor_prefix"), row.getString("anchor_suffix"));
        final String state = row.getString("concern");
        final Concern concern = state == null ? null : new Concern(ConcernState.fromCode(state),
                Objects.requireNonNullElse(row.getString("concern_note"), ""),
                row.getObject("concern_revision", Integer.class), instant(row, "concern_at"),
                ActorRows.read(row, "concern_by", "concern_"), row.getObject("concern_decision", Integer.class));
        final Instant addressedAt = instant(row, "addressed_at");
        final Addressed addressed = addressedAt == null ? null : new Addressed(row.getInt("addressed_in"),
                Objects.requireNonNullElse(row.getString("addressed_note"), ""),
                ActorRows.require(row, "addressed_by", "addressed_"), addressedAt);
        final Instant hiddenAt = instant(row, "hidden_at");
        final Hidden hidden = hiddenAt == null ? null : new Hidden(hiddenAt,
                Objects.requireNonNull(person(row, "hidden_by")), row.getString("hidden_reason"));
        return new Post(row.getObject("id", UUID.class), row.getObject("discussion_id", UUID.class),
                row.getInt("seq"), PostKind.fromCode(row.getString("kind")),
                row.getObject("reply_to", Integer.class), actor(row, "author_id"), row.getString("body"),
                row.getInt("version"), row.getTimestamp("created_at").toInstant(), instant(row, "edited_at"),
                row.getBoolean("after_decision"), anchor, concern, addressed, hidden, quoted(row), replied(row));
    }

    /**
     * Reads the wording of the post a reply answers.
     *
     * @param row the row
     * @return the wording, or {@code null} if the post is no reply
     * @throws SQLException if a column cannot be read
     */
    @Nullable
    private static RepliedWording replied(@NotNull final ResultSet row) throws SQLException {
        final Integer version = row.getObject("reply_version", Integer.class);
        if (version == null) {
            return null;
        }
        return new RepliedWording(Objects.requireNonNull(person(row, "replied_author"), "replied_author"), version,
                Objects.requireNonNull(row.getString("replied_words"), "replied_words"), row.getInt("replied_now"),
                row.getBoolean("replied_hidden"));
    }

    /**
     * Reads what a post quotes of an earlier post.
     *
     * @param row the row
     * @return the quote, or {@code null} if the post quotes no post
     * @throws SQLException if a column cannot be read
     */
    @Nullable
    private static QuotedPost quoted(@NotNull final ResultSet row) throws SQLException {
        final Integer seq = row.getObject("quoted_seq", Integer.class);
        if (seq == null) {
            return null;
        }
        return new QuotedPost(seq, Objects.requireNonNull(person(row, "quoted_author"), "quoted_author"),
                row.getInt("quoted_version"), row.getString("quoted_excerpt"), row.getInt("quoted_now"),
                row.getBoolean("quoted_hidden"));
    }

    /**
     * Reads an actor from a person column and the {@code actor_kind}, {@code agent} and {@code agent_token} columns.
     *
     * @param row    the row
     * @param column the person column
     * @return the actor
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Actor actor(@NotNull final ResultSet row, @NotNull final String column) throws SQLException {
        return ActorRows.require(row, column, "");
    }

    /**
     * Reads a time that may be missing.
     *
     * @param row    the row
     * @param column the column
     * @return the time, or {@code null}
     * @throws SQLException if the column cannot be read
     */
    @Nullable
    private static Instant instant(@NotNull final ResultSet row, @NotNull final String column) throws SQLException {
        final Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    /**
     * Reads a person that may be missing.
     *
     * @param row    the row
     * @param column the column
     * @return the person, or {@code null}
     * @throws SQLException if the column cannot be read
     */
    @Nullable
    private static PersonId person(@NotNull final ResultSet row, @NotNull final String column) throws SQLException {
        final UUID value = row.getObject(column, UUID.class);
        return value == null ? null : new PersonId(value);
    }
}
