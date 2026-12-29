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

import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionPermissions;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRequest;
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A permission taken away between the first check and the write is noticed inside the transaction, on the locked
 * rows, and the write leaves nothing behind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DiscussionRecheckTest {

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
     * The permission double.
     */
    private Revoking permissions;

    /**
     * The services.
     */
    private DiscussionRig rig;

    /**
     * Wires the services.
     */
    @BeforeEach
    void start() {
        this.permissions = new Revoking();
        this.rig = new DiscussionRig(this.database, this.transactions, new TestClock(DiscussionRig.start()),
                this.permissions);
    }

    @Test
    @DisplayName("a post whose permission is revoked after the first check is not stored")
    void post() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of());
        final int talk = this.rig.discussionOf(project, number);
        this.permissions.revokeAfter(DiscussionAction.POST, 1);
        assertThatThrownBy(() -> this.rig.posts.create(DiscussionRig.someone(), project.key(), talk, new NewPost("Hi",
                null, null, false))).isInstanceOf(ApiException.class);
        this.permissions.restore();
        assertThat(this.rig.discussions.get(OWNER, project.key(), talk).discussion().lastSeq()).isZero();
        assertThat(this.rig.events).isEmpty();
    }

    @Test
    @DisplayName("a decision whose permission is revoked inside the transaction changes no state")
    void decision() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of());
        this.permissions.revokeAfter(DiscussionAction.POST, 1);
        assertThatThrownBy(() -> this.rig.decisions.decide(OWNER, project.key(), number, new DecisionRequest("review",
                "accepted", 1, "Agreed.", List.of()))).isInstanceOf(ApiException.class);
        this.permissions.restore();
        assertThat(this.rig.core.proposalRows.find(project.id(), number).orElseThrow().state()).isEqualTo("review");
        assertThat(this.rig.decisions.list(OWNER, project.key(), number)).isEmpty();
    }

    @Test
    @DisplayName("hiding with a moderation right revoked inside the transaction leaves the post visible")
    void moderation() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of());
        final int talk = this.rig.discussionOf(project, number);
        final Post post = this.rig.posts.create(DiscussionRig.someone(), project.key(), talk, new NewPost("Text",
                null, null, false));
        this.permissions.revokeAfter(DiscussionAction.MODERATE, 1);
        assertThatThrownBy(() -> this.rig.posts.hide(OWNER, project.key(), talk, post.seq(), "Spam"))
                .isInstanceOf(ApiException.class);
        this.permissions.restore();
        assertThat(this.rig.posts.get(OWNER, project.key(), talk, post.seq()).post().hidden()).isNull();
    }

    @Test
    @DisplayName("someone who may not read a project's discussions does not learn that they exist")
    void readRevoked() {
        final Project project = this.rig.project(Preset.SIMPLE.definition());
        final int number = this.rig.proposalInReview(project, Map.of());
        final int talk = this.rig.discussionOf(project, number);
        this.permissions.revokeAfter(DiscussionAction.READ, 0);
        assertThatThrownBy(() -> this.rig.discussions.get(DiscussionRig.someone(), project.key(), talk))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.status().value())
                        .isEqualTo(404));
    }

    /**
     * Permissions that allow everything until one action is revoked after a number of passing checks.
     */
    private static final class Revoking implements DiscussionPermissions {

        /**
         * The action that gets revoked, or {@code null}.
         */
        @Nullable
        private DiscussionAction revoked;

        /**
         * How many more checks of the action pass.
         */
        private int passing;

        /**
         * Creates the double, allowing everything.
         */
        Revoking() {
        }

        /**
         * Revokes an action after a number of passing checks.
         *
         * @param action the action
         * @param checks how many checks still pass
         */
        synchronized void revokeAfter(@NotNull final DiscussionAction action, final int checks) {
            this.revoked = action;
            this.passing = checks;
        }

        /**
         * Allows everything again.
         */
        synchronized void restore() {
            this.revoked = null;
        }

        /**
         * Allows the action unless it is revoked and its passing checks are used up.
         *
         * @param actor   who asks
         * @param action  the action
         * @param project the project
         * @return whether it is allowed
         */
        @Override
        public synchronized boolean allows(@Nullable final Actor actor, @NotNull final DiscussionAction action,
                                           @NotNull final Project project) {
            if (action != this.revoked) {
                return true;
            }
            return this.passing-- > 0;
        }
    }
}
