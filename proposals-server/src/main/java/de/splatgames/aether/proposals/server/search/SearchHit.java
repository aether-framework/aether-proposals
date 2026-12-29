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


package de.splatgames.aether.proposals.server.search;

import com.fasterxml.jackson.annotation.JsonProperty;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.template.StateKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A proposal a search found, with what a list row and its preview show.
 *
 * @param number         the number in the project
 * @param displayNumber  the number as readers see it
 * @param title          the title
 * @param titleMarks     where the searched words occur in the title
 * @param state          the key of the current state
 * @param stateName      its name
 * @param stateKind      its kind
 * @param group          the key of the group, or {@code null}
 * @param groupName      the group's name, or {@code null}
 * @param fields         the header fields with a value
 * @param authors        the authors in the order they joined
 * @param activityAt     the last activity: a change, a new version, a state change or a post
 * @param decidedAt      when it was decided, or {@code null} while it is not
 * @param stateEnteredAt when it entered its state
 * @param lead           the start of its first section as plain text, empty if it has none
 * @param snippet        the text around the first match of the words searched for, or {@code null}
 * @param match          why it matched
 * @param talk           how its discussion stands: posts, open concerns and what is new for the reader
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "SearchHit", description = "A proposal a search found, with what a list row and its preview show.")
public record SearchHit(
        @Schema(description = "The number in the project.", example = "4") int number,
        @Schema(description = "The number as readers see it.", example = "XIP-0004") @NotNull String displayNumber,
        @Schema(description = "The title of the newest version, or of the draft before the first version.")
        @NotNull String title,
        @Schema(description = "Where the searched words occur in the title.")
        @NotNull @Unmodifiable List<Mark> titleMarks,
        @Schema(description = "The key of the current state.", example = "review") @NotNull String state,
        @Schema(description = "The name of the current state.", example = "Review") @NotNull String stateName,
        @Schema(description = "What the current state means.") @NotNull StateKind stateKind,
        @Schema(description = "The key of the group, or null.", example = "kabuki") @Nullable String group,
        @Schema(description = "The group's name, or null.", example = "Kabuki") @Nullable String groupName,
        @Schema(description = "The header fields with a value, by key.")
        @NotNull @Unmodifiable Map<String, String> fields,
        @Schema(description = "The authors in the order they joined.") @NotNull @Unmodifiable List<PersonId> authors,
        @Schema(description = "The last activity: a change, a new version, a state change or a post.")
        @NotNull Instant activityAt,
        @Schema(description = "When it was decided, or null while it is not.") @Nullable Instant decidedAt,
        @Schema(description = "When it entered its current state.") @NotNull Instant stateEnteredAt,
        @Schema(description = "The start of its first section as plain text, empty if it has none.")
        @NotNull String lead,
        @Schema(description = "The text around the first match of the words searched for; null without words or "
                + "when they matched only the title or a header field.") @Nullable Snippet snippet,
        @Schema(description = "Why it matched.") @NotNull Match match,
        @Schema(description = "How its discussion stands: posts, open concerns and what is new for the reader.")
        @NotNull Talk talk) {

    /**
     * Copies the collections.
     *
     * @param number         the number
     * @param displayNumber  the number as readers see it
     * @param title          the title
     * @param titleMarks     where the searched words occur in the title
     * @param state          the state key
     * @param stateName      its name
     * @param stateKind      its kind
     * @param group          the group key, or {@code null}
     * @param groupName      the group's name, or {@code null}
     * @param fields         the header fields
     * @param authors        the authors
     * @param activityAt     the last activity
     * @param decidedAt      when it was decided, or {@code null}
     * @param stateEnteredAt when it entered its state
     * @param lead           the start of its first section
     * @param snippet        the text around the first match, or {@code null}
     * @param match          why it matched
     * @param talk           how its discussion stands
     * @throws NullPointerException if a required argument or an element is {@code null}
     */
    public SearchHit {
        Objects.requireNonNull(displayNumber, "displayNumber");
        Objects.requireNonNull(title, "title");
        titleMarks = List.copyOf(titleMarks);
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(stateName, "stateName");
        Objects.requireNonNull(stateKind, "stateKind");
        fields = Map.copyOf(fields);
        authors = List.copyOf(authors);
        Objects.requireNonNull(activityAt, "activityAt");
        Objects.requireNonNull(stateEnteredAt, "stateEnteredAt");
        Objects.requireNonNull(lead, "lead");
        Objects.requireNonNull(match, "match");
        Objects.requireNonNull(talk, "talk");
    }

    /**
     * Returns this result with another state of its discussion.
     *
     * @param other how its discussion stands
     * @return the result with {@code other}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    public SearchHit withTalk(@NotNull final Talk other) {
        return new SearchHit(this.number, this.displayNumber, this.title, this.titleMarks, this.state,
                this.stateName, this.stateKind, this.group, this.groupName, this.fields, this.authors,
                this.activityAt, this.decidedAt, this.stateEnteredAt, this.lead, this.snippet, this.match, other);
    }

    /**
     * How the discussion of a found proposal stands, for the list row: hidden posts are not counted.
     *
     * @param posts        how many visible posts it holds
     * @param openConcerns how many of them raise a concern that is still open
     * @param unread       how many posts by others came after the reader last read it; {@code null} for a reader
     *                     who is not signed in
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SearchTalk", description = "How the discussion of a found proposal stands; hidden posts are "
            + "not counted.")
    public record Talk(
            @Schema(description = "How many visible posts it holds.", example = "7") int posts,
            @Schema(description = "How many posts raise a concern that is still open.", example = "1")
            int openConcerns,
            @Schema(description = "How many posts by others came after the reader last read it; null for a reader "
                    + "who is not signed in.", example = "2") @Nullable Integer unread) {

        /**
         * A discussion without posts, for a reader who is not signed in.
         */
        public static final Talk NONE = new Talk(0, 0, null);

        /**
         * Checks the counts.
         *
         * @param posts        how many visible posts
         * @param openConcerns how many open concerns
         * @param unread       how many unread posts, or {@code null}
         * @throws IllegalArgumentException if a count is negative or larger than the posts
         */
        public Talk {
            if (posts < 0 || openConcerns < 0 || openConcerns > posts
                    || (unread != null && (unread < 0 || unread > posts))) {
                throw new IllegalArgumentException("Impossible discussion counts: " + posts + " posts, "
                        + openConcerns + " open concerns, " + unread + " unread");
            }
        }
    }

    /**
     * Why a proposal matched a search.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SearchMatch", description = "Why a proposal matched a search.")
    public enum Match {

        /**
         * Its number is the number searched for.
         */
        @JsonProperty("number")
        NUMBER,

        /**
         * Its number starts with the number searched for.
         */
        @JsonProperty("number-prefix")
        NUMBER_PREFIX,

        /**
         * The words searched for occur in it.
         */
        @JsonProperty("text")
        TEXT,

        /**
         * The search has no words; it matched the filters.
         */
        @JsonProperty("filters")
        FILTERS
    }
}
