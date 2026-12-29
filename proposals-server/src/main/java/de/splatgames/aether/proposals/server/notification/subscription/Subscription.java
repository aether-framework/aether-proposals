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

package de.splatgames.aether.proposals.server.notification.subscription;

import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One thing a person watches.
 *
 * <p>Immutable and thread-safe.
 *
 * @param project   the project key
 * @param projectName the project's name
 * @param target    what kind of item
 * @param number    the proposal or discussion number, 0 for a project
 * @param label     the proposal's label, such as {@code XIP-0004}, or {@code null} for a project or a topic
 * @param title     the title of the proposal or topic, or {@code null} for a project
 * @param level     how much the person is told
 * @param origin    why the subscription exists
 * @param createdAt when it was added
 * @param updatedAt when its level last changed
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Subscription(@NotNull String project, @NotNull String projectName, @NotNull WatchTarget target,
                           int number, @Nullable String label, @Nullable String title,
                           @NotNull WatchLevel level, @NotNull WatchOrigin origin, @NotNull Instant createdAt,
                           @NotNull Instant updatedAt) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Subscription {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(projectName, "projectName");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
