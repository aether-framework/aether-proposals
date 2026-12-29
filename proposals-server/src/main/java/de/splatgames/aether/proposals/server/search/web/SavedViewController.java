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

import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.search.view.SavedView;
import de.splatgames.aether.proposals.server.search.view.SavedViews;
import de.splatgames.aether.proposals.server.search.web.SavedViewBodies.NewViewBody;
import de.splatgames.aether.proposals.server.search.web.SavedViewBodies.ViewChangeBody;
import de.splatgames.aether.proposals.server.search.web.SavedViewBodies.ViewOrderBody;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The REST API of the views a person saves in a project.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Search")
@RestController
@RequestMapping(path = "/api/v1/projects/{key}/views", produces = MediaType.APPLICATION_JSON_VALUE)
public class SavedViewController {

    /**
     * The answer for a missing or hidden project.
     */
    private static final String MISSING_PROJECT = "There is no such project, or the asker may not read it.";

    /**
     * The answer for a missing view.
     */
    private static final String MISSING_VIEW = "There is no such project or view, or the asker may not read it.";

    /**
     * Keeps the views.
     */
    @NotNull
    private final SavedViews views;

    /**
     * Tells who asks.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Creates the controller.
     *
     * @param views  keeps the views
     * @param actors tells who asks
     * @throws NullPointerException if an argument is {@code null}
     */
    public SavedViewController(@NotNull final SavedViews views, @NotNull final CurrentActor actors) {
        this.views = Objects.requireNonNull(views, "views");
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * Lists the asker's views in a project.
     *
     * @param key the project key
     * @return the views in tab order
     */
    @NotNull
    @Operation(summary = "Lists saved views", description = "Lists the asker's saved views in the project in tab "
            + "order. Views are personal: no one else sees them.")
    @ApiResponse(responseCode = "200", description = "The views.", content = @Content(array = @ArraySchema(
            schema = @Schema(implementation = SavedView.class))))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING_PROJECT)
    @GetMapping
    public List<SavedView> list(@Parameter(description = "The project key.", example = "xini")
                                @PathVariable("key") @NotNull final String key) {
        return this.views.list(this.actors.current().orElse(null), key);
    }

    /**
     * Saves a view.
     *
     * @param key  the project key
     * @param body the name and the search
     * @return the view
     */
    @NotNull
    @Operation(summary = "Saves a view", description = "Saves a search under a name as the asker's last view in the "
            + "project. The search is checked against the project first. A person keeps at most "
            + SavedViews.MAX_VIEWS + " views per project; numbers are never given twice.")
    @ApiResponse(responseCode = "201", description = "The view.", content = @Content(schema = @Schema(
            implementation = SavedView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION + " Or the search is refused "
            + "(query-invalid).")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING_PROJECT)
    @ApiResponse(responseCode = "409", description = "The asker has a view of that name (view-name-taken), or "
            + "keeps as many views as allowed (view-limit-reached).")
    @ApiResponse(responseCode = "422", description = "The name is empty, too long or holds control characters, or "
            + "the search is too long.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public SavedView create(@Parameter(description = "The project key.", example = "xini")
                            @PathVariable("key") @NotNull final String key,
                            @RequestBody @NotNull final NewViewBody body) {
        Required.in().value("name", body.name()).value("query", body.query()).check();
        return this.views.create(this.actors.current().orElse(null), key, body.name(), body.query());
    }

    /**
     * Renames a view or changes its search.
     *
     * @param key    the project key
     * @param number the view's number
     * @param body   the change
     * @return the changed view
     */
    @NotNull
    @Operation(summary = "Changes a saved view", description = "Renames a view, changes its search, or both. The "
            + "change names the version it was based on; if the view changed since, nothing is written.")
    @ApiResponse(responseCode = "200", description = "The changed view.", content = @Content(schema = @Schema(
            implementation = SavedView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION + " Or the search is refused "
            + "(query-invalid).")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING_VIEW)
    @ApiResponse(responseCode = "409", description = "The view changed since (version-conflict, with view), or the "
            + "asker has another view of that name (view-name-taken).")
    @ApiResponse(responseCode = "422", description = "The name is empty, too long or holds control characters, or "
            + "the search is too long.")
    @PatchMapping(path = "/{number}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SavedView change(@Parameter(description = "The project key.", example = "xini")
                            @PathVariable("key") @NotNull final String key,
                            @Parameter(description = "The view's number.", example = "3")
                            @PathVariable("number") final int number,
                            @RequestBody @NotNull final ViewChangeBody body) {
        Required.in().value("version", body.version()).check();
        return this.views.change(this.actors.current().orElse(null), key, number, body.name(), body.query(),
                Objects.requireNonNull(body.version()));
    }

    /**
     * Deletes a view.
     *
     * @param key     the project key
     * @param number  the view's number
     * @param version the version the asker saw, or {@code null}
     */
    @Operation(summary = "Deletes a saved view", description = "Deletes one of the asker's views. Given the version "
            + "the asker saw, a view changed since is kept.")
    @ApiResponse(responseCode = "204", description = "The view is deleted.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING_VIEW)
    @ApiResponse(responseCode = "409", description = "The view changed since the version given (version-conflict, "
            + "with view).")
    @DeleteMapping("/{number}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@Parameter(description = "The project key.", example = "xini")
                       @PathVariable("key") @NotNull final String key,
                       @Parameter(description = "The view's number.", example = "3")
                       @PathVariable("number") final int number,
                       @Parameter(description = "The version the asker saw; left out, the view is deleted whatever "
                               + "it holds.", example = "2")
                       @RequestParam(name = "version", required = false) @Nullable final Long version) {
        this.views.delete(this.actors.current().orElse(null), key, number, version);
    }

    /**
     * Puts the views in a new order.
     *
     * @param key  the project key
     * @param body every view's number in the new order
     * @return the views in the new order
     */
    @NotNull
    @Operation(summary = "Orders saved views", description = "Puts the asker's views in a new order. The body names "
            + "every view once; if a view was added or deleted since the asker read them, nothing changes.")
    @ApiResponse(responseCode = "200", description = "The views in the new order.", content = @Content(
            array = @ArraySchema(schema = @Schema(implementation = SavedView.class))))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING_PROJECT)
    @ApiResponse(responseCode = "409", description = "The views changed since (version-conflict, with views).")
    @ApiResponse(responseCode = "422", description = "A number is named twice or is null.")
    @PutMapping(path = "/order", consumes = MediaType.APPLICATION_JSON_VALUE)
    public List<SavedView> order(@Parameter(description = "The project key.", example = "xini")
                                 @PathVariable("key") @NotNull final String key,
                                 @RequestBody @NotNull final ViewOrderBody body) {
        Required.in().value("numbers", body.numbers()).check();
        return this.views.order(this.actors.current().orElse(null), key, Objects.requireNonNull(body.numbers()));
    }
}
