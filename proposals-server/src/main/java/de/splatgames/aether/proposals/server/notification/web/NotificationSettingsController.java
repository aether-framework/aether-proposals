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

import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.notification.NotificationLinks;
import de.splatgames.aether.proposals.server.notification.feed.FeedKeys;
import de.splatgames.aether.proposals.server.notification.mail.EmailMode;
import de.splatgames.aether.proposals.server.notification.mail.NotificationSettings;
import de.splatgames.aether.proposals.server.notification.mail.SettingsStore;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.FeedKeyView;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.NewFeedKeyView;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.SettingsBody;
import de.splatgames.aether.proposals.server.notification.web.NotificationBodies.SettingsView;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.Required;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The notification settings of the signed-in person: mail and the personal feed key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Notification settings", description = "How the signed-in person gets mail about notifications, and the "
        + "personal feed key that lets a feed reader follow private projects the person may read.")
@RestController
@RequestMapping(path = "/api/v1/notifications", produces = MediaType.APPLICATION_JSON_VALUE)
public class NotificationSettingsController {

    /**
     * The settings.
     */
    @NotNull
    private final SettingsStore settings;

    /**
     * The feed keys.
     */
    @NotNull
    private final FeedKeys keys;

    /**
     * The instance settings, for the public address.
     */
    @NotNull
    private final InstanceSettings instance;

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
     * Checks that the person proved recently who they are, before a feed key is made.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Creates the controller.
     *
     * @param settings the settings
     * @param keys     the feed keys
     * @param instance the instance settings, for the public address
     * @param actors   tells who sent the request
     * @param clock    the clock
     * @param browser  checks that the person proved recently who they are
     * @throws NullPointerException if an argument is {@code null}
     */
    public NotificationSettingsController(@NotNull final SettingsStore settings, @NotNull final FeedKeys keys,
                                          @NotNull final InstanceSettings instance,
                                          @NotNull final CurrentActor actors, @NotNull final Clock clock,
                                          @NotNull final BrowserSession browser) {
        this.browser = Objects.requireNonNull(browser, "browser");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.instance = Objects.requireNonNull(instance, "instance");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Reads the mail settings.
     *
     * @return the settings
     */
    @NotNull
    @Operation(summary = "Reads the mail settings", description = "Reads how the person gets mail about "
            + "notifications; who never chose gets a mail per notification, in English.")
    @ApiResponse(responseCode = "200", description = "The settings.", content = @Content(schema = @Schema(
            implementation = SettingsView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping("/settings")
    public SettingsView settings() {
        return view(this.settings.of(this.person()));
    }

    /**
     * Changes the mail settings.
     *
     * @param body the new settings
     * @return the settings afterwards
     */
    @NotNull
    @Operation(summary = "Changes the mail settings", description = "Replaces how the person gets mail about "
            + "notifications. The inbox is not affected.")
    @ApiResponse(responseCode = "200", description = "The settings afterwards.", content = @Content(schema = @Schema(
            implementation = SettingsView.class)))
    @ApiResponse(responseCode = "400", description = Required.DESCRIPTION)
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "422", description = "The mode is not immediate, daily or off, or the language is "
            + "not two or three lower-case letters.")
    @PutMapping(path = "/settings", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SettingsView change(@RequestBody @NotNull final SettingsBody body) {
        Required.in().value("email", body.email()).value("importantImmediately", body.importantImmediately())
                .value("language", body.language()).check();
        final PersonId person = this.person();
        final NotificationSettings chosen;
        try {
            chosen = new NotificationSettings(EmailMode.fromCode(Objects.requireNonNull(body.email())),
                    Objects.requireNonNull(body.importantImmediately()), Objects.requireNonNull(body.language()));
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("The mode is immediate, daily or off, and the language two or three "
                    + "lower-case letters such as en.");
        }
        this.settings.save(person, chosen, this.clock.instant());
        return view(chosen);
    }

    /**
     * Reads the state of the personal feed key.
     *
     * @return the state
     */
    @NotNull
    @Operation(summary = "Reads the feed key", description = "Tells whether the person has a personal feed key; the "
            + "key itself is shown only when it is made.")
    @ApiResponse(responseCode = "200", description = "The state.", content = @Content(schema = @Schema(
            implementation = FeedKeyView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping("/feed-key")
    public FeedKeyView feedKey() {
        final Optional<Instant> created = this.keys.createdAt(this.person());
        return new FeedKeyView(created.isPresent(), created.orElse(null));
    }

    /**
     * Makes a new personal feed key.
     *
     * <p>A feed key reads every project its owner may read, so a person in the browser needs a recent proof of who
     * they are, like for other sensitive changes. An agent never makes one: a feed key is a long-lived credential that
     * outlives the agent's token, and no agent tool reaches this. An agent may revoke the key, which only takes access
     * away.
     *
     * @return the key and its addresses
     */
    @NotNull
    @Operation(summary = "Makes a new feed key", description = "Makes a new personal feed key and returns it once; "
            + "the old key and every address with it stop working.")
    @ApiResponse(responseCode = "201", description = "The key and the feed addresses.", content = @Content(schema =
            @Schema(implementation = NewFeedKeyView.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "Confirm first (confirmation-required), or an agent asks: only "
            + "the person makes a feed key.")
    @PostMapping("/feed-key")
    @ResponseStatus(HttpStatus.CREATED)
    public NewFeedKeyView regenerate() {
        final Actor actor = this.actors.current().orElseThrow(() -> ApiException.unauthorized("Nobody is signed in."));
        if (actor.kind() != ActorKind.PERSON) {
            throw ApiException.forbidden("Only the person makes a feed key, in the browser; an agent cannot");
        }
        if (!(RequestContextHolder.getRequestAttributes() instanceof final ServletRequestAttributes attributes)) {
            throw new IllegalStateException("A feed key is made only while a request is handled");
        }
        this.browser.requireRecent(attributes.getRequest());
        final PersonId person = actor.person();
        final Instant now = this.clock.instant();
        final String key = this.keys.regenerate(person, now);
        final URI base = this.instance.publicAddress().orElse(NotificationLinks.RELATIVE);
        final String root = NotificationLinks.absolute(base, "/api/v1/feeds/" + key + "/projects/");
        return new NewFeedKeyView(key, root + "{project}.atom", root + "{project}/proposals/{number}.atom", now);
    }

    /**
     * Revokes the personal feed key.
     */
    @Operation(summary = "Revokes the feed key", description = "Deletes the personal feed key; every address with it "
            + "answers 404 from then on.")
    @ApiResponse(responseCode = "204", description = "The key is gone, or there was none.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @DeleteMapping("/feed-key")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke() {
        this.keys.revoke(this.person());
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
     * Turns settings into their body.
     *
     * @param settings the settings
     * @return the body
     */
    @NotNull
    private static SettingsView view(@NotNull final NotificationSettings settings) {
        return new SettingsView(settings.email().code(), settings.importantImmediately(), settings.language());
    }
}
