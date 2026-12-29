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

package de.splatgames.aether.proposals.server.discussion.event;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Something that happened in a discussion, published as a Spring application event after the transaction that caused
 * it committed. Nothing is delivered here; listeners decide whom to tell.
 *
 * <p>Every event names the project, the discussion and the post it is about, so a listener can build a link without
 * reading the database. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface DiscussionEvent {

    /**
     * Returns the key of the project.
     *
     * @return the project key
     */
    @NotNull
    String project();

    /**
     * Returns the number of the discussion.
     *
     * @return the discussion number
     */
    int discussion();

    /**
     * Returns the number of the proposal the discussion belongs to.
     *
     * @return the proposal number, or {@code null} for a general topic
     */
    @Nullable
    Integer proposal();

    /**
     * Returns the number of the post the event is about.
     *
     * @return the post number
     */
    int post();

    /**
     * Returns who caused the event.
     *
     * @return the actor
     */
    @NotNull
    Actor actor();

    /**
     * Returns when it happened.
     *
     * @return the time
     */
    @NotNull
    Instant at();

    /**
     * A post was written.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null}
     * @param post       the post number
     * @param actor      the author
     * @param at         when
     * @param postId     the identifier of the post
     * @param replyTo    the number of the post it answers, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PostCreated(@NotNull String project, int discussion, @Nullable Integer proposal, int post,
                       @NotNull Actor actor, @NotNull Instant at, @NotNull UUID postId, @Nullable Integer replyTo)
            implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number, or {@code null}
         * @param post       the post number
         * @param actor      the author
         * @param at         when
         * @param postId     the identifier of the post
         * @param replyTo    the number of the post it answers, or {@code null}
         * @throws NullPointerException if a required argument is {@code null}
         */
        public PostCreated {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(postId, "postId");
        }
    }

    /**
     * A post names someone with {@code @username}. Published once per name and post wording that newly names it.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null}
     * @param post       the post number
     * @param actor      who wrote the mention
     * @param at         when
     * @param username   the name as written, in lower case
     * @param person     the person with that name, or {@code null} if no account has it, the account may not read the
     *                   project, or none could be looked up
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Mentioned(@NotNull String project, int discussion, @Nullable Integer proposal, int post,
                     @NotNull Actor actor, @NotNull Instant at, @NotNull String username,
                     @Nullable PersonId person) implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number, or {@code null}
         * @param post       the post number
         * @param actor      who wrote the mention
         * @param at         when
         * @param username   the name as written, in lower case
         * @param person     the person with that name, or {@code null} if no account has it, the account may not read
         *                   the project, or none could be looked up
         * @throws NullPointerException if a required argument is {@code null}
         */
        public Mentioned {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(username, "username");
        }
    }

    /**
     * A new post quotes an earlier post of someone else. Published once, when the quoting post is written; the
     * author of the quoted post is told directly, as with a mention.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null}
     * @param post       the number of the quoting post
     * @param actor      who quoted
     * @param at         when
     * @param quoted     the number of the quoted post
     * @param person     the author of the quoted post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Quoted(@NotNull String project, int discussion, @Nullable Integer proposal, int post,
                  @NotNull Actor actor, @NotNull Instant at, int quoted,
                  @NotNull PersonId person) implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number, or {@code null}
         * @param post       the number of the quoting post
         * @param actor      who quoted
         * @param at         when
         * @param quoted     the number of the quoted post
         * @param person     the author of the quoted post
         * @throws NullPointerException if a required argument is {@code null}
         */
        public Quoted {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(person, "person");
        }
    }

    /**
     * A post raised a concern.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number
     * @param post       the post number
     * @param actor      who raised it
     * @param at         when
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ConcernRaised(@NotNull String project, int discussion, @Nullable Integer proposal, int post,
                         @NotNull Actor actor, @NotNull Instant at) implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the post number
         * @param actor      who raised it
         * @param at         when
         * @throws NullPointerException if a required argument is {@code null}
         */
        public ConcernRaised {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * A concern was settled: resolved by its raiser or overruled in a decision.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number
     * @param post       the number of the post that raised it
     * @param actor      who settled it
     * @param at         when
     * @param overruled  {@code true} if a decision overruled it, {@code false} if its raiser resolved it
     * @param revision   the version named as settling it, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ConcernResolved(@NotNull String project, int discussion, @Nullable Integer proposal, int post,
                           @NotNull Actor actor, @NotNull Instant at, boolean overruled, @Nullable Integer revision)
            implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the number of the post that raised it
         * @param actor      who settled it
         * @param at         when
         * @param overruled  {@code true} if a decision overruled it, {@code false} if its raiser resolved it
         * @param revision   the version named as settling it, or {@code null}
         * @throws NullPointerException if a required argument is {@code null}
         */
        public ConcernResolved {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
        }
    }

    /**
     * A decision was made: the proposal changed its state and the decision post was written.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number
     * @param post       the number of the decision post
     * @param actor      the decider
     * @param at         when
     * @param from       the state before
     * @param to         the state after
     * @param revision   the version decided on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DecisionMade(@NotNull String project, int discussion, @Nullable Integer proposal, int post,
                        @NotNull Actor actor, @NotNull Instant at, @NotNull String from, @NotNull String to,
                        int revision) implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the number of the decision post
         * @param actor      the decider
         * @param at         when
         * @param from       the state before
         * @param to         the state after
         * @param revision   the version decided on
         * @throws NullPointerException if a required argument is {@code null}
         */
        public DecisionMade {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }

    /**
     * Someone asked for a state change of a proposal: published once for every person who may make the move. The
     * event names the discussion's newest post, or 1 before the first, because an ask has no post of its own.
     *
     * @param project    the project key
     * @param discussion the number of the proposal's discussion
     * @param proposal   the proposal number
     * @param post       the newest post of the discussion, at least 1
     * @param actor      who asked
     * @param at         when
     * @param from       the state the proposal is in
     * @param to         the state asked for
     * @param person     the person asked to make the move
     * @param note       the asker's note for those who decide, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record MoveAsked(@NotNull String project, int discussion, @NotNull Integer proposal, int post,
                     @NotNull Actor actor, @NotNull Instant at, @NotNull String from, @NotNull String to,
                     @NotNull PersonId person, @Nullable String note) implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the newest post of the discussion
         * @param actor      who asked
         * @param at         when
         * @param from       the state the proposal is in
         * @param to         the state asked for
         * @param person     the person asked
         * @param note       the asker's note, or {@code null}
         * @throws NullPointerException if a required argument is {@code null}
         */
        public MoveAsked {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(proposal, "proposal");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(person, "person");
        }
    }

    /**
     * Someone who may make a state change declined the ask for it: published once for every person who had asked.
     * The event names the discussion's newest post, or 1 before the first, because a decline has no post of its own.
     *
     * @param project    the project key
     * @param discussion the number of the proposal's discussion
     * @param proposal   the proposal number
     * @param post       the newest post of the discussion, at least 1
     * @param actor      who declined
     * @param at         when
     * @param from       the state the proposal stays in
     * @param to         the state that was asked for
     * @param person     the person who had asked
     * @param note       why the move is not made now
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record AskDeclined(@NotNull String project, int discussion, @NotNull Integer proposal, int post,
                       @NotNull Actor actor, @NotNull Instant at, @NotNull String from, @NotNull String to,
                       @NotNull PersonId person, @Nullable String note) implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the newest post of the discussion
         * @param actor      who declined
         * @param at         when
         * @param from       the state the proposal stays in
         * @param to         the state that was asked for
         * @param person     the person who had asked
         * @param note       why, or {@code null}
         * @throws NullPointerException if a required argument is {@code null}
         */
        public AskDeclined {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(proposal, "proposal");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(person, "person");
        }
    }

    /**
     * A proposal moved to another state without a decision: published once per move. The event names the
     * discussion's newest post, or 1 before the first, because a move has no post of its own.
     *
     * @param project    the project key
     * @param discussion the number of the proposal's discussion
     * @param proposal   the proposal number
     * @param post       the newest post of the discussion, at least 1
     * @param actor      who moved it
     * @param at         when
     * @param from       the state it left
     * @param to         the state it entered
     * @param note       the reason given with the move, or {@code null} for none
     * @param told       the people the move concerns directly, whatever they chose short of muting the proposal: its
     *                   authors and those who may make a move out of the new state; without the actor
     * @param granted    the people whose open ask for {@code to} the move fulfilled; without the actor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record StateMoved(@NotNull String project, int discussion, @NotNull Integer proposal, int post,
                      @NotNull Actor actor, @NotNull Instant at, @NotNull String from, @NotNull String to,
                      @Nullable String note, @NotNull @Unmodifiable List<PersonId> told,
                      @NotNull @Unmodifiable List<PersonId> granted) implements DiscussionEvent {

        /**
         * Checks the values and copies the lists.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the newest post of the discussion
         * @param actor      who moved it
         * @param at         when
         * @param from       the state it left
         * @param to         the state it entered
         * @param note       the reason, or {@code null}
         * @param told       the people the move concerns directly
         * @param granted    the people whose ask it fulfilled
         * @throws NullPointerException if a required argument is {@code null}
         */
        public StateMoved {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(proposal, "proposal");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            told = List.copyOf(Objects.requireNonNull(told, "told"));
            granted = List.copyOf(Objects.requireNonNull(granted, "granted"));
        }
    }

    /**
     * An author marked a post as answered in a version of the proposal, such as a concern the version takes up.
     *
     * @param project    the project key
     * @param discussion the number of the proposal's discussion
     * @param proposal   the proposal number
     * @param post       the number of the answered post
     * @param actor      who marked it
     * @param at         when
     * @param revision   the version that answers it
     * @param note       what changed, or {@code null} for no note
     * @param person     who wrote the answered post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PostAnswered(@NotNull String project, int discussion, @NotNull Integer proposal, int post,
                        @NotNull Actor actor, @NotNull Instant at, int revision, @Nullable String note,
                        @NotNull PersonId person) implements DiscussionEvent {

        /**
         * Checks the values.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the number of the answered post
         * @param actor      who marked it
         * @param at         when
         * @param revision   the version that answers it
         * @param note       what changed, or {@code null}
         * @param person     who wrote the answered post
         * @throws NullPointerException if a required argument is {@code null}
         */
        public PostAnswered {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(proposal, "proposal");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(person, "person");
        }
    }

    /**
     * Someone took a position on a version of a proposal: published once per position set. With a reason, the event
     * names the post that holds it; without, the discussion's newest post, or 1 before the first.
     *
     * @param project    the project key
     * @param discussion the number of the proposal's discussion
     * @param proposal   the proposal number
     * @param post       the post that holds the reason, or the newest post of the discussion, at least 1
     * @param actor      who took the position
     * @param at         when
     * @param stance     the stance code: {@code support}, {@code concern} or {@code objection}
     * @param revision   the version the position was taken on
     * @param note       the reason, or {@code null} for none
     * @param told       the proposal's authors, whatever they chose short of muting the proposal; without the actor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record PositionTaken(@NotNull String project, int discussion, @NotNull Integer proposal, int post,
                         @NotNull Actor actor, @NotNull Instant at, @NotNull String stance, int revision,
                         @Nullable String note, @NotNull @Unmodifiable List<PersonId> told)
            implements DiscussionEvent {

        /**
         * Checks the values and copies the list.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the post of the reason, or the newest post
         * @param actor      who took the position
         * @param at         when
         * @param stance     the stance code
         * @param revision   the version
         * @param note       the reason, or {@code null}
         * @param told       the proposal's authors
         * @throws NullPointerException if a required argument is {@code null}
         */
        public PositionTaken {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(proposal, "proposal");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(stance, "stance");
            told = List.copyOf(Objects.requireNonNull(told, "told"));
        }
    }

    /**
     * An author published a new version of a proposal. Published once per version; the event names the discussion's
     * newest post, or 1 before the first.
     *
     * @param project    the project key
     * @param discussion the number of the proposal's discussion
     * @param proposal   the proposal number
     * @param post       the newest post of the discussion, at least 1
     * @param actor      who published it
     * @param at         when
     * @param revision   the number of the new version
     * @param note       what the version changes, in the author's words, or {@code null} for no note
     * @param told       the people who hold a position on the proposal, whatever they chose short of muting it;
     *                   without the actor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record VersionPublished(@NotNull String project, int discussion, @NotNull Integer proposal, int post,
                            @NotNull Actor actor, @NotNull Instant at, int revision, @Nullable String note,
                            @NotNull @Unmodifiable List<PersonId> told) implements DiscussionEvent {

        /**
         * Checks the values and copies the list.
         *
         * @param project    the project key
         * @param discussion the discussion number
         * @param proposal   the proposal number
         * @param post       the newest post
         * @param actor      who published it
         * @param at         when
         * @param revision   the new version
         * @param note       the note, or {@code null}
         * @param told       the people who hold a position
         * @throws NullPointerException if a required argument is {@code null}
         */
        public VersionPublished {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(proposal, "proposal");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(at, "at");
            told = List.copyOf(Objects.requireNonNull(told, "told"));
        }
    }
}
