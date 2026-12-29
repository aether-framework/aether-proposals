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

package de.splatgames.aether.proposals.server.discussion.review;

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A review round of a proposal: who opened it, on which version, until when.
 *
 * <p>A round opens by itself when the proposal enters a state of kind review and closes when it leaves it, so a
 * proposal in review has exactly one open round. Its end is the template's minimum review time counted from the
 * moment the proposal entered the state, moved later by every extension; the same time holds the moves that wait for
 * a minimum review time. Rounds opened by hand before rounds opened by themselves carry an announcement post of kind
 * {@code review}; a round opened by itself has none, and a page writes its line from these fields in the reader's
 * language.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param discussion the identifier of the discussion
 * @param round      the number of the round, from 1
 * @param postSeq    the number of the announcement post, or {@code null} for a round opened by itself
 * @param revision   the version under review, or {@code null} if none was published when the round opened
 * @param openedAt   when it was opened
 * @param openedBy   who opened it: the person, and the agent that acted for them
 * @param endsOn     the last day of the round, as it stands after every extension
 * @param endsAt     the moment the minimum review time runs out, after every extension, for an open round under a
 *                   template with a minimum review time; {@code null} otherwise
 * @param closed     whether the round is over: the proposal left review, or a decision closed it
 * @param extensions every extension, oldest first
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReviewRound(@NotNull UUID discussion,
                          int round,
                          @Nullable Integer postSeq,
                          @Nullable Integer revision,
                          @NotNull Instant openedAt,
                          @NotNull Actor openedBy,
                          @NotNull LocalDate endsOn,
                          @Nullable Instant endsAt,
                          boolean closed,
                          @NotNull @Unmodifiable List<ReviewExtension> extensions) {

    /**
     * Checks the values and copies the extensions.
     *
     * @param discussion the identifier of the discussion
     * @param round      the number of the round, from 1
     * @param postSeq    the number of the announcement post, or {@code null}
     * @param revision   the version under review, or {@code null}
     * @param openedAt   when it was opened
     * @param openedBy   who opened it
     * @param endsOn     the last day of the round, as it stands after every extension
     * @param endsAt     the moment the minimum review time runs out, or {@code null}
     * @param closed     whether the round is over
     * @param extensions every extension, oldest first
     * @throws NullPointerException if an argument other than {@code postSeq}, {@code revision} or {@code endsAt} is
     *                              {@code null}
     */
    public ReviewRound {
        Objects.requireNonNull(discussion, "discussion");
        Objects.requireNonNull(openedAt, "openedAt");
        Objects.requireNonNull(openedBy, "openedBy");
        Objects.requireNonNull(endsOn, "endsOn");
        extensions = List.copyOf(extensions);
    }

    /**
     * Returns how many days the extensions moved the end in all: the sum of every extension's step from its old to its
     * new last day.
     *
     * @return the days, 0 without an extension
     */
    public long extendedDays() {
        long days = 0;
        for (final ReviewExtension extension : this.extensions) {
            days += ChronoUnit.DAYS.between(extension.oldEndsOn(), extension.newEndsOn());
        }
        return days;
    }

    /**
     * Returns the round with its end as it stands now.
     *
     * @param day    the last day
     * @param moment the moment the minimum review time runs out, or {@code null}
     * @return the round with the given end
     * @throws NullPointerException if {@code day} is {@code null}
     */
    @NotNull
    public ReviewRound withEnd(@NotNull final LocalDate day, @Nullable final Instant moment) {
        return new ReviewRound(this.discussion, this.round, this.postSeq, this.revision, this.openedAt,
                this.openedBy, day, moment, this.closed, this.extensions);
    }
}
