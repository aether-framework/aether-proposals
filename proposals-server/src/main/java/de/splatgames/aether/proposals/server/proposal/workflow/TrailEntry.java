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

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One entry of a proposal's decision trail. Entries are numbered from 1 per proposal, written once and never changed;
 * a correction is a new entry.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The first entry is of kind {@link TrailKind#CREATED}, has no {@code from} and names the first state.</li>
 *   <li>Leaving out the {@link TrailKind#ASKED} entries, every later entry's {@code from} is the previous entry's
 *       {@code to}, and the newest entry's {@code to} is the proposal's current state.</li>
 *   <li>An {@link TrailKind#ASKED} entry's {@code from} is the state the proposal was in at that moment, and its
 *       {@code to} the state asked for; it moves nothing.</li>
 *   <li>A {@link TrailKind#REVIEW_OPENED} or {@link TrailKind#REVIEW_EXTENDED} entry has the current state as both
 *       {@code from} and {@code to}; it moves nothing and keeps the chain above intact.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param seq             the number within the proposal, from 1
 * @param kind            what the entry records
 * @param at              when
 * @param actor           who acted, and whether through an agent
 * @param from            the key of the state before, {@code null} for the creation
 * @param to              the key of the state after
 * @param reason          the reason the actor wrote; empty if none was asked for or given
 * @param revision        the number of the newest published version at that moment, {@code null} if there was none
 * @param templateVersion the template version the state keys belong to
 * @param openPositions   the concerns and objections that counted on that version at that moment, including those
 *                        carried over from earlier versions, each with the version it was taken on; ordered by
 *                        person
 * @param reasonHidden    whether the reason was left out because the entry belongs to a decision whose post a
 *                        moderator hid and the reader may not read it; the reason is then empty
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TrailEntry(int seq,
                         @NotNull TrailKind kind,
                         @NotNull Instant at,
                         @NotNull Actor actor,
                         @Nullable String from,
                         @NotNull String to,
                         @NotNull String reason,
                         @Nullable Integer revision,
                         int templateVersion,
                         @NotNull @Unmodifiable List<HeldPosition> openPositions,
                         boolean reasonHidden) {

    /**
     * Checks the values and copies the positions.
     *
     * @param seq             the number
     * @param kind            the kind
     * @param at              the time
     * @param actor           the actor
     * @param from            the state before, or {@code null}
     * @param to              the state after
     * @param reason          the reason
     * @param revision        the version, or {@code null}
     * @param templateVersion the template version
     * @param openPositions   the held concerns and objections
     * @param reasonHidden    whether the reason was left out
     * @throws NullPointerException if a required argument is {@code null}
     */
    public TrailEntry {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(reason, "reason");
        openPositions = List.copyOf(openPositions);
    }

    /**
     * Creates an entry as it is written, with its reason.
     *
     * @param seq             the number
     * @param kind            the kind
     * @param at              the time
     * @param actor           the actor
     * @param from            the state before, or {@code null}
     * @param to              the state after
     * @param reason          the reason
     * @param revision        the version, or {@code null}
     * @param templateVersion the template version
     * @param openPositions   the held concerns and objections
     * @throws NullPointerException if a required argument is {@code null}
     */
    public TrailEntry(final int seq, @NotNull final TrailKind kind, @NotNull final Instant at,
                      @NotNull final Actor actor, @Nullable final String from, @NotNull final String to,
                      @NotNull final String reason, @Nullable final Integer revision, final int templateVersion,
                      @NotNull final List<HeldPosition> openPositions) {
        this(seq, kind, at, actor, from, to, reason, revision, templateVersion, openPositions, false);
    }

    /**
     * Returns this entry without its reason, for a reader who may not read the hidden decision it belongs to.
     *
     * @return the same entry with an empty reason, marked as left out
     */
    @NotNull
    public TrailEntry withoutReason() {
        return new TrailEntry(this.seq, this.kind, this.at, this.actor, this.from, this.to, "", this.revision,
                this.templateVersion, this.openPositions, true);
    }
}
