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

package de.splatgames.aether.proposals.server.notification.web;

import de.splatgames.aether.proposals.server.notification.Readers;
import de.splatgames.aether.proposals.server.notification.subscription.Subscription;
import de.splatgames.aether.proposals.server.notification.subscription.Subscriptions;
import de.splatgames.aether.proposals.server.notification.subscription.WatchLevel;
import de.splatgames.aether.proposals.server.notification.subscription.WatchTarget;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.SubscriptionView;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.WatchBody;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.WatchStateView;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.Newest;
import de.splatgames.aether.proposals.server.platform.web.Required;
import de.splatgames.aether.proposals.server.project.Project;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The watches of the signed-in person.
 *
 * <p>An item of a project the person may not read answers 404 like one that does not exist, and the list leaves such
 * watches out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Subscriptions", description = "What the signed-in person watches: projects, proposals and general "
        + "topics, each at a level (all, important for mentions and decisions only, or none to mute). Writing a "
        + "proposal, posting, being mentioned and deciding make a person watch on their own; a watch the person "
        + "chose or muted is never replaced that way.")
@RestController
@RequestMapping(path = "/api/v1/notifications/subscriptions", produces = MediaType.APPLICATION_JSON_VALUE)
public class SubscriptionController {

    /**
     * The answer for an item that is missing or not readable.
     */
    @NotNull
    private static final String MISSING = "There is no such project, proposal or topic, or the asker may not read it.";

    /**
     * The watches.
     */
    @NotNull
    private final Subscriptions subscriptions;

    /**
     * The read access.
     */
    @NotNull
    private final Readers readers;

    /**
     * Tells who sent the request.
     */
    @NotNull
    private final CurrentActor actors;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the controller.
     *
     * @param subscriptions the watches
     * @param readers       the read access
     * @param actors        tells who sent the request
     * @param clock         the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public SubscriptionController(@NotNull final Subscriptions subscriptions, @NotNull final Readers readers,
                                  @NotNull final CurrentActor actors, @NotNull final Clock clock) {
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions");
        this.readers = Objects.requireNonNull(readers, "readers");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Lists the person's watches.
     *
     * @return the watches in projects the person may read, at most {@link Newest#LIMIT}
     */
    @NotNull
    @Operation(summary = "Lists the watches", description = "Lists every watch of the person in projects they may "
            + "read, by project, then target and number; at most the first " + Newest.LIMIT + " in that order.")
    @ApiResponse(responseCode = "200", description = "The watches.", content = @Content(array = @ArraySchema(
            schema = @Schema(implementation = SubscriptionView.class))))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping
    public List<SubscriptionView> list() {
        final PersonId person = this.person();
        final Readers.Check check = this.readers.check();
        return this.subscriptions.of(person).stream()
                .filter(subscription -> check.mayRead(person, subscription.project(),
                        subscription.target() == WatchTarget.PROPOSAL ? subscription.number() : null))
                .limit(Newest.LIMIT).map(SubscriptionController::view).toList();
    }

    /**
     * Reads the watch on one item.
     *
     * @param project the project key
     * @param target  project, proposal or discussion
     * @param number  the proposal or discussion number; 0 for the project
     * @return the state
     */
    @NotNull
    @Operation(summary = "Reads a watch", description = "Tells whether the person watches exactly this item.")
    @ApiResponse(responseCode = "200", description = "The state.", content = @Content(schema = @Schema(
            implementation = WatchStateView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/{project}/{target}/{number}")
    public WatchStateView read(@Parameter(description = "The project key.", example = "xini")
                               @PathVariable("project") @NotNull final String project,
                               @Parameter(description = "project, proposal or discussion.", example = "proposal")
                               @PathVariable("target") @NotNull final String target,
                               @Parameter(description = "The proposal or discussion number; 0 for the project.",
                                       example = "4")
                               @PathVariable("number") final int number) {
        final PersonId person = this.person();
        final Item item = this.item(person, project, target, number);
        return this.state(person, item);
    }

    /**
     * Watches an item at a level.
     *
     * @param project the project key
     * @param target  project, proposal or discussion
     * @param number  the proposal or discussion number; 0 for the project
     * @param body    the level
     * @return the state afterwards
     */
    @NotNull
    @Operation(summary = "Watches an item", description = "Watches the item at the level, replacing a watch the "
            + "person had there; the level none mutes it.")
    @ApiResponse(responseCode = "200", description = "The state afterwards.", content = @Content(schema = @Schema(
            implementation = WatchStateView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @ApiResponse(responseCode = "422", description = "The level is not all, important or none.")
    @PutMapping(path = "/{project}/{target}/{number}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public WatchStateView watch(@Parameter(description = "The project key.", example = "xini")
                                @PathVariable("project") @NotNull final String project,
                                @Parameter(description = "project, proposal or discussion.", example = "proposal")
                                @PathVariable("target") @NotNull final String target,
                                @Parameter(description = "The proposal or discussion number; 0 for the project.",
                                        example = "4")
                                @PathVariable("number") final int number,
                                @RequestBody @NotNull final WatchBody body) {
        Required.in().value("level", body.level()).check();
        final PersonId person = this.person();
        final Item item = this.item(person, project, target, number);
        final WatchLevel level;
        try {
            level = WatchLevel.fromCode(Objects.requireNonNull(body.level()));
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("The level is all, important or none.");
        }
        this.subscriptions.choose(person, item.project().id(), item.target(), number, level, this.clock.instant());
        return this.state(person, item);
    }

    /**
     * Stops watching an item.
     *
     * @param project the project key
     * @param target  project, proposal or discussion
     * @param number  the proposal or discussion number; 0 for the project
     */
    @Operation(summary = "Stops watching an item", description = "Removes the watch on exactly this item. A watch "
            + "on the project or the proposal may still cover it, and taking part again watches it again; to silence "
            + "an item for good, watch it with the level none.")
    @ApiResponse(responseCode = "204", description = "The watch is gone, or there was none.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @DeleteMapping("/{project}/{target}/{number}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unwatch(@Parameter(description = "The project key.", example = "xini")
                        @PathVariable("project") @NotNull final String project,
                        @Parameter(description = "project, proposal or discussion.", example = "proposal")
                        @PathVariable("target") @NotNull final String target,
                        @Parameter(description = "The proposal or discussion number; 0 for the project.",
                                example = "4")
                        @PathVariable("number") final int number) {
        final PersonId person = this.person();
        final Item item = this.item(person, project, target, number);
        this.subscriptions.unwatch(person, item.project().id(), item.target(), number);
    }

    /**
     * Finds an item the person may read.
     *
     * @param person  the person
     * @param project the project key
     * @param target  the target's name
     * @param number  the number
     * @return the item
     * @throws ApiException with status 404 if it is missing or not readable
     */
    @NotNull
    private Item item(@NotNull final PersonId person, @NotNull final String project, @NotNull final String target,
                      final int number) {
        final WatchTarget parsed;
        try {
            parsed = WatchTarget.fromCode(target);
        } catch (final IllegalArgumentException exception) {
            throw ApiException.notFound(MISSING);
        }
        final Readers.Check check = this.readers.check();
        final Optional<Project> found = check.project(project).filter(candidate -> check.mayRead(person, candidate,
                        parsed == WatchTarget.PROPOSAL ? number : null))
                .filter(candidate -> this.subscriptions.exists(candidate.id(), parsed, number));
        return new Item(found.orElseThrow(() -> ApiException.notFound(MISSING)), parsed, number);
    }

    /**
     * Returns the state of the watch on an item.
     *
     * @param person the person
     * @param item   the item
     * @return the state
     */
    @NotNull
    private WatchStateView state(@NotNull final PersonId person, @NotNull final Item item) {
        final Optional<Subscription> found = this.subscriptions.find(person, item.project().id(), item.target(),
                item.number());
        return new WatchStateView(item.project().key(), item.target().code(), item.number(), found.isPresent(),
                found.map(subscription -> subscription.level().code()).orElse(null),
                found.map(subscription -> subscription.origin().code()).orElse(null));
    }

    /**
     * Returns the signed-in person.
     *
     * @return the person
     * @throws ApiException with status 401 if nobody is signed in
     */
    @NotNull
    private PersonId person() {
        return this.actors.current().orElseThrow(() -> ApiException.unauthorized("Nobody is signed in.")).person();
    }

    /**
     * Turns a watch into its body.
     *
     * @param subscription the watch
     * @return the body
     */
    @NotNull
    private static SubscriptionView view(@NotNull final Subscription subscription) {
        return new SubscriptionView(subscription.project(), subscription.projectName(),
                subscription.target().code(), subscription.number(), subscription.label(), subscription.title(),
                subscription.level().code(), subscription.origin().code(), subscription.createdAt(),
                subscription.updatedAt());
    }

    /**
     * An item found.
     *
     * @param project the project
     * @param target  the target
     * @param number  the number
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Item(@NotNull Project project, @NotNull WatchTarget target, int number) {
    }
}
