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

import static de.splatgames.aether.proposals.server.discussion.DiscussionRig.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The database itself refuses every write that would lose words of a post, a moderation line, a decision or a read
 * marker's progress, whatever code runs against it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PostTextIsKeptTest {

    /**
     * The database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Runs transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

    /**
     * The services.
     */
    private DiscussionRig rig;

    /**
     * A stored post.
     */
    private Post post;

    /**
     * Wires the services and writes one post.
     */
    @BeforeEach
    void start() {
        this.rig = new DiscussionRig(this.database, this.transactions, new TestClock(DiscussionRig.start()));
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of());
        this.post = this.rig.posts.create(OWNER, project.key(), this.rig.discussionOf(project, number), new NewPost(
                "Original words", null, null, false));
    }

    @Test
    @DisplayName("a post's words cannot be overwritten without a kept version")
    void overwrite() {
        assertThatThrownBy(() -> this.database.sql("UPDATE post SET body = 'gone' WHERE id = :id")
                .param("id", this.post.id()).update()).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> this.database.sql("UPDATE post SET body = 'gone', version = 2 WHERE id = :id")
                .param("id", this.post.id()).update()).isInstanceOf(DataAccessException.class);
        assertThat(this.body()).isEqualTo("Original words");
    }

    @Test
    @DisplayName("posts, their versions and discussions cannot be deleted")
    void delete() {
        assertThatThrownBy(() -> this.database.sql("DELETE FROM post_version WHERE post_id = :id")
                .param("id", this.post.id()).update()).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> this.database.sql("DELETE FROM post WHERE id = :id").param("id", this.post.id())
                .update()).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> this.database.sql("DELETE FROM discussion WHERE id = :id")
                .param("id", this.post.discussion()).update()).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> this.database.sql("UPDATE post_version SET body = 'x' WHERE post_id = :id")
                .param("id", this.post.id()).update()).isInstanceOf(DataAccessException.class);
        assertThat(this.body()).isEqualTo("Original words");
    }

    @Test
    @DisplayName("a read marker never moves back")
    void readMarker() {
        final UUID person = UUID.randomUUID();
        this.database.sql("INSERT INTO discussion_read (discussion_id, person_id, last_seq, read_at) "
                + "VALUES (:discussion, :person, 1, now())").param("discussion", this.post.discussion())
                .param("person", person).update();
        assertThatThrownBy(() -> this.database.sql("UPDATE discussion_read SET last_seq = 0 "
                + "WHERE person_id = :person").param("person", person).update())
                .isInstanceOf(DataAccessException.class);
    }

    /**
     * Reads the stored words of the post.
     *
     * @return the body
     */
    @NotNull
    private String body() {
        return this.database.sql("SELECT body FROM post WHERE id = :id").param("id", this.post.id())
                .query(String.class).single();
    }
}
