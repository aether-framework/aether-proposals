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

import de.splatgames.aether.proposals.server.person.Actor;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One wording of a post. The first is the post as written; every edit adds the next. None is ever changed or removed.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param version the number, from 1
 * @param body    the words, as Markdown
 * @param at      when they were written
 * @param actor   who wrote them, and whether through an agent
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PostVersion(int version, @NotNull String body, @NotNull Instant at, @NotNull Actor actor) {

    /**
     * Checks the values.
     *
     * @param version the number, from 1
     * @param body    the words, as Markdown
     * @param at      when they were written
     * @param actor   who wrote them, and whether through an agent
     * @throws NullPointerException if a required argument is {@code null}
     */
    public PostVersion {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(actor, "actor");
    }
}
