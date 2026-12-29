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


package de.splatgames.aether.proposals.server.platform.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks that the database itself refuses to change history: published versions, the trail and template versions
 * cannot be updated, deleted or truncated, proposals cannot be deleted, truncated or renumbered, and a project's
 * counter never goes back. Each refusal must come from the history triggers, with their SQL state and message.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class HistoryIsImmutableTest {

    /**
     * The database of the test server.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Its transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

    /**
     * A project with one proposal that has one version and one state change.
     */
    private Project project;

    /**
     * Creates the history to attack.
     */
    @BeforeEach
    void history() {
        final ProposalRig rig = new ProposalRig(this.database, this.transactions,
                new TestClock(Instant.parse("2026-12-01T09:00:00Z")));
        final Actor owner = Actor.person(new PersonId(UUID.randomUUID()));
        this.project = rig.projects.create(owner, new NewProject(ProposalRig.uniqueKey("history"), "History",
                Visibility.PUBLIC, "H", 3, Set.of(), Preset.SIMPLE.definition()));
        rig.projects.setDeciders(owner, this.project.key(), Set.of(owner.person()));
        rig.proposals.create(owner, this.project.key(), "Old", null);
        rig.proposals.publish(owner, this.project.key(), 1, 1, "");
        rig.decide(owner, this.project.key(), 1, "draft", "withdrawn", "Dropped");
    }

    /**
     * The SQL state of {@code restrict_violation}, which the database's history triggers raise.
     */
    private static final String RESTRICT_VIOLATION = "23001";

    /**
     * Runs a statement that must be refused by a history trigger, inside a transaction that is rolled back whatever
     * happens, so that even a statement the database wrongly allowed leaves nothing changed.
     *
     * @param sql      the statement
     * @param message  what the refusal says
     * @param argument the project the statement aims at, or {@code null} for none
     */
    private void refused(@NotNull final String sql, @NotNull final String message, @Nullable final Object argument) {
        final Throwable thrown = catchThrowable(() -> this.transactions.executeWithoutResult(status -> {
            status.setRollbackOnly();
            final JdbcClient.StatementSpec statement = this.database.sql(sql);
            (argument == null ? statement : statement.param(argument)).update();
        }));
        assertThat(thrown).as(sql).isInstanceOf(DataAccessException.class);
        SQLException cause = null;
        for (Throwable step = thrown; step != null; step = step.getCause()) {
            if (step instanceof final SQLException found) {
                cause = found;
            }
        }
        final SQLException root = Objects.requireNonNull(cause, sql);
        assertThat(root.getSQLState()).as(sql).isEqualTo(RESTRICT_VIOLATION);
        assertThat(root.getMessage()).as(sql).contains(message);
    }

    /**
     * Every table whose rows the database keeps against truncation, one case each below.
     */
    private static final Set<String> KEPT = Set.of("template_version", "proposal", "revision", "trail_entry",
            "review_extension", "decision", "discussion", "post", "post_version", "post_moderation",
            "discussion_resolution", "post_addressed", "project_decider_change");

    @Test
    @DisplayName("every table with a truncation guard is named in the cases below, and none is missing")
    void keptTablesListed() {
        final Set<String> guarded = Set.copyOf(this.database.sql("SELECT DISTINCT c.relname FROM pg_trigger t "
                        + "JOIN pg_class c ON c.oid = t.tgrelid JOIN pg_proc p ON p.oid = t.tgfoid "
                        + "WHERE NOT t.tgisinternal AND (t.tgtype & 32) <> 0 AND p.proname = 'refuse_history_change'")
                .query(String.class).list());
        assertThat(guarded).isEqualTo(KEPT);
    }

    @ParameterizedTest(name = "TRUNCATE {0}")
    @ValueSource(strings = {"template_version", "proposal", "revision", "trail_entry", "review_extension", "decision",
            "discussion", "post", "post_version", "post_moderation", "discussion_resolution", "post_addressed",
            "project_decider_change"})
    @DisplayName("each kept table refuses a truncation by its own guard")
    void truncation(@NotNull final String table) {
        assertThat(KEPT).contains(table);
        this.refused("TRUNCATE " + table + " CASCADE", "rows of " + table + " are never changed or deleted", null);
    }

    @Test
    @DisplayName("a published version cannot be changed, deleted or truncated")
    void revisions() {
        this.refused("UPDATE revision SET message = 'forged' WHERE proposal_id IN (SELECT id FROM proposal WHERE "
                + "project_id = ?)", "rows of revision are never changed or deleted", this.project.id());
        this.refused("DELETE FROM revision WHERE proposal_id IN (SELECT id FROM proposal WHERE project_id = ?)",
                "rows of revision are never changed or deleted", this.project.id());
        this.refused("TRUNCATE revision, proposal_position, decision", "rows of revision are never changed or deleted",
                null);
    }

    @Test
    @DisplayName("a trail entry cannot be changed, deleted or truncated")
    void trail() {
        this.refused("UPDATE trail_entry SET reason = 'forged' WHERE proposal_id IN (SELECT id FROM proposal WHERE "
                + "project_id = ?)", "rows of trail_entry are never changed or deleted", this.project.id());
        this.refused("DELETE FROM trail_entry WHERE proposal_id IN (SELECT id FROM proposal WHERE project_id = ?)",
                "rows of trail_entry are never changed or deleted", this.project.id());
        this.refused("TRUNCATE trail_entry, review_extension, decision",
                "rows of trail_entry are never changed or deleted", null);
    }

    @Test
    @DisplayName("a template version cannot be changed, deleted or truncated")
    void templates() {
        this.refused("UPDATE template_version SET changes = '[]' WHERE project_id = ?",
                "rows of template_version are never changed or deleted", this.project.id());
        this.refused("DELETE FROM template_version WHERE project_id = ?",
                "rows of template_version are never changed or deleted", this.project.id());
        this.refused("TRUNCATE template_version, project_decider, project_decider_change, project, proposal, "
                + "proposal_author, revision, "
                + "proposal_position, trail_entry, exchange_format, exchange_file, exchange_sync, exchange_base, "
                + "discussion_numbering, discussion, post, post_version, post_moderation, review_round, "
                + "review_extension, decision, discussion_read, discussion_resolution, post_addressed, "
                + "position_post, notification_subscription, notification_entry, notification_counted, "
                + "proposal_search, proposal_seen, "
                + "saved_view_counter, saved_view, default_project, project_member, invitation",
                "are never changed or deleted", null);
    }

    @Test
    @DisplayName("a change of the deciders cannot be changed, deleted or truncated")
    void deciderChanges() {
        assertThat(this.database.sql("SELECT count(*) FROM project_decider_change WHERE project_id = ?")
                .param(this.project.id()).query(Integer.class).single()).isEqualTo(1);
        this.refused("UPDATE project_decider_change SET deciders = '{}' WHERE project_id = ?",
                "rows of project_decider_change are never changed or deleted", this.project.id());
        this.refused("DELETE FROM project_decider_change WHERE project_id = ?",
                "rows of project_decider_change are never changed or deleted", this.project.id());
    }

    @Test
    @DisplayName("a proposal cannot be deleted, truncated or renumbered, and the counter never goes back")
    void numbers() {
        this.refused("DELETE FROM proposal WHERE project_id = ?", "rows of proposal are never changed or deleted",
                this.project.id());
        this.refused("TRUNCATE proposal, proposal_author, revision, proposal_position, trail_entry, exchange_sync, "
                + "exchange_base, "
                + "discussion, post, post_version, post_moderation, review_round, review_extension, decision, "
                + "discussion_read, discussion_resolution, post_addressed, position_post, proposal_search, "
                + "proposal_seen",
                "are never changed or deleted", null);
        this.refused("UPDATE proposal SET number = 99 WHERE project_id = ?",
                "rows of proposal are never changed or deleted", this.project.id());
        this.refused("UPDATE project SET next_number = 1 WHERE id = ?",
                "the proposal numbers of a project are never given again", this.project.id());
        assertThat(this.database.sql("SELECT next_number FROM project WHERE id = ?").param(this.project.id())
                .query(Integer.class).single()).isEqualTo(2);
        assertThat(this.database.sql("SELECT count(*) FROM trail_entry WHERE proposal_id IN (SELECT id FROM proposal "
                + "WHERE project_id = ?)").param(this.project.id()).query(Integer.class).single()).isEqualTo(2);
    }
}
