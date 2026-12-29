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

package de.splatgames.aether.proposals.server.project.listing;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One page of the list of projects.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param projects the projects on this page, ordered by key
 * @param next     the cursor of the next page, or {@code null} if this is the last page
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProjectPage(@NotNull @Unmodifiable List<ListedProject> projects, @Nullable String next) {

    /**
     * Checks the projects and copies them.
     *
     * @param projects the projects
     * @param next     the next cursor, or {@code null}
     * @throws NullPointerException if {@code projects} is or holds {@code null}
     */
    public ProjectPage {
        projects = List.copyOf(Objects.requireNonNull(projects, "projects"));
    }
}
