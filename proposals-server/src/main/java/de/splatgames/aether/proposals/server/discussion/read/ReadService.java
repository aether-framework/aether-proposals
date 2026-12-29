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

package de.splatgames.aether.proposals.server.discussion.read;

import de.splatgames.aether.proposals.server.discussion.Discussion;
import de.splatgames.aether.proposals.server.discussion.DiscussionAccess;
import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import de.splatgames.aether.proposals.server.discussion.access.DiscussionAction;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells people what is new in a discussion since their last visit, and remembers what they read.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Each person has one marker per discussion: the last post they read. It only moves forward, also when two
 *       tabs mark at the same time.</li>
 *   <li>Unread are the visible posts by others after the marker; a person's own posts are never new to them.</li>
 *   <li>A marker cannot point past the newest post.</li>
 * </ul>
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ReadService {

    /**
     * Finds discussions and checks permissions.
     */
    @NotNull
    private final DiscussionAccess access;

    /**
     * Stores the markers.
     */
    @NotNull
    private final ReadRepository reads;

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
     * Tells the rest of the application about every read, inside its transaction.
     */
    @NotNull
    private final ApplicationEventPublisher published;

    /**
     * Creates the service with the application's clock, or UTC without one.
     *
     * @param access       finds discussions and checks permissions
     * @param reads        stores the markers
     * @param transactions runs the writes in transactions
     * @param snapshot     runs reads in one snapshot
     * @param clock        the application's clock, if any
     * @param published    tells the rest of the application about every read
     */
    @Autowired
    public ReadService(@NotNull final DiscussionAccess access, @NotNull final ReadRepository reads,
                       @NotNull final TransactionTemplate transactions, @NotNull final ReadSnapshot snapshot,
                       @NotNull final ObjectProvider<Clock> clock, @NotNull final ApplicationEventPublisher published) {
        this(access, reads, transactions, snapshot, clock.getIfAvailable(Clock::systemUTC), published);
    }

    /**
     * Creates the service with a given clock.
     *
     * @param access       finds discussions and checks permissions
     * @param reads        stores the markers
     * @param transactions runs the writes in transactions
     * @param snapshot     runs reads in one snapshot
     * @param clock        tells the time
     * @param published    tells the rest of the application about every read, as a {@link DiscussionRead}
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReadService(@NotNull final DiscussionAccess access, @NotNull final ReadRepository reads,
                       @NotNull final TransactionTemplate transactions, @NotNull final ReadSnapshot snapshot,
                       @NotNull final Clock clock, @NotNull final ApplicationEventPublisher published) {
        this.access = Objects.requireNonNull(access, "access");
        this.reads = Objects.requireNonNull(reads, "reads");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.published = Objects.requireNonNull(published, "published");
    }

    /**
     * Tells a person what is new in a discussion.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @return the person's marker
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the discussion is missing or hidden; {@code 401} without a sign-in
     */
    @NotNull
    public ReadMarker marker(@Nullable final Actor actor, @NotNull final String key, final int number) {
        final Actor reader = DiscussionAccess.signedIn(actor);
        return this.snapshot.read(() -> {
            final Discussion discussion = this.access.find(reader, key, number, DiscussionAction.READ).discussion();
            return this.reads.marker(discussion.id(), reader.person(), discussion.lastSeq());
        });
    }

    /**
     * Marks a discussion as read up to a post and tells the application with a {@link DiscussionRead}, so the inbox
     * entries it covers count as read too. A marker already further stays where it is.
     *
     * @param actor  who read, or {@code null}
     * @param key    the project key
     * @param number the discussion number
     * @param upTo   the number of the last post read
     * @return the marker afterwards
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws ApiException         {@code 404} if the discussion is missing or hidden; {@code 401} without a sign-in;
     *                              {@code 422} for a post number below 0 or past the newest post
     */
    @NotNull
    public ReadMarker markRead(@Nullable final Actor actor, @NotNull final String key, final int number,
                               final int upTo) {
        final Actor reader = DiscussionAccess.signedIn(actor);
        return Objects.requireNonNull(this.transactions.execute(status -> {
            final ProjectDiscussion found = this.access.find(reader, key, number, DiscussionAction.READ);
            final Discussion discussion = found.discussion();
            if (upTo < 0 || upTo > discussion.lastSeq()) {
                throw ApiException.invalid(found.label() + " has posts 1 to " + discussion.lastSeq() + "; it "
                        + "cannot be read up to " + upTo);
            }
            final Instant at = this.clock.instant();
            final int marker = this.reads.mark(discussion.id(), reader.person(), upTo, at);
            this.published.publishEvent(new DiscussionRead(discussion.project(), discussion.number(),
                    reader.person(), marker, at));
            return this.reads.marker(discussion.id(), reader.person(), discussion.lastSeq());
        }));
    }
}
