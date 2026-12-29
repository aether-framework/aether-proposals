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
package de.splatgames.aether.proposals.server.proposal.web;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.proposal.visit.VisitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The newest version of a proposal the signed-in person has seen, so the page can tell a returning reader that a
 * newer version came out since their last visit.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@RestController
@Tag(name = "Proposals")
@RequestMapping(path = "/api/v1/projects/{key}/proposals/{number}/seen", produces = MediaType.APPLICATION_JSON_VALUE)
public class VisitController {

    /**
     * What the description of a missing proposal says.
     */
    @NotNull
    private static final String MISSING = "There is no such proposal, or the asker may not read it.";

    /**
     * Remembers the versions seen.
     */
    @NotNull
    private final VisitService visits;

    /**
     * Tells who asks.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * Creates the controller.
     *
     * @param visits remembers the versions seen
     * @param actors tells who asks
     * @throws NullPointerException if an argument is {@code null}
     */
    public VisitController(@NotNull final VisitService visits, @NotNull final CurrentActor actors) {
        this.visits = Objects.requireNonNull(visits, "visits");
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * Reads the newest version the asker has seen.
     *
     * @param key    the project key
     * @param number the proposal number
     * @return the version seen
     */
    @NotNull
    @Operation(summary = "Reads the version seen", description = "Returns the newest version of the proposal the "
            + "asker has seen, 0 if they never opened one.")
    @ApiResponse(responseCode = "200", description = "The version seen.", content = @Content(schema = @Schema(
            implementation = SeenView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping
    public SeenView seen(@Parameter(description = "The project key.", example = "xini")
                         @PathVariable("key") @NotNull final String key,
                         @Parameter(description = "The proposal number.", example = "4")
                         @PathVariable("number") final int number) {
        return new SeenView(this.visits.seen(this.actor(), key, number));
    }

    /**
     * Notes that the asker has seen a version.
     *
     * @param key    the project key
     * @param number the proposal number
     * @param body   the version seen
     * @return the newest version seen now
     */
    @NotNull
    @Operation(summary = "Notes the version seen", description = "Notes that the asker has seen a version of the "
            + "proposal. A newer version seen before stays: the marker only moves forward.")
    @ApiResponse(responseCode = "200", description = "The newest version seen now.", content = @Content(schema =
            @Schema(implementation = SeenView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "422", description = "The proposal has no such version.")
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public SeenView markSeen(@Parameter(description = "The project key.", example = "xini")
                             @PathVariable("key") @NotNull final String key,
                             @Parameter(description = "The proposal number.", example = "4")
                             @PathVariable("number") final int number,
                             @RequestBody @NotNull final SeenBody body) {
        Required.in().value("version", body.version()).check();
        return new SeenView(this.visits.markSeen(this.actor(), key, number, Objects.requireNonNull(body.version())));
    }

    /**
     * Returns who asks.
     *
     * @return the actor, or {@code null} for nobody signed in
     */
    @Nullable
    private Actor actor() {
        return this.actors.current().orElse(null);
    }

    /**
     * The newest version of a proposal a person has seen.
     *
     * @param version the version, 0 for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SeenVersion", description = "The newest version of a proposal the asker has seen.")
    public record SeenView(
            @Schema(description = "The version; 0 if the asker never saw one.", example = "2") int version) {
    }

    /**
     * Noting a version as seen.
     *
     * @param version the version seen
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SeenMark", description = "Notes a version of a proposal as seen. The marker only moves forward.")
    public record SeenBody(
            @Schema(description = "The version seen.", example = "2", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Integer version) {
    }
}
