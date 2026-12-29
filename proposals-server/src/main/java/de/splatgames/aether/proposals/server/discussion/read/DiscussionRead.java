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

import de.splatgames.aether.proposals.server.person.PersonId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Tells that a person read a discussion up to a post, so whatever keeps news for the person can count it as seen.
 *
 * <p>Published as a Spring application event inside the transaction that moves the read marker, before it commits:
 * a listener that writes joins that transaction, and a listener that throws fails the read. The marker it reports
 * is the one after the move, which a marker already further leaves where it was. Immutable and thread-safe.
 *
 * @param project    the project's id
 * @param discussion the discussion number in the project
 * @param person     who read
 * @param upTo       the number of the last post read, after the move
 * @param at         when the person read
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DiscussionRead(@NotNull UUID project, int discussion, @NotNull PersonId person, int upTo,
                             @NotNull Instant at) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DiscussionRead {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(at, "at");
    }
}
