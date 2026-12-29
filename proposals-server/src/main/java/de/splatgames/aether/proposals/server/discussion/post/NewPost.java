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

import de.splatgames.aether.proposals.server.discussion.anchor.Quote;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What a person writes as a new post.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param body       the words, as Markdown
 * @param replyTo    the number of the post it answers, or {@code null}; a reply to a reply answers that reply's
 *                   post
 * @param quote      the passage of the proposal it quotes, or {@code null}
 * @param concern    whether it raises a concern
 * @param quotedPost what it quotes of an earlier post in the discussion, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record NewPost(@NotNull String body,
                      @Nullable Integer replyTo,
                      @Nullable Quote quote,
                      boolean concern,
                      @Nullable QuoteOfPost quotedPost) {

    /**
     * Checks the values.
     *
     * @param body       the words, as Markdown
     * @param replyTo    the number of the post it answers, or {@code null}; a reply to a reply answers that
     *                   reply's post
     * @param quote      the passage of the proposal it quotes, or {@code null}
     * @param concern    whether it raises a concern
     * @param quotedPost what it quotes of an earlier post, or {@code null}
     * @throws NullPointerException if {@code body} is {@code null}
     */
    public NewPost {
        Objects.requireNonNull(body, "body");
    }

    /**
     * Creates a post that quotes no earlier post.
     *
     * @param body    the words, as Markdown
     * @param replyTo the number of the post it answers, or {@code null}
     * @param quote   the passage of the proposal it quotes, or {@code null}
     * @param concern whether it raises a concern
     * @throws NullPointerException if {@code body} is {@code null}
     */
    public NewPost(@NotNull final String body, @Nullable final Integer replyTo, @Nullable final Quote quote,
                   final boolean concern) {
        this(body, replyTo, quote, concern, null);
    }
}
