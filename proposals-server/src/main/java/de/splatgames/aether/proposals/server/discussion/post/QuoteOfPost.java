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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What a new post quotes of an earlier post in the same discussion: the post, and the words of it the writer picked.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param seq     the number of the quoted post in the discussion
 * @param excerpt the words picked, as its newest wording writes them (white space may differ), or {@code null} to
 *                quote the whole post
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QuotedPost
 */
public record QuoteOfPost(int seq, @Nullable String excerpt) {

    /**
     * Checks the values.
     *
     * @param seq     the number of the quoted post in the discussion
     * @param excerpt the words picked, or {@code null} for the whole post
     * @throws IllegalArgumentException if {@code seq} is below 1
     */
    public QuoteOfPost {
        if (seq < 1) {
            throw new IllegalArgumentException("Posts are numbered from 1: " + seq);
        }
    }

    /**
     * Quotes a whole post.
     *
     * @param seq the number of the quoted post
     * @return the quote
     * @throws IllegalArgumentException if {@code seq} is below 1
     */
    @NotNull
    public static QuoteOfPost whole(final int seq) {
        return new QuoteOfPost(seq, null);
    }

    /**
     * Tells whether the quote names words of the post rather than the whole post.
     *
     * @return {@code true} if an excerpt was picked
     */
    public boolean picked() {
        return this.excerpt != null;
    }
}
