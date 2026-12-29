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

import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostKind;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Opens, lists, resolves and promotes discussions.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A general topic is a discussion before or without a proposal; it opens with a title and a first post.</li>
 *   <li>Every proposal has exactly one discussion, opened together with the proposal by the database.</li>
 *   <li>Topics and proposal discussions share one numbering per project; numbers are never reused.</li>
 *   <li>A topic is resolved and opened again by its creator or a moderator; resolving keeps its posts, and every
 *       resolve and reopen keeps its note in the resolution trace.</li>
 *   <li>A topic becomes a proposal at most once, by its creator or a moderator. The proposal's discussion links back
 *       to the topic and the topic to the proposal, and the topic takes no new posts afterwards; a second
 *       promotion, also at the same time, is refused with {@link ProblemType#ALREADY_PROMOTED} and creates no
 *       proposal.</li>
 * </ul>
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class DiscussionService {

    /**
     * The longest topic title, in characters.
     */
    public static final int TITLE_LENGTH = 200;

    /**
     * The most topics one page holds.
     */
    public static final int PAGE_LIMIT = 100;

    /**
     * Finds discussions and checks permissions.
     */
    @NotNull
    private final DiscussionAccess access;

    /**
     * Stores discussions.
     */
    @NotNull
    private final DiscussionRepository discussions;

    /**
     * Writes the first post of a topic.
     */
    @NotNull
    private final PostService posts;

    /**
     * Creates proposals.
     */
    @NotNull
    private final ProposalService proposals;

    /**
     * Runs the writes in transactions.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Runs reads in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service with the application's clock, or UTC without one.
     *
     * @param access       finds discussions and checks permissions
     * @param discussions  stores discussions
     * @param posts        writes the first post of a topic
     * @param proposals    creates proposals
     * @param transactions runs the writes in transactions
     * @param snapshot     runs reads in one snapshot
     * @param clock        the application's clock, if any
     */
    @Autowired
    public DiscussionService(@NotNull final DiscussionAccess access,
                             @NotNull final DiscussionRepository discussions,
                             @NotNull final PostService posts,
                             @NotNull final ProposalService proposals,
                             @NotNull final TransactionTemplate transactions,
                             @NotNull final ReadSnapshot snapshot,
                             @NotNull final ObjectProvider<Clock> clock) {
        this(access, discussions, posts, proposals, transactions, snapshot, clock.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Creates the service with a given clock.
     *
     * @param access       finds discussions and checks permissions
     * @param discussions  stores discussions
     * @param posts        writes the first post of a topic
     * @param proposals    creates proposals
     * @param transactions runs the writes in transactions
     * @param snapshot     runs reads in one snapshot
     * @param clock        tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public DiscussionService(@NotNull final DiscussionAccess access,
                             @NotNull final DiscussionRepository discussions,
                             @NotNull final PostService posts,
                             @NotNull final ProposalService proposals,
                             @NotNull final TransactionTemplate transactions,
                             @NotNull final ReadSnapshot snapshot,
                             @NotNull final Clock clock) {
        this.access = Objects.requireNonNull(access, "access");
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.posts = Objects.requireNonNull(posts, "posts");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Opens a general topic with its first post.
     *
     * @param actor who opens it, or {@code null}
     * @param key   the project key
     * @param title the title
     * @param body  the first post's words
     * @return the topic and its first post
     * @throws NullPointerException if an argument but {@code actor} is {@code null}
     * @throws ApiException         {@code 404} if the project is missing or hidden; {@code 401}/{@code 403} if the
     *                              actor may not post; {@code 422} for a blank or too long title or body
     */
    @NotNull
    public Opened open(@Nullable final Actor actor, @NotNull final String key, @NotNull final String title,
                       @NotNull final String body) {
        final String name = requireTitle(title);
        final String words = PostService.requireBody(body);
        this.access.project(actor, key, DiscussionAction.POST);
        final Actor creator = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final Project project = this.access.lockProject(creator, key, DiscussionAction.POST);
            final Instant now = this.clock.instant();
            final int number = this.discussions.takeNumber(project.id());
            this.discussions.insertTopic(UUID.randomUUID(), project.id(), number, name, now, creator);
            final ProjectDiscussion locked = new ProjectDiscussion(project, this.discussions.lock(project.id(),
                    number).orElseThrow());
            final Post first = this.posts.insertFixed(locked, PostKind.COMMENT, creator, words, now);
            return new Opened(new ProjectDiscussion(project, this.discussions.find(project.id(), number)
                    .orElseThrow()), first);
        }));
    }

    /**
     * Reads a discussion.
     *
     * @param actor  who reads, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @return the discussion and its project
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if it is missing or hidden
     */
    @NotNull
    public ProjectDiscussion get(@Nullable final Actor actor, @NotNull final String key, final int number) {
        return this.access.find(actor, key, number, DiscussionAction.READ);
    }

    /**
     * Reads the discussion of a proposal.
     *
     * @param actor  who reads, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @return the discussion and its project
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the proposal is missing or hidden
     */
    @NotNull
    public ProjectDiscussion forProposal(@Nullable final Actor actor, @NotNull final String key, final int number) {
        return this.access.findForProposal(actor, key, number, DiscussionAction.READ);
    }

    /**
     * Lists a page of the general topics of a project, highest number first. Numbers are never reused, so a page
     * continues exactly where the previous one ended.
     *
     * @param actor    who reads, or {@code null}
     * @param key      the project key
     * @param below    only topics with a lower number than this, or {@code null} to start at the highest
     * @param resolved {@code true} for resolved topics only, {@code false} for open ones, {@code null} for both
     * @param query    words the title or a post that is not hidden contains, in any case; {@code null} or blank for
     *                 every topic
     * @param limit    the most topics, 1 to {@value #PAGE_LIMIT}
     * @return the page
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the project is missing or hidden; {@code 422} for a limit out of
     *                              range or a query longer than {@value #TITLE_LENGTH} characters
     */
    @NotNull
    public TopicPage topics(@Nullable final Actor actor, @NotNull final String key, @Nullable final Integer below,
                            @Nullable final Boolean resolved, @Nullable final String query, final int limit) {
        if (limit < 1 || limit > PAGE_LIMIT) {
            throw ApiException.invalid("A page holds 1 to " + PAGE_LIMIT + " topics");
        }
        if (query != null && query.strip().length() > TITLE_LENGTH) {
            throw ApiException.invalid("A topic search holds at most " + TITLE_LENGTH + " characters");
        }
        return this.snapshot.read(() -> {
            final Project project = this.access.project(actor, key, DiscussionAction.READ);
            final List<Discussion> found = this.discussions.topics(project.id(), below, resolved, query, limit + 1);
            final List<Discussion> shown = found.size() > limit ? found.subList(0, limit) : found;
            return new TopicPage(project, shown, found.size() > limit ? shown.getLast().number() : null);
        });
    }

    /**
     * Returns the resolution trace of a topic: every resolve and reopen with its note, oldest first.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the topic number
     * @return the lines, oldest first; empty for a topic never resolved and for a proposal discussion
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if it is missing or hidden from the actor
     */
    @NotNull
    @Unmodifiable
    public List<ResolutionEntry> resolutions(@Nullable final Actor actor, @NotNull final String key,
                                             final int number) {
        return this.snapshot.read(() -> this.discussions.resolutions(this.access.find(actor, key, number,
                DiscussionAction.READ).discussion().id()));
    }

    /**
     * Resolves a topic or opens it again.
     *
     * @param actor    who does it, or {@code null}
     * @param key      the project key
     * @param number   the topic number
     * @param resolved {@code true} to resolve, {@code false} to open again
     * @param note     a closing line when resolving, or why it is opened again; may be empty. It is kept in the
     *                 resolution trace, which a later resolve or reopen never overwrites
     * @return the topic afterwards; unchanged if it already was so
     * @throws NullPointerException if {@code key} or {@code note} is {@code null}
     * @throws ApiException         {@code 404} if it is missing or hidden; {@code 401}/{@code 403} if the actor is
     *                              neither its creator nor a moderator; {@code 422} for a proposal discussion or a
     *                              too long note
     */
    @NotNull
    public ProjectDiscussion resolve(@Nullable final Actor actor, @NotNull final String key, final int number,
                                     final boolean resolved, @NotNull final String note) {
        final String line = PostService.requireReason(note, false);
        this.access.find(actor, key, number, DiscussionAction.POST);
        final Actor person = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(person, key, number, DiscussionAction.POST);
            final Discussion topic = requireTopic(locked);
            if (!topic.createdBy().person().equals(person.person())
                    && !this.access.allows(person, DiscussionAction.MODERATE, locked.project())) {
                throw ApiException.forbidden("Only the person who opened " + locked.label() + " and the moderators "
                        + "resolve it or open it again");
            }
            if ((topic.resolution() != null) != resolved) {
                this.discussions.setResolution(topic.id(), resolved, new Resolution(this.clock.instant(),
                        person, line));
            }
            return new ProjectDiscussion(locked.project(), this.discussions.find(locked.project().id(), number)
                    .orElseThrow());
        }));
    }

    /**
     * Turns a topic into a proposal. The new proposal's discussion links back to the topic, and the topic takes no
     * new posts afterwards.
     *
     * @param actor  who promotes it, or {@code null}
     * @param key    the project key
     * @param number the topic number
     * @param title  the proposal's title; blank for the topic's title
     * @param group  the proposal's group, or {@code null}
     * @return the new proposal and the topic
     * @throws NullPointerException if {@code key} or {@code title} is {@code null}
     * @throws ApiException         {@code 404} if the topic is missing or hidden; {@code 401}/{@code 403} if the
     *                              actor may not post or not create proposals, or is neither the person who opened
     *                              the topic nor a moderator; {@code 409} with
     *                              {@link ProblemType#ALREADY_PROMOTED} if the topic became a proposal already;
     *                              {@code 422} for a proposal discussion or an invalid title or group
     */
    @NotNull
    public Promoted promote(@Nullable final Actor actor, @NotNull final String key, final int number,
                            @NotNull final String title, @Nullable final String group) {
        Objects.requireNonNull(title, "title");
        this.access.find(actor, key, number, DiscussionAction.POST);
        final Actor person = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion locked = this.access.lock(person, key, number, DiscussionAction.POST);
            final Discussion topic = requireTopic(locked);
            if (!topic.createdBy().person().equals(person.person())
                    && !this.access.allows(person, DiscussionAction.MODERATE, locked.project())) {
                throw ApiException.forbidden("Only the person who opened " + locked.label() + " and the moderators "
                        + "turn it into a proposal");
            }
            if (topic.promotedTo() != null) {
                final int proposal = Objects.requireNonNull(topic.promotedToNumber());
                throw ApiException.conflict(ProblemType.ALREADY_PROMOTED, locked.label() + " became "
                        + locked.project().formatNumber(proposal) + " already").with("proposal", proposal);
            }
            final Located created = this.proposals.create(person, key, title.isBlank()
                    ? Objects.requireNonNull(topic.title()) : title, group);
            this.discussions.promote(topic.id(), created.proposal().id());
            return new Promoted(created, new ProjectDiscussion(locked.project(), this.discussions
                    .find(locked.project().id(), number).orElseThrow()));
        }));
    }

    /**
     * Writes a post into a topic or proposal discussion. A shortcut for {@link PostService#create}.
     *
     * @param actor  who writes, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param post   what they write
     * @return the stored post
     * @throws ApiException as {@link PostService#create} does
     */
    @NotNull
    public Post post(@Nullable final Actor actor, @NotNull final String key, final int number,
                     @NotNull final NewPost post) {
        return this.posts.create(actor, key, number, post);
    }

    /**
     * Requires a general topic.
     *
     * @param found the discussion
     * @return the topic
     * @throws ApiException {@code 422} for a proposal discussion
     */
    @NotNull
    private static Discussion requireTopic(@NotNull final ProjectDiscussion found) {
        if (found.discussion().kind() != DiscussionKind.TOPIC) {
            throw ApiException.invalid(found.label() + " belongs to a proposal; only general topics are resolved "
                    + "and promoted");
        }
        return found.discussion();
    }

    /**
     * Checks a topic title.
     *
     * @param title the title
     * @return the stripped title
     * @throws ApiException {@code 422} if it is blank or too long
     */
    @NotNull
    private static String requireTitle(@NotNull final String title) {
        final String stripped = Objects.requireNonNull(title, "title").strip();
        if (stripped.isEmpty() || stripped.length() > TITLE_LENGTH || stripped.indexOf('\0') >= 0) {
            throw ApiException.invalid("A topic needs a title of at most " + TITLE_LENGTH + " characters");
        }
        return stripped;
    }

    /**
     * A topic just opened, with its first post.
     *
     * @param discussion the topic and its project
     * @param post       its first post
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Opened(@NotNull ProjectDiscussion discussion, @NotNull Post post) {

        /**
         * Checks the values.
         *
         * @param discussion the topic and its project
         * @param post       its first post
         * @throws NullPointerException if an argument is {@code null}
         */
        public Opened {
            Objects.requireNonNull(discussion, "discussion");
            Objects.requireNonNull(post, "post");
        }
    }

    /**
     * A topic just turned into a proposal.
     *
     * @param proposal the new proposal
     * @param topic    the topic, now linked to it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Promoted(@NotNull Located proposal, @NotNull ProjectDiscussion topic) {

        /**
         * Checks the values.
         *
         * @param proposal the new proposal
         * @param topic    the topic, now linked to it
         * @throws NullPointerException if an argument is {@code null}
         */
        public Promoted {
            Objects.requireNonNull(proposal, "proposal");
            Objects.requireNonNull(topic, "topic");
        }
    }

    /**
     * A page of general topics.
     *
     * @param project the project
     * @param topics  the topics, highest number first
     * @param next    the cursor of the next page (the lowest number of this one), {@code null} on the last page
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TopicPage(@NotNull Project project, @NotNull @Unmodifiable List<Discussion> topics,
                            @Nullable Integer next) {

        /**
         * Checks the values and copies the topics.
         *
         * @param project the project
         * @param topics  the topics, highest number first
         * @param next    the cursor of the next page (the lowest number of this one), {@code null} on the last page
         * @throws NullPointerException if a required argument is {@code null}
         */
        public TopicPage {
            Objects.requireNonNull(project, "project");
            topics = List.copyOf(topics);
        }
    }
}
