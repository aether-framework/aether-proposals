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

import de.splatgames.aether.proposals.server.discussion.access.DiscussionPermissions;
import de.splatgames.aether.proposals.server.discussion.anchor.AnchorTracker;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernService;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionRepository;
import de.splatgames.aether.proposals.server.discussion.decision.DecisionService;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvent;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEventRecorder;
import de.splatgames.aether.proposals.server.discussion.event.DiscussionEvents;
import de.splatgames.aether.proposals.server.discussion.event.PersonDirectory;
import de.splatgames.aether.proposals.server.discussion.post.PostRepository;
import de.splatgames.aether.proposals.server.discussion.post.PostService;
import de.splatgames.aether.proposals.server.discussion.read.ReadRepository;
import de.splatgames.aether.proposals.server.discussion.read.ReadService;
import de.splatgames.aether.proposals.server.discussion.review.ReviewRepository;
import de.splatgames.aether.proposals.server.discussion.review.ReviewService;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.proposal.DraftEdit;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import de.splatgames.aether.proposals.server.testing.AllowAllDiscussionPermissions;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The discussion services wired by hand on the shared database, with a test clock, a chosen permission double and a
 * list that records every published event.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DiscussionRig {

    /**
     * The owner of every project the rig creates; also its decider.
     */
    @NotNull
    public static final Actor OWNER = Actor.person(new PersonId(UUID.fromString(
            "00000000-0000-0000-0000-0000000000d1")));

    /**
     * The proposal services.
     */
    @NotNull
    public final ProposalRig core;

    /**
     * The clock.
     */
    @NotNull
    public final TestClock clock;

    /**
     * Opens, resolves and promotes discussions.
     */
    @NotNull
    public final DiscussionService discussions;

    /**
     * Writes posts.
     */
    @NotNull
    public final PostService posts;

    /**
     * Settles concerns.
     */
    @NotNull
    public final ConcernService concerns;

    /**
     * Opens review rounds.
     */
    @NotNull
    public final ReviewService reviews;

    /**
     * Makes decisions.
     */
    @NotNull
    public final DecisionService decisions;

    /**
     * Keeps read markers.
     */
    @NotNull
    public final ReadService reads;

    /**
     * Stores discussions.
     */
    @NotNull
    public final DiscussionRepository discussionRows;

    /**
     * Stores posts.
     */
    @NotNull
    public final PostRepository postRows;

    /**
     * Stores decisions.
     */
    @NotNull
    public final DecisionRepository decisionRows;

    /**
     * Stores review rounds.
     */
    @NotNull
    public final ReviewRepository reviewRows;

    /**
     * Follows quotes.
     */
    @NotNull
    public final AnchorTracker anchors;

    /**
     * Every event published, in order.
     */
    @NotNull
    public final List<DiscussionEvent> events = new CopyOnWriteArrayList<>();

    /**
     * The accounts the person directory knows, by user name; empty unless a test adds some.
     */
    @NotNull
    public final Map<String, PersonId> people = new ConcurrentHashMap<>();

    /**
     * Creates the rig with permissions that allow everything.
     *
     * @param database     the database
     * @param transactions runs transactions
     * @param clock        the clock
     */
    public DiscussionRig(@NotNull final JdbcClient database, @NotNull final TransactionTemplate transactions,
                         @NotNull final TestClock clock) {
        this(database, transactions, clock, new AllowAllDiscussionPermissions());
    }

    /**
     * Creates the rig.
     *
     * @param database     the database
     * @param transactions runs transactions
     * @param clock        the clock
     * @param permissions  the discussion permissions
     */
    public DiscussionRig(@NotNull final JdbcClient database, @NotNull final TransactionTemplate transactions,
                         @NotNull final TestClock clock, @NotNull final DiscussionPermissions permissions) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.core = new ProposalRig(database, transactions, clock);
        final ProposalLookup lookup = new ProposalLookup(this.core.projects, this.core.projectRows,
                this.core.proposalRows, new TemplateStore(database));
        final ReadSnapshot snapshot = new ReadSnapshot(Objects.requireNonNull(
                transactions.getTransactionManager()));
        this.discussionRows = new DiscussionRepository(database);
        this.postRows = new PostRepository(database);
        this.decisionRows = new DecisionRepository(database);
        this.reviewRows = new ReviewRepository(database);
        final DiscussionAccess access = new DiscussionAccess(this.core.projects, this.core.projectRows,
                this.discussionRows, this.core.proposalRows, permissions);
        final StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("directory", (PersonDirectory) name -> Optional.ofNullable(this.people.get(name)));
        final DiscussionEvents publisher = new DiscussionEvents(event -> {
            if (event instanceof DiscussionEvent discussionEvent) {
                this.events.add(discussionEvent);
            }
        }, beans.getBeanProvider(PersonDirectory.class), beans.getBeanProvider(DiscussionEventRecorder.class));
        this.anchors = new AnchorTracker(this.core.revisionRows, lookup);
        this.posts = new PostService(access, this.discussionRows, this.postRows, this.core.proposalRows,
                this.anchors, publisher, transactions, snapshot, clock);
        this.concerns = new ConcernService(access, this.postRows, this.posts, lookup, publisher, transactions, clock);
        this.reviews = new ReviewService(access, this.discussionRows, this.reviewRows, lookup,
                this.core.trailRows, transactions, snapshot, clock);
        this.core.stateListeners.add(this.reviews);
        this.decisions = new DecisionService(access, this.discussionRows, this.postRows, this.posts,
                this.decisionRows, this.reviewRows, this.core.states, lookup, this.core.proposalRows,
                this.core.revisionRows, publisher, transactions, snapshot);
        this.reads = new ReadService(access, new ReadRepository(database), transactions, snapshot, clock,
                read -> { });
        this.discussions = new DiscussionService(access, this.discussionRows, this.posts, this.core.proposals,
                transactions, snapshot, clock);
    }

    /**
     * Creates a project owned and decided by {@link #OWNER}.
     *
     * @param template its template
     * @return the project
     */
    @NotNull
    public Project project(@NotNull final TemplateDefinition template) {
        return this.core.projects.create(OWNER, new NewProject(ProposalRig.uniqueKey("talk"), "Talk",
                Visibility.PUBLIC, "T", 4, Set.of(), template));
    }

    /**
     * Creates a proposal in a project of the simple preset with one published version, in review. Required sections
     * that are not given get a placeholder text.
     *
     * @param project  the project
     * @param sections the section texts of the first version
     * @return the proposal number
     */
    public int proposalInReview(@NotNull final Project project, @NotNull final Map<String, String> sections) {
        final int number = this.core.proposals.create(OWNER, project.key(), "Typed attributes", null).proposal()
                .number();
        final Map<String, String> complete = new java.util.LinkedHashMap<>(Map.of("summary", "Summary.", "motivation",
                "Motivation.", "design", "Design."));
        complete.putAll(sections);
        this.publish(project, number, complete);
        this.core.states.change(OWNER, project.key(), number, "draft", "review", "");
        return number;
    }

    /**
     * Publishes a new version of a proposal with the given sections.
     *
     * @param project  the project
     * @param number   the proposal number
     * @param sections the section texts
     * @return the new version's number
     */
    public int publish(@NotNull final Project project, final int number, @NotNull final Map<String, String> sections) {
        final long draft = this.core.proposalRows.find(project.id(), number).orElseThrow().draftVersion();
        final Project fresh = this.core.projectRows.find(project.key()).orElseThrow();
        this.core.proposals.saveDraft(OWNER, project.key(), number, new DraftEdit(draft, fresh.templateVersion(),
                "Typed attributes", null, Map.of(), sections));
        return this.core.proposals.publish(OWNER, project.key(), number, draft + 1, "v").number();
    }

    /**
     * Returns the discussion number of a proposal.
     *
     * @param project the project
     * @param number  the proposal number
     * @return the discussion number
     */
    public int discussionOf(@NotNull final Project project, final int number) {
        return this.discussions.forProposal(OWNER, project.key(), number).discussion().number();
    }

    /**
     * Returns a new person.
     *
     * @return an actor with a random identifier
     */
    @NotNull
    public static Actor someone() {
        return Actor.person(new PersonId(UUID.randomUUID()));
    }

    /**
     * Returns the instant the rig's clocks start at.
     *
     * @return the start
     */
    @NotNull
    public static Instant start() {
        return Instant.parse("2026-12-01T09:00:00Z");
    }
}
