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

package de.splatgames.aether.proposals.server.notification.inbox;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Why an inbox entry is there.
 *
 * <p>News about posts folds into one entry per discussion, which keeps the strongest reason since it was last read,
 * in the order of the constants: a mention outweighs a quote, a quote a concern, a concern plain activity. Other news
 * (a decision, an ask, a decline, a state move, an answer in a version, a membership, a new version) never folds
 * into that entry: each has an entry of its own, its {@link #slot()}, which always tells the newest such news, so no
 * entry ever speaks with the words or the actor of another kind of news. A decision has an entry per outcome, so two
 * decisions in a row keep their reasons both.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum InboxReason {

    /**
     * New posts in a watched discussion.
     */
    ACTIVITY,

    /**
     * A concern was raised or answered in a watched discussion.
     */
    CONCERN,

    /**
     * Someone quoted one of the person's posts.
     */
    QUOTE,

    /**
     * The person was mentioned.
     */
    MENTION,

    /**
     * Someone who may make a state change declined the person's ask for it.
     */
    DECLINED,

    /**
     * Someone asked the person to make a state change of a proposal.
     */
    REQUEST,

    /**
     * A proposal was decided; its entry names the outcome and quotes the decision's reason.
     */
    DECISION,

    /**
     * A proposal the person wrote, follows or acts on next moved to another state.
     */
    MOVED,

    /**
     * A proposal moved to the state the person had asked for.
     */
    GRANTED,

    /**
     * An author marked a post of the person, such as a concern, as answered in a version.
     */
    ANSWERED,

    /**
     * The person was added to a project, or got another role there.
     */
    MEMBER,

    /**
     * Someone took a position on a version of a proposal the person wrote or follows closely: support, reservations
     * or an objection, with the reason given.
     */
    POSITION,

    /**
     * Someone the person invited into a project accepted the invitation and is a member there now.
     */
    JOINED,

    /**
     * An author published a new version of a proposal the person holds a position on or follows; the entry names
     * the version and quotes the author's note.
     */
    VERSION;

    /**
     * The slot of the entry that folds news about posts.
     */
    @NotNull
    public static final String POSTS = "posts";

    /**
     * The start of the slot of a decision's entry, which the name of the decided state completes.
     */
    @NotNull
    public static final String DECIDED = "decided:";

    /**
     * Returns the name of the reason in the API and the database.
     *
     * @return the name in lower case, such as {@code mention}
     */
    @NotNull
    public String code() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Tells whether the reason is important enough to reach a person directly, as mentions and decisions do, and
     * for an immediate mail beside a daily digest.
     *
     * @return {@code true} for every reason but {@link #ACTIVITY}, {@link #CONCERN}, {@link #MEMBER} and
     *         {@link #JOINED}
     */
    public boolean important() {
        return this != ACTIVITY && this != CONCERN && this != MEMBER && this != JOINED;
    }

    /**
     * Tells whether the news is told in an entry of its own instead of the entry that folds posts: a decision, an
     * ask, its decline, a state move, an answer in a version or a membership. Such news counts no post.
     *
     * @return {@code true} for every reason whose {@link #slot()} is not {@value #POSTS}
     */
    public boolean postless() {
        return !POSTS.equals(this.slot());
    }

    /**
     * Tells whether the news links to a post rather than to the proposal: news about posts links to the first unseen
     * post, a decision to its post with the reason, an answer to the post it answers. An ask, a decline and a state
     * move link to the proposal, a membership to the project.
     *
     * @return {@code true} for news about posts, {@link #DECISION} and {@link #ANSWERED}
     */
    public boolean linksToPost() {
        return !this.postless() || this == DECISION || this == ANSWERED;
    }

    /**
     * Returns the entry the news goes to, per person and discussion. A decision's entry is one per outcome, its slot
     * {@value #DECIDED} followed by the name of the state it decided.
     *
     * @return {@value #POSTS} for news about posts; {@value #DECIDED} for {@link #DECISION}, which the outcome
     *         completes; {@code request}, {@code declined}, {@code moved} (for {@link #MOVED} and {@link #GRANTED}),
     *         {@code answered} or {@code member} for the others; {@code position} for {@link #POSITION}, which the
     *         inbox completes with the person who took it; {@code joined} for {@link #JOINED}, which the inbox
     *         completes with the newcomer; {@code version} for {@link #VERSION}, which always tells the newest
     *         version
     */
    @NotNull
    public String slot() {
        return switch (this) {
            case ACTIVITY, CONCERN, QUOTE, MENTION -> POSTS;
            case DECISION -> DECIDED;
            case REQUEST -> "request";
            case DECLINED -> "declined";
            case MOVED, GRANTED -> "moved";
            case ANSWERED -> "answered";
            case MEMBER -> "member";
            case POSITION -> "position";
            case JOINED -> "joined";
            case VERSION -> "version";
        };
    }

    /**
     * Reads a reason from its name.
     *
     * @param code the name, such as {@code mention}
     * @return the reason
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if no reason has the name
     */
    @NotNull
    public static InboxReason fromCode(@NotNull final String code) {
        return valueOf(Objects.requireNonNull(code, "code").toUpperCase(Locale.ROOT));
    }
}
