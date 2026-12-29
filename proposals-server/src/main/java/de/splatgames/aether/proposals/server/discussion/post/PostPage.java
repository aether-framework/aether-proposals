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

import de.splatgames.aether.proposals.server.discussion.ProjectDiscussion;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A page of posts in the order they were written.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param discussion the discussion and its project
 * @param posts      the posts
 * @param replies    how many replies each top-level post of the page has, by post number; missing means none
 * @param next       the cursor of the next page (the last post number of this one), {@code null} on the last page
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PostPage(@NotNull ProjectDiscussion discussion,
                       @NotNull @Unmodifiable List<Post> posts,
                       @NotNull @Unmodifiable Map<Integer, Integer> replies,
                       @Nullable Integer next) {

    /**
     * Checks the values and copies the collections.
     *
     * @param discussion the discussion and its project
     * @param posts      the posts
     * @param replies    how many replies each top-level post of the page has, by post number; missing means none
     * @param next       the cursor of the next page (the last post number of this one), {@code null} on the last page
     * @throws NullPointerException if a required argument is {@code null}
     */
    public PostPage {
        Objects.requireNonNull(discussion, "discussion");
        posts = List.copyOf(posts);
        replies = Map.copyOf(replies);
    }
}
