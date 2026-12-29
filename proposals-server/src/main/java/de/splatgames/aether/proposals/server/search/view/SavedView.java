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


package de.splatgames.aether.proposals.server.search.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A search a person saved in a project under a name.
 *
 * @param number    the view's number among the person's views in the project, from 1; never given twice
 * @param name      the name shown on the tab
 * @param query     the search
 * @param position  where the tab stands among the person's views, from 0
 * @param version   the version, raised by every change; a change names the version it was based on
 * @param createdAt when the view was saved
 * @param updatedAt when it last changed
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "SavedView", description = "A search a person saved in a project under a name.")
public record SavedView(
        @Schema(description = "The view's number among the person's views in the project, from 1; never given "
                + "twice.", example = "3") int number,
        @Schema(description = "The name shown on the tab.", example = "Kabuki in review") @NotNull String name,
        @Schema(description = "The search.", example = "is:review group:kabuki") @NotNull String query,
        @Schema(description = "Where the tab stands among the person's views, from 0.", example = "0") int position,
        @Schema(description = "The version, raised by every change.", example = "1") long version,
        @Schema(description = "When the view was saved.") @NotNull Instant createdAt,
        @Schema(description = "When it last changed.") @NotNull Instant updatedAt) {

    /**
     * Checks the values.
     *
     * @param number    the number
     * @param name      the name
     * @param query     the search
     * @param position  the position
     * @param version   the version
     * @param createdAt when it was saved
     * @param updatedAt when it last changed
     * @throws NullPointerException if a reference argument is {@code null}
     */
    public SavedView {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
