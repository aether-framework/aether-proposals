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

/**
 * Where a post quotes the proposal text, as it was when the post was written: the passage of one section of one
 * version, its exact words and some text on either side.
 *
 * <p>An anchor is stored once and never changed. Where its passage stands in later versions is worked out from it
 * ({@link AnchorMapper}); the original quote stays as it is, so a reader always sees what the post answered.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param section  the key of the section, as the template named it when the post was written
 * @param revision the number of the version quoted from
 * @param start    where the passage starts in that version's section text, in UTF-16 units from 0
 * @param end      where it ends, exclusive; greater than {@code start}
 * @param quote    the passage's words, exactly as that version holds them
 * @param prefix   up to {@value AnchorMapper#CONTEXT} characters before the passage
 * @param suffix   up to {@value AnchorMapper#CONTEXT} characters after the passage
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnchorPosition
 */
public record Anchor(@NotNull String section,
                     int revision,
                     int start,
                     int end,
                     @NotNull String quote,
                     @NotNull String prefix,
                     @NotNull String suffix) {

    /**
     * Checks the values.
     *
     * @param section  the key of the section, as the template named it when the post was written
     * @param revision the number of the version quoted from
     * @param start    where the passage starts in that version's section text, in UTF-16 units from 0
     * @param end      where it ends, exclusive; greater than {@code start}
     * @param quote    the passage's words, exactly as that version holds them
     * @param prefix   up to {@value AnchorMapper#CONTEXT} characters before the passage
     * @param suffix   up to {@value AnchorMapper#CONTEXT} characters after the passage
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the range is empty or negative, its length differs from the quote's, or the
     *                                  revision is below 1
     */
    public Anchor {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(quote, "quote");
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(suffix, "suffix");
        if (revision < 1 || start < 0 || end <= start || end - start != quote.length()) {
            throw new IllegalArgumentException("An anchor needs a version from 1 and a range of the quote's length, "
                    + "not version " + revision + " and " + start + ".." + end + " for " + quote.length()
                    + " characters");
        }
    }
}
