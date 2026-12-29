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

package de.splatgames.aether.proposals.server.discussion.post;

import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What a post quotes of an earlier post in its discussion, as it was written, and how the quoted post stands now.
 *
 * <p>The excerpt is a copy taken when the quoting post was written. It is never changed: an edit of the quoted post
 * leaves it as it was, and {@link #changed()} tells the reader that the original reads differently now. Posts are
 * never deleted, so the quoted post always exists; a moderator may hide it, which {@link #sourceHidden()} tells.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param seq           the number of the quoted post in the discussion
 * @param author        who wrote the quoted post
 * @param version       the wording of the quoted post the excerpt was taken from
 * @param excerpt       the quoted words, as Markdown
 * @param sourceVersion the newest wording of the quoted post
 * @param sourceHidden  whether a moderator hid the quoted post
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QuoteOfPost
 */
public record QuotedPost(int seq,
                         @NotNull PersonId author,
                         int version,
                         @NotNull String excerpt,
                         int sourceVersion,
                         boolean sourceHidden) {

    /**
     * The most characters an excerpt holds; a whole post that is longer is cut at a word before it.
     */
    public static final int MAX_EXCERPT = 5_000;

    /**
     * Checks the values.
     *
     * @param seq           the number of the quoted post in the discussion
     * @param author        who wrote the quoted post
     * @param version       the wording the excerpt was taken from
     * @param excerpt       the quoted words
     * @param sourceVersion the newest wording of the quoted post
     * @param sourceHidden  whether a moderator hid the quoted post
     * @throws NullPointerException     if {@code author} or {@code excerpt} is {@code null}
     * @throws IllegalArgumentException if a number is below 1
     */
    public QuotedPost {
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(excerpt, "excerpt");
        if (seq < 1 || version < 1 || sourceVersion < 1) {
            throw new IllegalArgumentException("Posts and wordings are numbered from 1");
        }
    }

    /**
     * Tells whether the quoted post was edited after the excerpt was taken.
     *
     * @return {@code true} if its newest wording is not the one quoted
     */
    public boolean changed() {
        return this.sourceVersion != this.version;
    }
}
