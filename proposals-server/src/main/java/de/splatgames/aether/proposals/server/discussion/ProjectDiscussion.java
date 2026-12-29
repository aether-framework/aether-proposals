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

package de.splatgames.aether.proposals.server.discussion;

import de.splatgames.aether.proposals.server.project.Project;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A discussion together with its project, as the services find it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param project    the project
 * @param discussion the discussion
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ProjectDiscussion(@NotNull Project project, @NotNull Discussion discussion) {

    /**
     * Checks the values.
     *
     * @param project    the project
     * @param discussion the discussion
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectDiscussion {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(discussion, "discussion");
    }

    /**
     * Returns how sentences name the discussion.
     *
     * @return for example {@code xini discussion 12}
     */
    @NotNull
    public String label() {
        return this.project.key() + " discussion " + this.discussion.number();
    }
}
