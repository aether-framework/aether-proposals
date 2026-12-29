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


package de.splatgames.aether.proposals.server.search.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The request bodies of saved views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SavedViewBodies {

    /**
     * Prevents instances.
     */
    private SavedViewBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A view to save.
     *
     * @param name  the name shown on the tab
     * @param query the search
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewSavedView", description = "A search to save under a name.")
    public record NewViewBody(
            @Schema(description = "The name shown on the tab, 1 to 60 characters; unique among the person's views "
                    + "in the project, ignoring case.", example = "Kabuki in review", requiredMode =
                    Schema.RequiredMode.REQUIRED) @Nullable String name,
            @Schema(description = "The search, at most 500 characters; checked against the project.",
                    example = "is:review group:kabuki", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String query) {
    }

    /**
     * A change to a view.
     *
     * @param name    the new name, or {@code null} to keep it
     * @param query   the new search, or {@code null} to keep it
     * @param version the version the change was based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SavedViewChange", description = "A new name, a new search, or both, for a view.")
    public record ViewChangeBody(
            @Schema(description = "The new name; left out, the name stays.", example = "Kabuki, open")
            @Nullable String name,
            @Schema(description = "The new search; left out, the search stays.", example = "is:open group:kabuki")
            @Nullable String query,
            @Schema(description = "The version of the view the change was based on.", example = "1",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Long version) {
    }

    /**
     * A new order of the views.
     *
     * @param numbers every view's number, in the new order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SavedViewOrder", description = "Every view's number, in the new order.")
    public record ViewOrderBody(
            @Schema(description = "Every one of the person's views in the project, each once, in the new order.",
                    example = "[3, 1, 2]", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable List<Integer> numbers) {
    }
}
