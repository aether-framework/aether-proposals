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

package de.splatgames.aether.proposals.server.discussion.anchor;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where a quoted passage stands in a later version of the proposal.
 *
 * <p>For {@link AnchorStatus#OUTDATED} the section, range and text are those of the last version in which the passage
 * was still found, and {@code outdatedIn} names the first version in which it was not. Instances are immutable and
 * thread-safe.
 *
 * @param status     what happened to the passage
 * @param revision   the version the position was worked out for
 * @param section    the key of the section the passage stands in
 * @param start      where it starts in that section's text
 * @param end        where it ends, exclusive
 * @param text       its words in that version; equal to the quote unless the status is {@link AnchorStatus#CHANGED}
 *                   (or an outdated passage that had changed before it was lost)
 * @param foundIn    the newest version in which the passage was found
 * @param outdatedIn the first version in which it was not found, {@code null} unless outdated
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AnchorPosition(@NotNull AnchorStatus status,
                             int revision,
                             @NotNull String section,
                             int start,
                             int end,
                             @NotNull String text,
                             int foundIn,
                             @Nullable Integer outdatedIn) {

    /**
     * Checks the values.
     *
     * @param status     what happened to the passage
     * @param revision   the version the position was worked out for
     * @param section    the key of the section the passage stands in
     * @param start      where it starts in that section's text
     * @param end        where it ends, exclusive
     * @param text       its words in that version; equal to the quote unless the status is {@link AnchorStatus#CHANGED}
     *                   (or an outdated passage that had changed before it was lost)
     * @param foundIn    the newest version in which the passage was found
     * @param outdatedIn the first version in which it was not found, {@code null} unless outdated
     * @throws NullPointerException     if a required argument is {@code null}
     * @throws IllegalArgumentException if an outdated position names no version it was lost in, or another one does
     */
    public AnchorPosition {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(text, "text");
        if ((status == AnchorStatus.OUTDATED) != (outdatedIn != null)) {
            throw new IllegalArgumentException("Exactly the outdated positions name the version they were lost in");
        }
    }
}
