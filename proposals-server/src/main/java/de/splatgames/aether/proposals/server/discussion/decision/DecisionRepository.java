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

package de.splatgames.aether.proposals.server.discussion.decision;

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.position.Stance;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Stores decisions. The database refuses to change or delete one.
 *
 * <p>The class is thread-safe; every method runs in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class DecisionRepository {

    /**
     * Writes and reads the answers.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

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
    public DecisionRepository(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Stores a decision.
     *
     * @param decision the decision
     * @param proposal the proposal it decides
     * @throws NullPointerException if an argument is {@code null}
     */
    public void insert(@NotNull final Decision decision, @NotNull final UUID proposal) {
        final ArrayNode answers = JsonNodeFactory.instance.arrayNode();
        for (final DecisionAnswer answer : decision.answers()) {
            final ObjectNode node = answers.addObject().put("person", answer.person().toString())
                    .put("answer", answer.answer());
            if (answer.post() != null) {
                node.put("post", answer.post().intValue()).put("postVersion",
                        Objects.requireNonNull(answer.postVersion()).intValue());
            }
            if (answer.stance() != null) {
                node.put("stance", answer.stance().code()).put("revision",
                        Objects.requireNonNull(answer.revision()).intValue());
            }
        }
        this.database.sql("INSERT INTO decision (discussion_id, post_seq, proposal_id, trail_seq, from_state, "
                        + "to_state, revision, reviewed, outcome, reason, answers) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))")
                .params(decision.discussion(), decision.postSeq(), Objects.requireNonNull(proposal, "proposal"),
                        decision.trailSeq(), decision.from(), decision.to(),
                        decision.revision() == 0 ? null : decision.revision(),
                        decision.reviewed(), decision.outcome(), decision.reason(),
                        JSON.writeValueAsString(answers))
                .update();
    }

    /**
     * Returns the decisions of a discussion.
     *
     * @param discussion the discussion
     * @return the decisions, oldest first
     * @throws NullPointerException if {@code discussion} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Decision> list(@NotNull final UUID discussion) {
        return this.database.sql("SELECT discussion_id, post_seq, trail_seq, from_state, to_state, revision, "
                        + "reviewed, outcome, reason, answers::text AS answers FROM decision "
                        + "WHERE discussion_id = ? ORDER BY post_seq")
                .param(Objects.requireNonNull(discussion, "discussion")).query(DecisionRepository::row).list();
    }

    /**
     * Maps a row.
     *
     * @param row   the row
     * @param index its number
     * @return the decision
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Decision row(@NotNull final ResultSet row, final int index) throws SQLException {
        final List<DecisionAnswer> answers = new ArrayList<>();
        for (final JsonNode node : JSON.readTree(row.getString("answers"))) {
            answers.add(new DecisionAnswer(node.has("post") ? node.path("post").asInt() : null,
                    node.has("post") ? node.path("postVersion").asInt() : null,
                    PersonId.parse(node.path("person").asString()),
                    node.has("stance") ? Stance.fromCode(node.path("stance").asString()) : null,
                    node.has("revision") ? node.path("revision").asInt() : null, node.path("answer").asString()));
        }
        return new Decision(row.getObject("discussion_id", UUID.class), row.getInt("post_seq"),
                row.getInt("trail_seq"), row.getString("from_state"), row.getString("to_state"),
                row.getInt("revision"), row.getString("reviewed"), row.getString("outcome"), row.getString("reason"),
                answers);
    }
}
