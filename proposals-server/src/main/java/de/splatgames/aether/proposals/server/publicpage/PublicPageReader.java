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

package de.splatgames.aether.proposals.server.publicpage;

import de.splatgames.aether.proposals.server.discussion.Discussion;
import de.splatgames.aether.proposals.server.discussion.DiscussionKind;
import de.splatgames.aether.proposals.server.discussion.DiscussionService;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostPage;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.DecisionView;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionViews;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.project.people.PersonName;
import de.splatgames.aether.proposals.server.project.people.ProjectPeople;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalPage;
import de.splatgames.aether.proposals.server.proposal.ProposalService;
import de.splatgames.aether.proposals.server.proposal.PublishedVersion;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Reads what a public page shows, as a reader who is not signed in sees it.
 *
 * <p>Every read goes through the same services the interface uses, for nobody: they answer only public projects and
 * report a private project exactly like a missing one. The reader checks the project's visibility once more on top,
 * so a page can never show a private project, whoever asks. Hidden posts are left out; a decision whose post was
 * hidden keeps its line but loses its reason, as for any reader who may not see hidden posts. People are named only
 * where the project names them to everybody: those who acted in it.
 *
 * <p>The class is thread-safe; it holds only thread-safe services.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class PublicPageReader {

    /**
     * The proposals or topics one page lists.
     */
    static final int PAGE_SIZE = 100;

    /**
     * The posts one page of a discussion shows at most; the application shows the rest.
     */
    static final int MAX_POSTS = 1000;

    /**
     * The posts asked for at once.
     */
    private static final int POST_BATCH = 200;

    /**
     * The people named at once.
     */
    private static final int NAME_BATCH = 100;

    /**
     * Finds projects and proposals.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Lists proposals and their versions.
     */
    @NotNull
    private final ProposalService proposals;

    /**
     * Finds discussions.
     */
    @NotNull
    private final DiscussionService discussions;

    /**
     * Lists posts.
     */
    @NotNull
    private final PostService posts;

    /**
     * Reads decisions.
     */
    @NotNull
    private final DiscussionViews views;

    /**
     * Names people.
     */
    @NotNull
    private final ProjectPeople people;

    /**
     * Reads in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Creates the reader.
     *
     * @param lookup      finds projects and proposals
     * @param proposals   lists proposals and their versions
     * @param discussions finds discussions
     * @param posts       lists posts
     * @param views       reads decisions
     * @param people      names people
     * @param snapshot    reads in one snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    public PublicPageReader(@NotNull final ProposalLookup lookup, @NotNull final ProposalService proposals,
                            @NotNull final DiscussionService discussions, @NotNull final PostService posts,
                            @NotNull final DiscussionViews views, @NotNull final ProjectPeople people,
                            @NotNull final ReadSnapshot snapshot) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.discussions = Objects.requireNonNull(discussions, "discussions");
        this.posts = Objects.requireNonNull(posts, "posts");
        this.views = Objects.requireNonNull(views, "views");
        this.people = Objects.requireNonNull(people, "people");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    /**
     * Reads a page for a reader who is not signed in.
     *
     * @param route the page
     * @param below for the lists of proposals and topics, the number to list below, or {@code null} for the newest
     * @return what the page shows, or empty if there is no such page in a public project
     * @throws NullPointerException if {@code route} is {@code null}
     */
    @NotNull
    Optional<PageData> read(@NotNull final PublicRoute route, @Nullable final Integer below) {
        Objects.requireNonNull(route, "route");
        return found(() -> this.snapshot.read(() -> switch (route) {
            case PublicRoute.ProjectPage page -> this.project(page.project(), below);
            case PublicRoute.ProposalPage page -> this.proposal(page.project(), page.number());
            case PublicRoute.HistoryPage page -> this.history(page.project(), page.number());
            case PublicRoute.TopicsPage page -> this.topics(page.project(), below);
            case PublicRoute.TopicPage page -> this.topic(page.project(), page.number());
        }));
    }

    /**
     * Tells whether a signed-in person may read the private project of a page, so the application draws it for them.
     *
     * <p>A public project is no such case: what it does not show as a public page does not exist, for everybody.
     *
     * @param actor the signed-in person
     * @param route the page
     * @return {@code true} if the project is private and they may read it
     * @throws NullPointerException if an argument is {@code null}
     */
    boolean readable(@NotNull final Actor actor, @NotNull final PublicRoute route) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(route, "route");
        return this.snapshot.read(() -> found(() -> this.lookup.project(actor, route.project(), ProposalAction.READ))
                .filter(project -> project.visibility() != Visibility.PUBLIC).isPresent());
    }

    /**
     * Runs a read and turns a missing page into an empty result.
     *
     * @param read the read
     * @param <T>  the type of the result
     * @return the result, or empty if the read found no page
     */
    @NotNull
    private static <T> Optional<T> found(@NotNull final Supplier<T> read) {
        try {
            return Optional.of(read.get());
        } catch (final ApiException exception) {
            if (exception.status() == HttpStatus.NOT_FOUND) {
                return Optional.empty();
            }
            throw exception;
        }
    }

    /**
     * Reads a public project.
     *
     * @param key the key
     * @return the project
     * @throws ApiException if there is no such public project
     */
    @NotNull
    private Project publicProject(@NotNull final String key) {
        final Project project = this.lookup.project(null, key, ProposalAction.READ);
        if (project.visibility() != Visibility.PUBLIC) {
            throw ApiException.notFound("There is no project " + key);
        }
        return project;
    }

    /**
     * Reads a project's overview.
     *
     * @param key   the key
     * @param below the number to list below, or {@code null}
     * @return the overview
     */
    @NotNull
    private PageData project(@NotNull final String key, @Nullable final Integer below) {
        final Project project = this.publicProject(key);
        final ProposalPage page = this.proposals.page(null, key, below, PAGE_SIZE);
        return new ProjectData(project, this.lookup.template(project), page.items(), page.below());
    }

    /**
     * Reads a proposal with its newest version, its decision and its discussion.
     *
     * @param key    the key
     * @param number the proposal number
     * @return the proposal
     */
    @NotNull
    private PageData proposal(@NotNull final String key, final int number) {
        this.publicProject(key);
        final Located located = this.lookup.find(null, key, number, ProposalAction.READ);
        final PublishedVersion published = located.proposal().headRevision() == 0 ? null
                : this.proposals.revision(null, key, number, located.proposal().headRevision());
        final ProjectDiscussion discussion = this.discussions.forProposal(null, key, number);
        final List<DecisionView> decisions = this.views.decisions(null, discussion);
        final PostThread thread = this.thread(key, discussion);
        final Set<UUID> named = new LinkedHashSet<>(thread.people());
        if (published != null) {
            named.add(published.revision().author().person().value());
            for (final var field : published.template().fields()) {
                final String value = published.revision().content().field(field.key());
                if (field.type() == FieldType.PERSON) {
                    PublicPageWriter.uuid(value).ifPresent(named::add);
                }
            }
        }
        decisions.forEach(decision -> named.add(decision.decidedBy().person().value()));
        return new ProposalData(located, this.lookup.template(located.project()), published,
                decisions.isEmpty() ? null : decisions.getLast(), thread.posts(), thread.more(),
                this.names(located.project(), named));
    }

    /**
     * Reads a proposal's published versions.
     *
     * @param key    the key
     * @param number the proposal number
     * @return the versions
     */
    @NotNull
    private PageData history(@NotNull final String key, final int number) {
        this.publicProject(key);
        final Located located = this.lookup.find(null, key, number, ProposalAction.READ);
        final List<Revision> revisions = this.proposals.revisions(null, key, number).reversed();
        final Set<UUID> named = new LinkedHashSet<>();
        revisions.forEach(revision -> named.add(revision.author().person().value()));
        return new HistoryData(located, revisions, this.names(located.project(), named));
    }

    /**
     * Reads a project's topics.
     *
     * @param key   the key
     * @param below the number to list below, or {@code null}
     * @return the topics
     */
    @NotNull
    private PageData topics(@NotNull final String key, @Nullable final Integer below) {
        final Project project = this.publicProject(key);
        final DiscussionService.TopicPage page = this.discussions.topics(null, key, below, null, null, PAGE_SIZE);
        final Set<UUID> named = new LinkedHashSet<>();
        page.topics().forEach(topic -> named.add(topic.createdBy().person().value()));
        return new TopicsData(project, page.topics(), page.next(), this.names(project, named));
    }

    /**
     * Reads a topic and its posts.
     *
     * @param key    the key
     * @param number the discussion number
     * @return the topic
     * @throws ApiException if the number names a proposal's discussion
     */
    @NotNull
    private PageData topic(@NotNull final String key, final int number) {
        final Project project = this.publicProject(key);
        final ProjectDiscussion found = this.discussions.get(null, key, number);
        if (found.discussion().kind() != DiscussionKind.TOPIC) {
            throw ApiException.notFound("There is no topic " + number);
        }
        final PostThread thread = this.thread(key, found);
        final Set<UUID> named = new LinkedHashSet<>(thread.people());
        named.add(found.discussion().createdBy().person().value());
        if (found.discussion().resolution() != null) {
            named.add(found.discussion().resolution().by().person().value());
        }
        return new TopicData(project, found.discussion(), thread.posts(), thread.more(), this.names(project, named));
    }

    /**
     * Reads the visible posts of a discussion, up to {@link #MAX_POSTS}.
     *
     * @param key        the project key
     * @param discussion the discussion
     * @return the posts in order, without hidden ones, and whether more follow
     */
    @NotNull
    private PostThread thread(@NotNull final String key, @NotNull final ProjectDiscussion discussion) {
        final List<Post> shown = new ArrayList<>();
        final Set<UUID> authors = new LinkedHashSet<>();
        int after = 0;
        int read = 0;
        while (true) {
            final PostPage page = this.posts.page(null, key, discussion.discussion().number(), after, POST_BATCH);
            for (final Post post : page.posts()) {
                if (post.hidden() == null) {
                    shown.add(post);
                    authors.add(post.author().person().value());
                }
            }
            read += page.posts().size();
            if (page.next() == null) {
                return new PostThread(shown, false, authors);
            }
            if (read >= MAX_POSTS) {
                return new PostThread(shown, true, authors);
            }
            after = page.next();
        }
    }

    /**
     * Names the people a page shows, as the project names them to everybody.
     *
     * @param project the project
     * @param ids     the people
     * @return the names by identifier; people the project does not name are missing
     */
    @NotNull
    @Unmodifiable
    private Map<UUID, PersonName> names(@NotNull final Project project, @NotNull final Set<UUID> ids) {
        final Map<UUID, PersonName> names = new HashMap<>();
        final List<UUID> all = List.copyOf(ids);
        for (int start = 0; start < all.size(); start += NAME_BATCH) {
            for (final PersonName name : this.people.named(project.id(),
                    all.subList(start, Math.min(all.size(), start + NAME_BATCH)), false)) {
                names.put(name.id(), name);
            }
        }
        return Map.copyOf(names);
    }

    /**
     * The visible posts of a discussion.
     *
     * @param posts  the posts in order
     * @param more   whether more posts follow than were read
     * @param people the authors
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PostThread(@NotNull List<Post> posts, boolean more, @NotNull Set<UUID> people) {
    }

    /**
     * What a public page shows.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface PageData {
    }

    /**
     * A project's overview.
     *
     * @param project   the project
     * @param template  its current template, which names the states
     * @param proposals its proposals, newest first
     * @param below     the number to list below for older proposals, or {@code null} if there are none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ProjectData(@NotNull Project project, @NotNull TemplateDefinition template,
                       @NotNull @Unmodifiable List<Located> proposals, @Nullable Integer below) implements PageData {
    }

    /**
     * A proposal.
     *
     * @param located   the proposal
     * @param template  the project's current template, which names the states
     * @param published its newest version, or {@code null} if none is published
     * @param decision  its latest decision, or {@code null} if it has none
     * @param posts     its discussion's visible posts, in order
     * @param more      whether more posts follow than are shown
     * @param names     the names of the people shown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ProposalData(@NotNull Located located, @NotNull TemplateDefinition template,
                        @Nullable PublishedVersion published, @Nullable DecisionView decision,
                        @NotNull @Unmodifiable List<Post> posts, boolean more,
                        @NotNull @Unmodifiable Map<UUID, PersonName> names) implements PageData {
    }

    /**
     * A proposal's published versions.
     *
     * @param located   the proposal
     * @param revisions its versions, newest first
     * @param names     the names of the people shown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record HistoryData(@NotNull Located located, @NotNull @Unmodifiable List<Revision> revisions,
                       @NotNull @Unmodifiable Map<UUID, PersonName> names) implements PageData {
    }

    /**
     * A project's topics.
     *
     * @param project the project
     * @param topics  its topics, newest first
     * @param next    the number to list below for older topics, or {@code null} if there are none
     * @param names   the names of the people shown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TopicsData(@NotNull Project project, @NotNull @Unmodifiable List<Discussion> topics,
                      @Nullable Integer next, @NotNull @Unmodifiable Map<UUID, PersonName> names)
            implements PageData {
    }

    /**
     * A topic.
     *
     * @param project the project
     * @param topic   the topic
     * @param posts   its visible posts, in order
     * @param more    whether more posts follow than are shown
     * @param names   the names of the people shown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TopicData(@NotNull Project project, @NotNull Discussion topic, @NotNull @Unmodifiable List<Post> posts,
                     boolean more, @NotNull @Unmodifiable Map<UUID, PersonName> names) implements PageData {
    }
}
