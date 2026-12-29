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
package de.splatgames.aether.proposals.server.proposal.visit;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.revision.VersionListener;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Remembers the newest version of a proposal each signed-in person has seen.
 *
 * <p>The marker only moves forward: a page that was open on an older version and reports it late never takes back
 * a newer visit. A person who never opened the proposal has seen version 0, and whoever publishes a version has
 * seen it.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class VisitService implements VersionListener {

    /**
     * Finds proposals and checks access.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Reads and writes the markers.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service with the application's clock.
     *
     * @param lookup   finds proposals
     * @param database reads and writes the markers
     * @param clock    the application's clock, if any
     */
    @Autowired
    public VisitService(@NotNull final ProposalLookup lookup, @NotNull final JdbcClient database,
                        @NotNull final ObjectProvider<Clock> clock) {
        this(lookup, database, clock.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Creates the service with a given clock.
     *
     * @param lookup   finds proposals
     * @param database reads and writes the markers
     * @param clock    tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public VisitService(@NotNull final ProposalLookup lookup, @NotNull final JdbcClient database,
                        @NotNull final Clock clock) {
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.database = Objects.requireNonNull(database, "database");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the newest version of a proposal the asker has seen.
     *
     * @param actor  who asks, or {@code null}
     * @param key    the project key
     * @param number the proposal number
     * @return the version, 0 if the asker never saw one
     * @throws ApiException {@code 401} if nobody is signed in; {@code 404} if there is no such proposal or the asker
     *                      may not read it
     */
    public int seen(@Nullable final Actor actor, @NotNull final String key, final int number) {
        final Actor reader = ProposalLookup.signedIn(actor);
        final Located located = this.lookup.find(reader, key, number, ProposalAction.READ);
        return this.database.sql("SELECT version FROM proposal_seen WHERE proposal_id = ? AND person_id = ?")
                .params(located.proposal().id(), reader.person().value()).query(Integer.class).optional().orElse(0);
    }

    /**
     * Notes that the asker has seen a version of a proposal. A newer version seen before stays.
     *
     * @param actor   who asks, or {@code null}
     * @param key     the project key
     * @param number  the proposal number
     * @param version the version seen, from 1 to the newest
     * @return the newest version the asker has seen now
     * @throws ApiException {@code 401} if nobody is signed in; {@code 404} if there is no such proposal or the asker
     *                      may not read it; {@code 422} if the proposal has no such version
     */
    public int markSeen(@Nullable final Actor actor, @NotNull final String key, final int number, final int version) {
        final Actor reader = ProposalLookup.signedIn(actor);
        final Located located = this.lookup.find(reader, key, number, ProposalAction.READ);
        final int head = located.proposal().headRevision();
        if (version < 1 || version > head) {
            throw ApiException.invalid(located.displayNumber() + " has no version " + version);
        }
        return this.advance(located.proposal().id(), reader.person().value(), version);
    }

    /**
     * Notes that whoever published a version has seen it, in the version's transaction: a person's own version is
     * never news to them. An agent publishes for its person, so the person has seen it.
     *
     * @param located  the proposal, locked
     * @param revision the new version
     */
    @Override
    public void published(@NotNull final Located located, @NotNull final Revision revision) {
        this.advance(located.proposal().id(), revision.author().person().value(), revision.number());
    }

    /**
     * Moves a person's marker forward to a version; a newer version seen before stays.
     *
     * @param proposal the proposal's identifier
     * @param person   the person's identifier
     * @param version  the version seen
     * @return the newest version the person has seen now
     */
    private int advance(@NotNull final UUID proposal, @NotNull final UUID person, final int version) {
        return this.database.sql("INSERT INTO proposal_seen (proposal_id, person_id, version, seen_at) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT (proposal_id, person_id) DO UPDATE SET "
                        + "version = GREATEST(proposal_seen.version, EXCLUDED.version), seen_at = EXCLUDED.seen_at "
                        + "RETURNING version")
                .params(proposal, person, version, Timestamp.from(this.clock.instant()))
                .query(Integer.class).single();
    }
}
