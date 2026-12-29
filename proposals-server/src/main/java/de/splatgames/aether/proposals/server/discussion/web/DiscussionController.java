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

package de.splatgames.aether.proposals.server.discussion.web;

import de.splatgames.aether.proposals.server.discussion.DiscussionService;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.anchor.Quote;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernService;
import de.splatgames.aether.proposals.server.discussion.post.NewPost;
import de.splatgames.aether.proposals.server.discussion.post.QuoteOfPost;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostPage;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.discussion.read.ReadMarker;
import de.splatgames.aether.proposals.server.discussion.read.ReadService;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.AddressBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.DiscussionView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.EditPostBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.HistoryView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.MarkReadBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.NewPostBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.NewTopicBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.PostPageView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.PostView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.PromoteBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.PromotedView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.QuoteBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.QuotedPostBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.ReasonBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.ResolutionLineView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.ResolveConcernBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.ResolveTopicBody;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.TopicPageView;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.Newest;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.platform.web.Required;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The HTTP API of discussions: general topics, posts, concerns, moderation and read markers.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Discussions", description = "Every proposal has one discussion; general topics are discussions before "
        + "or without a proposal. Posts are numbered per discussion, written in Markdown, edited with every earlier "
        + "wording kept, hidden with a visible trace and never deleted. Posts in a proposal discussion can quote the "
        + "text and raise concerns a decision must answer.")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}/discussions", produces = MediaType.APPLICATION_JSON_VALUE)
public class DiscussionController {

    /**
     * The answer for a project or discussion that is missing or hidden.
     */
    private static final String MISSING = "There is no such project or discussion, or the asker may not read it.";

    /**
     * The answer for a post that is missing.
     */
    private static final String MISSING_POST = "There is no such project, discussion or post, or the asker may not "
            + "read it.";

    /**
     * Opens, lists, resolves and promotes discussions.
     */
    @NotNull
    private final DiscussionService discussions;

    /**
     * Writes and reads posts.
     */
    @NotNull
    private final PostService posts;

    /**
     * Settles concerns.
     */
    @NotNull
    private final ConcernService concerns;

    /**
     * Keeps read markers.
     */
    @NotNull
    private final ReadService reads;

    /**
     * Builds the response bodies.
     */
    @NotNull
    private final DiscussionViews views;

    /**
     * Tells who sent the request.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Runs each read in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Creates the controller.
     *
     * @param discussions opens, lists, resolves and promotes discussions
     * @param posts       writes and reads posts
     * @param concerns    settles concerns
     * @param reads       keeps read markers
     * @param views       builds the response bodies
     * @param actors      tells who sent the request
     * @param snapshot    runs each read in one snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    public DiscussionController(@NotNull final DiscussionService discussions,
                                @NotNull final PostService posts,
                                @NotNull final ConcernService concerns,
                                @NotNull final ReadService reads,
                                @NotNull final DiscussionViews views,
                                @NotNull final CurrentActor actors,
                                @NotNull final ReadSnapshot snapshot) {
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.posts = Objects.requireNonNull(posts, "posts");
        this.concerns = Objects.requireNonNull(concerns, "concerns");
        this.reads = Objects.requireNonNull(reads, "reads");
        this.views = Objects.requireNonNull(views, "views");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    /**
     * Lists the general topics.
     *
     * @param key      the project key
     * @param limit    the most topics
     * @param cursor   where the page starts, or {@code null}
     * @param resolved the filter, or {@code null}
     * @param query    the words to look for, or {@code null}
     * @return the page
     */
    @NotNull
    @Operation(summary = "Lists general topics", description = "Returns a page of the project's general topics, "
            + "highest number first, optionally only those whose title or a post that is not hidden contains the "
            + "words of q. Numbers are never reused, so a page continues exactly where the previous one ended.")
    @ApiResponse(responseCode = "200", description = "The page.", content = @Content(schema = @Schema(
            implementation = TopicPageView.class)))
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The limit is out of range, the cursor is not one a page "
            + "named, or the search is longer than 200 characters.")
    @GetMapping
    public TopicPageView topics(@Parameter(description = "The project key.", example = "xini")
                                @PathVariable("key") @NotNull final String key,
                                @Parameter(description = "The most topics on the page, 1 to "
                                        + DiscussionService.PAGE_LIMIT + ".", example = "50")
                                @RequestParam(name = "limit", defaultValue = "50") final int limit,
                                @Parameter(description = "Where the page starts: the cursor the previous page named.")
                                @RequestParam(name = "cursor", required = false) @Nullable final String cursor,
                                @Parameter(description = "true for resolved topics only, false for open ones only; "
                                        + "left out, both.")
                                @RequestParam(name = "resolved", required = false) @Nullable final Boolean resolved,
                                @Parameter(description = "Words the title or a post that is not hidden contains, in "
                                        + "any case and taken literally, at most 200 characters; left out or blank, "
                                        + "every topic. The words of a hidden post are never matched.",
                                        example = "camera shake")
                                @RequestParam(name = "q", required = false) @Nullable final String query) {
        final Integer below = cursor(cursor, 1);
        final Actor actor = this.actor();
        final String words = query == null ? "" : query.strip();
        return this.snapshot.read(() -> {
            final DiscussionService.TopicPage page = this.discussions.topics(actor, key, below, resolved, words,
                    limit);
            final List<DiscussionView> items = page.topics().stream().map(topic -> this.views.discussion(actor,
                    new ProjectDiscussion(page.project(), topic))).toList();
            final String next = page.next() == null ? null : String.valueOf(page.next());
            return new TopicPageView(items, next, next == null ? null : "/api/v1/projects/" + key
                    + "/discussions?limit=" + limit + "&cursor=" + next
                    + (resolved == null ? "" : "&resolved=" + resolved)
                    + (words.isEmpty() ? "" : "&q=" + URLEncoder.encode(words, StandardCharsets.UTF_8)),
                    this.views.mayOpenTopic(actor, page.project()));
        });
    }

    /**
     * Opens a general topic.
     *
     * @param key  the project key
     * @param body the title and first post
     * @return the topic
     */
    @NotNull
    @Operation(summary = "Opens a general topic", description = "Opens a discussion before or without a proposal, "
            + "with the project's next discussion number and a first post.")
    @ApiResponse(responseCode = "201", description = "The topic.", content = @Content(schema = @Schema(
            implementation = DiscussionView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not post in the project.")
    @ApiResponse(responseCode = "404", description = "There is no such project, or the asker may not read it.")
    @ApiResponse(responseCode = "422", description = "The title or the post is blank or too long.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DiscussionView open(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @RequestBody @NotNull final NewTopicBody body) {
        Required.in().value("title", body.title()).value("body", body.body()).check();
        final Actor actor = this.actor();
        final DiscussionService.Opened opened = this.discussions.open(actor, key,
                Objects.requireNonNull(body.title()), Objects.requireNonNull(body.body()));
        return this.read(key, opened.discussion().discussion().number());
    }

    /**
     * Reads a discussion.
     *
     * @param key    the project key
     * @param number the discussion number
     * @return the discussion
     */
    @NotNull
    @Operation(summary = "Reads a discussion", description = "Returns a topic or proposal discussion with its pinned "
            + "posts, review rounds, decisions and what the asker has read.")
    @ApiResponse(responseCode = "200", description = "The discussion.", content = @Content(schema = @Schema(
            implementation = DiscussionView.class)))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{number}")
    public DiscussionView read(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @Parameter(description = "The discussion number.", example = "12")
                               @PathVariable("number") final int number) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> this.views.discussion(actor, this.discussions.get(actor, key, number)));
    }

    /**
     * Resolves a topic or opens it again.
     *
     * @param key    the project key
     * @param number the topic number
     * @param body   resolved or not, and a note
     * @return the topic
     */
    @NotNull
    @Operation(summary = "Resolves a topic or opens it again", description = "Its creator or a moderator resolves a "
            + "general topic, with a closing line, or opens it again. Posts stay as they are.")
    @ApiResponse(responseCode = "200", description = "The topic.", content = @Content(schema = @Schema(
            implementation = DiscussionView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is neither its creator nor a moderator.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "422", description = "The discussion belongs to a proposal, or the note is too long.")
    @PutMapping(path = "/{number}/resolution", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DiscussionView resolve(@Parameter(description = "The project key.", example = "xini")
                                  @PathVariable("key") @NotNull final String key,
                                  @Parameter(description = "The topic number.", example = "12")
                                  @PathVariable("number") final int number,
                                  @RequestBody @NotNull final ResolveTopicBody body) {
        Required.in().value("resolved", body.resolved()).check();
        final Actor actor = this.actor();
        this.discussions.resolve(actor, key, number, Objects.requireNonNull(body.resolved()),
                Objects.requireNonNullElse(body.note(), ""));
        return this.read(key, number);
    }

    /**
     * Reads the resolution trace of a topic.
     *
     * @param key    the project key
     * @param number the topic number
     * @return every resolve and reopen, oldest first, at most the newest {@link Newest#LIMIT}
     */
    @NotNull
    @Operation(summary = "Reads the resolution trace of a topic", description = "Returns every resolve and reopen "
            + "of a topic with who, when and the note, oldest first. A later resolve or reopen never overwrites an "
            + "earlier note. Empty for a proposal discussion. More than " + Newest.LIMIT + " lines answer with the "
            + "newest " + Newest.LIMIT + ".")
    @ApiResponse(responseCode = "200", description = "The lines.", content = @Content(array = @ArraySchema(
            schema = @Schema(implementation = ResolutionLineView.class))))
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{number}/resolutions")
    public List<ResolutionLineView> resolutions(@Parameter(description = "The project key.", example = "xini")
                                                @PathVariable("key") @NotNull final String key,
                                                @Parameter(description = "The topic number.", example = "12")
                                                @PathVariable("number") final int number) {
        return Newest.keep(this.discussions.resolutions(this.actor(), key, number)).stream().map(line ->
                new ResolutionLineView(
                line.seq(), line.resolved(), line.at(), line.by(), line.note())).toList();
    }

    /**
     * Turns a topic into a proposal.
     *
     * @param key    the project key
     * @param number the topic number
     * @param body   the proposal's title and group
     * @return the proposal number and the topic
     */
    @NotNull
    @Operation(summary = "Turns a topic into a proposal", description = "Creates a proposal from a general topic. The "
            + "proposal's discussion links back to the topic, and the topic links to the proposal and takes no new "
            + "posts. A topic becomes a proposal at most once.")
    @ApiResponse(responseCode = "201", description = "The new proposal's number and the topic.", content =
            @Content(schema = @Schema(implementation = PromotedView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not post or not create proposals.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "409", description = "The topic became a proposal already (already-promoted, with "
            + "proposal).")
    @ApiResponse(responseCode = "422", description = "The discussion belongs to a proposal, or the title or group is "
            + "invalid (content-invalid).")
    @PostMapping(path = "/{number}/promotion", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PromotedView promote(@Parameter(description = "The project key.", example = "xini")
                                @PathVariable("key") @NotNull final String key,
                                @Parameter(description = "The topic number.", example = "12")
                                @PathVariable("number") final int number,
                                @RequestBody @NotNull final PromoteBody body) {
        final Actor actor = this.actor();
        final DiscussionService.Promoted promoted = this.discussions.promote(actor, key, number,
                Objects.requireNonNullElse(body.title(), ""), body.group());
        return new PromotedView(promoted.proposal().proposal().number(), this.read(key, number));
    }

    /**
     * Lists posts.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param limit  the most posts
     * @param cursor where the page starts, or {@code null}
     * @return the page
     */
    @NotNull
    @Operation(summary = "Lists posts", description = "Returns a page of posts in the order they were written, with "
            + "where each quote stands in the newest version. Hidden posts show their trace; their words only to "
            + "their author and the moderators.")
    @ApiResponse(responseCode = "200", description = "The page.", content = @Content(schema = @Schema(
            implementation = PostPageView.class)))
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "422", description = "The limit is out of range, or the cursor is not one a page "
            + "named.")
    @GetMapping("/{number}/posts")
    public PostPageView posts(@Parameter(description = "The project key.", example = "xini")
                              @PathVariable("key") @NotNull final String key,
                              @Parameter(description = "The discussion number.", example = "12")
                              @PathVariable("number") final int number,
                              @Parameter(description = "The most posts on the page, 1 to " + PostService.PAGE_LIMIT
                                      + ".", example = "100")
                              @RequestParam(name = "limit", defaultValue = "100") final int limit,
                              @Parameter(description = "Where the page starts: the cursor the previous page named, "
                                      + "or a post number to read the posts after it.")
                              @RequestParam(name = "cursor", required = false) @Nullable final String cursor) {
        final Integer after = cursor(cursor, 0);
        final Actor actor = this.actor();
        return this.snapshot.read(() -> {
            final PostPage page = this.posts.page(actor, key, number, after == null ? 0 : after, limit);
            final String next = page.next() == null ? null : String.valueOf(page.next());
            return new PostPageView(this.views.posts(actor, page.discussion(), page.posts(), page.replies()), next,
                    next == null ? null : "/api/v1/projects/" + key + "/discussions/" + number + "/posts?limit="
                            + limit + "&cursor=" + next);
        });
    }

    /**
     * Writes a post.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param body   the post
     * @return the post
     */
    @NotNull
    @Operation(summary = "Writes a post", description = "Adds a post with the discussion's next number. A reply to a "
            + "reply answers its top-level post. A quote is placed in the named version; a concern stays open until "
            + "its raiser resolves it or a decision answers it. A quoted post is copied as it reads now, the whole "
            + "post or the picked words, and its author is told. After a decision, posts are marked as such; a "
            + "closed discussion takes none.")
    @ApiResponse(responseCode = "201", description = "The post.", content = @Content(schema = @Schema(
            implementation = PostView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not post in the project, or quotes a post a "
            + "moderator hid that the asker may not read (post-hidden).")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "409", description = "The discussion was closed with its decision, or its topic "
            + "became a proposal (discussion-closed).")
    @ApiResponse(responseCode = "422", description = "The body is blank or too long, the reply target does not exist, "
            + "a quote or concern is outside a proposal discussion, the quoted words are not in the named version, "
            + "or the quoted post does not exist or does not hold the picked words (quote-not-found).")
    @PostMapping(path = "/{number}/posts", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PostView write(@Parameter(description = "The project key.", example = "xini")
                          @PathVariable("key") @NotNull final String key,
                          @Parameter(description = "The discussion number.", example = "12")
                          @PathVariable("number") final int number,
                          @RequestBody @NotNull final NewPostBody body) {
        final QuoteBody quote = body.quote();
        final Required required = Required.in().value("body", body.body());
        if (quote != null) {
            required.value("quote.section", quote.section()).value("quote.revision", quote.revision())
                    .value("quote.text", quote.text());
        }
        final QuotedPostBody quotedPost = body.quotedPost();
        if (quotedPost != null) {
            required.value("quotedPost.seq", quotedPost.seq());
        }
        required.check();
        if (quotedPost != null && Objects.requireNonNull(quotedPost.seq()) < 1) {
            throw ApiException.invalid(ProblemType.QUOTE_NOT_FOUND, "There is no post " + quotedPost.seq()
                    + " to quote");
        }
        final Actor actor = this.actor();
        final Post post = this.posts.create(actor, key, number, new NewPost(Objects.requireNonNull(body.body()),
                body.replyTo(), quote == null ? null : new Quote(Objects.requireNonNull(quote.section()),
                Objects.requireNonNull(quote.revision()), Objects.requireNonNull(quote.text()), quote.start()),
                Boolean.TRUE.equals(body.concern()), quotedPost == null ? null
                : new QuoteOfPost(Objects.requireNonNull(quotedPost.seq()), quotedPost.excerpt())));
        return this.post(key, number, post.seq());
    }

    /**
     * Reads a post.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @return the post
     */
    @NotNull
    @Operation(summary = "Reads a post", description = "Returns one post in its newest wording.")
    @ApiResponse(responseCode = "200", description = "The post.", content = @Content(schema = @Schema(
            implementation = PostView.class)))
    @ApiResponse(responseCode = "404", description = MISSING_POST)
    @GetMapping("/{number}/posts/{seq}")
    public PostView post(@Parameter(description = "The project key.", example = "xini")
                         @PathVariable("key") @NotNull final String key,
                         @Parameter(description = "The discussion number.", example = "12")
                         @PathVariable("number") final int number,
                         @Parameter(description = "The post number.", example = "5")
                         @PathVariable("seq") final int seq) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> {
            final PostService.Found found = this.posts.get(actor, key, number, seq);
            final Post post = found.post();
            return this.views.posts(actor, found.discussion(), List.of(post), post.replyTo() == null
                    ? this.repliesOf(found) : Map.of()).getFirst();
        });
    }

    /**
     * Edits a post.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @param body   the new wording and the wording it started from
     * @return the post
     */
    @NotNull
    @Operation(summary = "Edits a post", description = "Replaces the words of one's own post. The earlier wording is "
            + "kept and listed in the history. The edit names the wording it started from.")
    @ApiResponse(responseCode = "200", description = "The post.", content = @Content(schema = @Schema(
            implementation = PostView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not post, or is not the author (not-the-author).")
    @ApiResponse(responseCode = "404", description = MISSING_POST)
    @ApiResponse(responseCode = "409", description = "It was edited since (version-conflict, with currentVersion), "
            + "it is hidden (post-hidden), or it is a decision.")
    @ApiResponse(responseCode = "422", description = "The body is blank or too long.")
    @PutMapping(path = "/{number}/posts/{seq}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PostView edit(@Parameter(description = "The project key.", example = "xini")
                         @PathVariable("key") @NotNull final String key,
                         @Parameter(description = "The discussion number.", example = "12")
                         @PathVariable("number") final int number,
                         @Parameter(description = "The post number.", example = "5")
                         @PathVariable("seq") final int seq,
                         @RequestBody @NotNull final EditPostBody body) {
        Required.in().value("body", body.body()).value("version", body.version()).check();
        this.posts.edit(this.actor(), key, number, seq, Objects.requireNonNull(body.body()),
                Objects.requireNonNull(body.version()));
        return this.post(key, number, seq);
    }

    /**
     * Reads the history of a post.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @return every wording and the moderation trace, each list at most its newest {@link Newest#LIMIT}
     */
    @NotNull
    @Operation(summary = "Reads the history of a post", description = "Returns every wording of a post, oldest "
            + "first, its moderation trace and every \"answered in version\" mark. The words of a hidden post are "
            + "shown to its author and the moderators only. Each of the three lists answers with at most its newest "
            + Newest.LIMIT + " entries.")
    @ApiResponse(responseCode = "200", description = "The history.", content = @Content(schema = @Schema(
            implementation = HistoryView.class)))
    @ApiResponse(responseCode = "403", description = "The post is hidden and the asker is neither its author nor a "
            + "moderator (post-hidden).")
    @ApiResponse(responseCode = "404", description = MISSING_POST)
    @GetMapping("/{number}/posts/{seq}/history")
    public HistoryView history(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @Parameter(description = "The discussion number.", example = "12")
                               @PathVariable("number") final int number,
                               @Parameter(description = "The post number.", example = "5")
                               @PathVariable("seq") final int seq) {
        final Actor actor = this.actor();
        return this.snapshot.read(() -> {
            final PostService.History history = this.posts.history(actor, key, number, seq);
            final PostService.Found found = this.posts.get(actor, key, number, seq);
            return new HistoryView(this.views.posts(actor, found.discussion(), List.of(history.post()), Map.of())
                    .getFirst(), Newest.keep(history.versions()), Newest.keep(history.moderation()),
                    Newest.keep(history.addressed()));
        });
    }

    /**
     * Hides a post.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @param body   the reason
     * @return the post
     */
    @NotNull
    @Operation(summary = "Hides a post", description = "A moderator hides a post with a reason. The words are kept; "
            + "everybody sees who hid it, when and why. Decisions are never hidden.")
    @ApiResponse(responseCode = "200", description = "The post.", content = @Content(schema = @Schema(
            implementation = PostView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not moderate.")
    @ApiResponse(responseCode = "404", description = MISSING_POST)
    @ApiResponse(responseCode = "409", description = "It is hidden already (post-hidden), or it is a decision.")
    @ApiResponse(responseCode = "422", description = "The reason is blank or too long.")
    @PostMapping(path = "/{number}/posts/{seq}/hide", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PostView hide(@Parameter(description = "The project key.", example = "xini")
                         @PathVariable("key") @NotNull final String key,
                         @Parameter(description = "The discussion number.", example = "12")
                         @PathVariable("number") final int number,
                         @Parameter(description = "The post number.", example = "5")
                         @PathVariable("seq") final int seq,
                         @RequestBody @NotNull final ReasonBody body) {
        Required.in().value("reason", body.reason()).check();
        this.posts.hide(this.actor(), key, number, seq, Objects.requireNonNull(body.reason()));
        return this.post(key, number, seq);
    }

    /**
     * Restores a hidden post.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @param body   the reason
     * @return the post
     */
    @NotNull
    @Operation(summary = "Restores a hidden post", description = "A moderator shows a hidden post again; the trace "
            + "keeps both lines.")
    @ApiResponse(responseCode = "200", description = "The post.", content = @Content(schema = @Schema(
            implementation = PostView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker may not moderate.")
    @ApiResponse(responseCode = "404", description = MISSING_POST)
    @ApiResponse(responseCode = "409", description = "It is not hidden.")
    @ApiResponse(responseCode = "422", description = "The reason is too long.")
    @PostMapping(path = "/{number}/posts/{seq}/restore", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PostView restore(@Parameter(description = "The project key.", example = "xini")
                            @PathVariable("key") @NotNull final String key,
                            @Parameter(description = "The discussion number.", example = "12")
                            @PathVariable("number") final int number,
                            @Parameter(description = "The post number.", example = "5")
                            @PathVariable("seq") final int seq,
                            @RequestBody @NotNull final ReasonBody body) {
        this.posts.restore(this.actor(), key, number, seq, Objects.requireNonNullElse(body.reason(), ""));
        return this.post(key, number, seq);
    }

    /**
     * Resolves a concern.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the number of the concern post
     * @param body   the version and a note
     * @return the post
     */
    @NotNull
    @Operation(summary = "Resolves a concern", description = "The person who raised a concern resolves it, "
            + "optionally naming the version that settled it.")
    @ApiResponse(responseCode = "200", description = "The post.", content = @Content(schema = @Schema(
            implementation = PostView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker did not raise it (not-the-author).")
    @ApiResponse(responseCode = "404", description = MISSING_POST)
    @ApiResponse(responseCode = "409", description = "It is settled already, or the post is hidden (post-hidden).")
    @ApiResponse(responseCode = "422", description = "The post raises no concern, the version does not exist, or the "
            + "note is too long.")
    @PostMapping(path = "/{number}/posts/{seq}/concern/resolution", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PostView resolveConcern(@Parameter(description = "The project key.", example = "xini")
                                   @PathVariable("key") @NotNull final String key,
                                   @Parameter(description = "The discussion number.", example = "12")
                                   @PathVariable("number") final int number,
                                   @Parameter(description = "The number of the concern post.", example = "5")
                                   @PathVariable("seq") final int seq,
                                   @RequestBody @NotNull final ResolveConcernBody body) {
        this.concerns.resolve(this.actor(), key, number, seq, body.revision(),
                Objects.requireNonNullElse(body.note(), ""));
        return this.post(key, number, seq);
    }

    /**
     * Reopens a resolved concern.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the number of the concern post
     * @return the post
     */
    @NotNull
    @Operation(summary = "Reopens a concern", description = "Takes back the resolution of a concern: the person who "
            + "raised it or a moderator opens it again, and a decision has to answer it once more. The post stays as "
            + "it is. A concern a decision overruled is not reopened; raise a new one.")
    @ApiResponse(responseCode = "200", description = "The post.", content = @Content(schema = @Schema(
            implementation = PostView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker neither raised it nor moderates (not-the-author).")
    @ApiResponse(responseCode = "404", description = MISSING_POST)
    @ApiResponse(responseCode = "409", description = "It is open, a decision overruled it, or the post is hidden "
            + "(post-hidden).")
    @ApiResponse(responseCode = "422", description = "The post raises no concern.")
    @DeleteMapping("/{number}/posts/{seq}/concern/resolution")
    public PostView reopenConcern(@Parameter(description = "The project key.", example = "xini")
                                  @PathVariable("key") @NotNull final String key,
                                  @Parameter(description = "The discussion number.", example = "12")
                                  @PathVariable("number") final int number,
                                  @Parameter(description = "The number of the concern post.", example = "5")
                                  @PathVariable("seq") final int seq) {
        this.concerns.reopen(this.actor(), key, number, seq);
        return this.post(key, number, seq);
    }

    /**
     * Marks a post as answered in a version.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param seq    the post number
     * @param body   the version and a note
     * @return the post
     */
    @NotNull
    @Operation(summary = "Marks a post as answered in a version", description = "An author of the proposal or the "
            + "project owner notes that a version answers a post. It does not resolve a concern.")
    @ApiResponse(responseCode = "200", description = "The post.", content = @Content(schema = @Schema(
            implementation = PostView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The asker is neither an author nor the owner.")
    @ApiResponse(responseCode = "404", description = MISSING_POST)
    @ApiResponse(responseCode = "409", description = "It is marked for this or a later version already.")
    @ApiResponse(responseCode = "422", description = "The discussion is a general topic, the version does not exist, "
            + "or the note is too long.")
    @PostMapping(path = "/{number}/posts/{seq}/addressed", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PostView address(@Parameter(description = "The project key.", example = "xini")
                            @PathVariable("key") @NotNull final String key,
                            @Parameter(description = "The discussion number.", example = "12")
                            @PathVariable("number") final int number,
                            @Parameter(description = "The post number.", example = "5")
                            @PathVariable("seq") final int seq,
                            @RequestBody @NotNull final AddressBody body) {
        Required.in().value("revision", body.revision()).check();
        this.concerns.address(this.actor(), key, number, seq, Objects.requireNonNull(body.revision()),
                Objects.requireNonNullElse(body.note(), ""));
        return this.post(key, number, seq);
    }

    /**
     * Reads what the asker has read.
     *
     * @param key    the project key
     * @param number the discussion number
     * @return the marker
     */
    @NotNull
    @Operation(summary = "Reads what is new", description = "Returns the asker's read marker: the last post read and "
            + "the visible posts by others after it.")
    @ApiResponse(responseCode = "200", description = "The marker.", content = @Content(schema = @Schema(
            implementation = ReadMarker.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{number}/read")
    public ReadMarker marker(@Parameter(description = "The project key.", example = "xini")
                             @PathVariable("key") @NotNull final String key,
                             @Parameter(description = "The discussion number.", example = "12")
                             @PathVariable("number") final int number) {
        return this.reads.marker(this.actor(), key, number);
    }

    /**
     * Marks a discussion as read up to a post.
     *
     * @param key    the project key
     * @param number the discussion number
     * @param body   the last post read
     * @return the marker
     */
    @NotNull
    @Operation(summary = "Marks as read", description = "Moves the asker's read marker forward to a post. A marker "
            + "already further stays where it is.")
    @ApiResponse(responseCode = "200", description = "The marker.", content = @Content(schema = @Schema(
            implementation = ReadMarker.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "422", description = "The post number is below 0 or past the newest post.")
    @PutMapping(path = "/{number}/read", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ReadMarker markRead(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("key") @NotNull final String key,
                               @Parameter(description = "The discussion number.", example = "12")
                               @PathVariable("number") final int number,
                               @RequestBody @NotNull final MarkReadBody body) {
        Required.in().value("upTo", body.upTo()).check();
        return this.reads.markRead(this.actor(), key, number, Objects.requireNonNull(body.upTo()));
    }

    /**
     * Counts the replies of a top-level post.
     *
     * @param found the post and its discussion
     * @return the count by post number
     */
    @NotNull
    private Map<Integer, Integer> repliesOf(@NotNull final PostService.Found found) {
        final PostPage page = this.posts.page(this.actor(), found.discussion().project().key(),
                found.discussion().discussion().number(), Math.max(0, found.post().seq() - 1), 1);
        return page.replies();
    }

    /**
     * Reads a page cursor.
     *
     * @param cursor the cursor, or {@code null}
     * @param lowest the lowest value a cursor may have
     * @return the number, or {@code null} for the first page
     * @throws ApiException {@code 422} if it is not a cursor a page named
     */
    @Nullable
    static Integer cursor(@Nullable final String cursor, final int lowest) {
        if (cursor == null) {
            return null;
        }
        try {
            final int value = Integer.parseInt(cursor);
            if (value < lowest) {
                throw ApiException.invalid("The cursor " + cursor + " is not one a page named");
            }
            return value;
        } catch (final NumberFormatException e) {
            throw ApiException.invalid("The cursor " + cursor + " is not one a page named");
        }
    }

    /**
     * Returns who sent the request.
     *
     * @return the actor, or {@code null} if nobody is signed in
     */
    @Nullable
    private Actor actor() {
        return this.actors.current().orElse(null);
    }
}
