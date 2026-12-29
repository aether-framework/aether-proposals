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


package de.splatgames.aether.proposals.server.proposal.workflow;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;

/**
 * What a trail entry records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TrailEntry
 */
public enum TrailKind {

    /**
     * The proposal was created: in the template's first state, or, when it was imported from a file, in the state
     * the file names (the entry's reason then names the file).
     */
    @JsonProperty("created")
    CREATED("created"),

    /**
     * A person (or an agent for them) moved the proposal to another state.
     */
    @JsonProperty("transition")
    TRANSITION("transition"),

    /**
     * A new template version renamed the state the proposal is in; the proposal did not move.
     */
    @JsonProperty("renamed")
    RENAMED("renamed"),

    /**
     * A person (or an agent for them) asked those who may make a state change to make it; the proposal did not move.
     * The entry's {@code from} is the state the proposal was in and its {@code to} the state asked for. The ask is
     * open until the proposal changes state or a {@link #ASK_DECLINED} entry for the same target follows; a new
     * published version leaves it open, so authors may improve the text while they wait.
     */
    @JsonProperty("asked")
    ASKED("asked"),

    /**
     * A person who may make the state change declined the open ask for it, with a reason; the proposal did not move.
     * The entry's {@code from} is the state the proposal is in and its {@code to} the state that was asked for. The
     * asker may ask again.
     */
    @JsonProperty("ask-declined")
    ASK_DECLINED("ask-declined"),

    /**
     * An import set the state its file names. The template's transition rules were not applied: the file records a
     * decision taken outside this server, and only the project's owner imports. The entry's reason names the file.
     */
    @JsonProperty("imported")
    IMPORTED("imported"),

    /**
     * A review round was opened in the proposal's discussion; the proposal did not move. {@code from} and {@code to}
     * are both the current state, the reason names the round, the version it reviews and its end date.
     */
    @JsonProperty("review-opened")
    REVIEW_OPENED("review-opened"),

    /**
     * The end date of an open review round was changed; the proposal did not move. {@code from} and {@code to} are
     * both the current state, the reason names the round, the old and the new end date and why it changed.
     */
    @JsonProperty("review-extended")
    REVIEW_EXTENDED("review-extended"),

    /**
     * The open review round was closed because the proposal left review by a state change that was no decision; the
     * entry follows the transition. {@code from} and {@code to} are both the new state, the reason names the round.
     */
    @JsonProperty("review-closed")
    REVIEW_CLOSED("review-closed");

    /**
     * Tells whether an entry of this kind moved the proposal into its {@code to} state: the creation and a
     * transition or an import. Asks, renames and review entries record something without a move.
     *
     * @return {@code true} for {@link #CREATED}, {@link #TRANSITION} and {@link #IMPORTED}
     */
    public boolean moves() {
        return this == CREATED || this == TRANSITION || this == IMPORTED;
    }

    /**
     * The name in the database and in JSON.
     */
    @NotNull
    private final String code;

    /**
     * Creates a constant.
     *
     * @param code the name in the database and in JSON
     */
    TrailKind(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in the database and in JSON.
     *
     * @return for example {@code transition}
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the kind with a stored name.
     *
     * @param code the name
     * @return the kind
     * @throws IllegalArgumentException if the name is unknown
     */
    @NotNull
    public static TrailKind fromCode(@NotNull final String code) {
        for (final TrailKind kind : values()) {
            if (kind.code.equals(code)) {
                return kind;
            }
        }
        throw new IllegalArgumentException("Unknown trail kind " + code);
    }
}
