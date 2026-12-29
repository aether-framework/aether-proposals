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

import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.notification.NotificationLinks;
import de.splatgames.aether.proposals.server.notification.feed.AtomFeed;
import de.splatgames.aether.proposals.server.notification.feed.FeedKeys;
import de.splatgames.aether.proposals.server.notification.feed.Feeds;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Atom feeds.
 *
 * <p>Public projects and their proposals have feeds at fixed addresses, readable by anybody. Private projects have
 * feeds only under a personal feed key, and only for as long as the key's owner may read the project; an unknown or
 * revoked key, like a project the reader may not read, answers 404. Every feed carries an entity tag, so a reader
 * that sends it back in {@code If-None-Match} gets 304 while nothing changed.
 *
 * <h2>Feed keys in addresses</h2>
 * A feed key reads every project its owner may read. Readers that support it send the key as the password of HTTP
 * Basic to {@code /api/v1/feeds/projects/...}, an address without secret. Readers that only take an address put the
 * key into the path under {@code /api/v1/feeds/{key}/...}; a reverse proxy in front of the server should then leave
 * {@code /api/v1/feeds/} out of its access log or scrub the path, or the log holds working keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Feeds", description = "Atom 1.0 feeds of projects (proposals and decisions) and of single proposals "
        + "(every step and decision). Public projects have public feeds; private projects are followed through a "
        + "personal feed key, which the person can revoke or replace.")
@RestController
public class FeedController {

    /**
     * The answer for a feed that does not exist for the asker.
     */
    @NotNull
    private static final String MISSING = "There is no such feed: the project or proposal is missing, the asker may "
            + "not read it, or the feed key is unknown or revoked.";

    /**
     * The answer when no known feed key came through HTTP Basic.
     */
    @NotNull
    private static final String UNKNOWN = "No feed key came as the password, or the key is unknown or revoked.";

    /**
     * The scheme of HTTP Basic, with the space after it.
     */
    @NotNull
    private static final String BASIC = "Basic ";

    /**
     * The feeds.
     */
    @NotNull
    private final Feeds feeds;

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
     * Creates the controller.
     *
     * @param feeds    the feeds
     * @param keys     the feed keys
     * @param instance the instance settings, for the public address
     * @throws NullPointerException if an argument is {@code null}
     */
    public FeedController(@NotNull final Feeds feeds, @NotNull final FeedKeys keys,
                          @NotNull final InstanceSettings instance) {
        this.feeds = Objects.requireNonNull(feeds, "feeds");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.instance = Objects.requireNonNull(instance, "instance");
    }

    /**
     * Returns a public project's feed.
     *
     * @param key     the project key
     * @param tag     the entity tag the reader has, or {@code null}
     * @param request the request, for the feed's own address
     * @return the feed, or 304
     */
    @NotNull
    @Operation(summary = "Reads a project's feed", description = "The Atom feed of a public project: an entry per "
            + "proposal, updated with every step, and an entry per decision, newest first.")
    @ApiResponse(responseCode = "200", description = "The feed.", content = @Content(mediaType = AtomFeed.MEDIA_TYPE))
    @ApiResponse(responseCode = "304", description = "The feed has not changed since the entity tag was sent.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/api/v1/projects/{key}/feed.atom")
    public ResponseEntity<byte[]> project(@Parameter(description = "The project key.", example = "xini")
                                          @PathVariable("key") @NotNull final String key,
                                          @Parameter(description = "The entity tag of the feed the reader has.")
                                          @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false)
                                          @Nullable final String tag,
                                          @NotNull final HttpServletRequest request) {
        return this.answer(base -> this.feeds.project(key, null, base, self(base, request)), tag, true);
    }

    /**
     * Returns a public proposal's feed.
     *
     * @param key     the project key
     * @param number  the proposal number
     * @param tag     the entity tag the reader has, or {@code null}
     * @param request the request, for the feed's own address
     * @return the feed, or 304
     */
    @NotNull
    @Operation(summary = "Reads a proposal's feed", description = "The Atom feed of a proposal in a public project: "
            + "an entry per step of its trail and per decision, newest first.")
    @ApiResponse(responseCode = "200", description = "The feed.", content = @Content(mediaType = AtomFeed.MEDIA_TYPE))
    @ApiResponse(responseCode = "304", description = "The feed has not changed since the entity tag was sent.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/api/v1/projects/{key}/proposals/{number}/feed.atom")
    public ResponseEntity<byte[]> proposal(@Parameter(description = "The project key.", example = "xini")
                                           @PathVariable("key") @NotNull final String key,
                                           @Parameter(description = "The proposal number.", example = "4")
                                           @PathVariable("number") final int number,
                                           @Parameter(description = "The entity tag of the feed the reader has.")
                                           @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false)
                                           @Nullable final String tag,
                                           @NotNull final HttpServletRequest request) {
        return this.answer(base -> this.feeds.proposal(key, number, null, base, self(base, request)), tag, true);
    }

    /**
     * Returns a project's feed through a personal feed key.
     *
     * @param secret  the feed key
     * @param key     the project key
     * @param tag     the entity tag the reader has, or {@code null}
     * @param request the request, for the feed's own address
     * @return the feed, or 304
     */
    @NotNull
    @Operation(summary = "Reads a project's feed with a feed key", description = "The Atom feed of any project the "
            + "key's owner may read, private ones too. The address is secret.")
    @ApiResponse(responseCode = "200", description = "The feed.", content = @Content(mediaType = AtomFeed.MEDIA_TYPE))
    @ApiResponse(responseCode = "304", description = "The feed has not changed since the entity tag was sent.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/api/v1/feeds/{secret}/projects/{key}.atom")
    public ResponseEntity<byte[]> keyedProject(@Parameter(description = "The personal feed key.")
                                               @PathVariable("secret") @NotNull final String secret,
                                               @Parameter(description = "The project key.", example = "xini")
                                               @PathVariable("key") @NotNull final String key,
                                               @Parameter(description = "The entity tag of the feed the reader has.")
                                               @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false)
                                               @Nullable final String tag,
                                               @NotNull final HttpServletRequest request) {
        final PersonId owner = this.owner(secret);
        return this.answer(base -> this.feeds.project(key, owner, base, self(base, request)), tag, false);
    }

    /**
     * Returns a proposal's feed through a personal feed key.
     *
     * @param secret  the feed key
     * @param key     the project key
     * @param number  the proposal number
     * @param tag     the entity tag the reader has, or {@code null}
     * @param request the request, for the feed's own address
     * @return the feed, or 304
     */
    @NotNull
    @Operation(summary = "Reads a proposal's feed with a feed key", description = "The Atom feed of a proposal in any "
            + "project the key's owner may read, private ones too. The address is secret.")
    @ApiResponse(responseCode = "200", description = "The feed.", content = @Content(mediaType = AtomFeed.MEDIA_TYPE))
    @ApiResponse(responseCode = "304", description = "The feed has not changed since the entity tag was sent.")
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/api/v1/feeds/{secret}/projects/{key}/proposals/{number}.atom")
    public ResponseEntity<byte[]> keyedProposal(@Parameter(description = "The personal feed key.")
                                                @PathVariable("secret") @NotNull final String secret,
                                                @Parameter(description = "The project key.", example = "xini")
                                                @PathVariable("key") @NotNull final String key,
                                                @Parameter(description = "The proposal number.", example = "4")
                                                @PathVariable("number") final int number,
                                                @Parameter(description = "The entity tag of the feed the reader has.")
                                                @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false)
                                                @Nullable final String tag,
                                                @NotNull final HttpServletRequest request) {
        final PersonId owner = this.owner(secret);
        return this.answer(base -> this.feeds.proposal(key, number, owner, base, self(base, request)), tag, false);
    }

    /**
     * Returns a project's feed through a personal feed key sent as the password of HTTP Basic.
     *
     * @param authorization the {@code Authorization} header, or {@code null}
     * @param key           the project key
     * @param tag           the entity tag the reader has, or {@code null}
     * @param request       the request, for the feed's own address
     * @return the feed, 304, or 401 with a challenge if no known key came
     */
    @NotNull
    @Operation(summary = "Reads a project's feed with a feed key as password", description = "Like the feed with the "
            + "key in the address, but the key comes as the password of HTTP Basic; the user name is ignored. Feed "
            + "readers that ask for a password use this address, which then holds no secret.")
    @ApiResponse(responseCode = "200", description = "The feed.", content = @Content(mediaType = AtomFeed.MEDIA_TYPE))
    @ApiResponse(responseCode = "304", description = "The feed has not changed since the entity tag was sent.")
    @ApiResponse(responseCode = "401", description = UNKNOWN)
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/api/v1/feeds/projects/{key}.atom")
    public ResponseEntity<byte[]> basicProject(@Parameter(description = "HTTP Basic, with the feed key as password.")
                                               @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false)
                                               @Nullable final String authorization,
                                               @Parameter(description = "The project key.", example = "xini")
                                               @PathVariable("key") @NotNull final String key,
                                               @Parameter(description = "The entity tag of the feed the reader has.")
                                               @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false)
                                               @Nullable final String tag,
                                               @NotNull final HttpServletRequest request) {
        final Optional<PersonId> owner = this.basic(authorization);
        if (owner.isEmpty()) {
            return challenge();
        }
        return this.answer(base -> this.feeds.project(key, owner.get(), base, self(base, request)), tag, false);
    }

    /**
     * Returns a proposal's feed through a personal feed key sent as the password of HTTP Basic.
     *
     * @param authorization the {@code Authorization} header, or {@code null}
     * @param key           the project key
     * @param number        the proposal number
     * @param tag           the entity tag the reader has, or {@code null}
     * @param request       the request, for the feed's own address
     * @return the feed, 304, or 401 with a challenge if no known key came
     */
    @NotNull
    @Operation(summary = "Reads a proposal's feed with a feed key as password", description = "Like the feed with "
            + "the key in the address, but the key comes as the password of HTTP Basic; the user name is ignored.")
    @ApiResponse(responseCode = "200", description = "The feed.", content = @Content(mediaType = AtomFeed.MEDIA_TYPE))
    @ApiResponse(responseCode = "304", description = "The feed has not changed since the entity tag was sent.")
    @ApiResponse(responseCode = "401", description = UNKNOWN)
    @ApiResponse(responseCode = "404", description = MISSING)
    @GetMapping("/api/v1/feeds/projects/{key}/proposals/{number}.atom")
    public ResponseEntity<byte[]> basicProposal(@Parameter(description = "HTTP Basic, with the feed key as password.")
                                                @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false)
                                                @Nullable final String authorization,
                                                @Parameter(description = "The project key.", example = "xini")
                                                @PathVariable("key") @NotNull final String key,
                                                @Parameter(description = "The proposal number.", example = "4")
                                                @PathVariable("number") final int number,
                                                @Parameter(description = "The entity tag of the feed the reader has.")
                                                @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false)
                                                @Nullable final String tag,
                                                @NotNull final HttpServletRequest request) {
        final Optional<PersonId> owner = this.basic(authorization);
        if (owner.isEmpty()) {
            return challenge();
        }
        return this.answer(base -> this.feeds.proposal(key, number, owner.get(), base, self(base, request)), tag,
                false);
    }

    /**
     * Returns the owner of the feed key sent as the password of HTTP Basic.
     *
     * @param authorization the {@code Authorization} header, or {@code null}
     * @return the owner, or empty if no known key came
     */
    @NotNull
    private Optional<PersonId> basic(@Nullable final String authorization) {
        if (authorization == null || authorization.length() < BASIC.length()
                || !authorization.regionMatches(true, 0, BASIC, 0, BASIC.length())) {
            return Optional.empty();
        }
        final String pair;
        try {
            pair = new String(Base64.getDecoder().decode(authorization.substring(BASIC.length()).strip()),
                    StandardCharsets.UTF_8);
        } catch (final IllegalArgumentException exception) {
            return Optional.empty();
        }
        final int colon = pair.indexOf(':');
        return colon < 0 ? Optional.empty() : this.keys.owner(pair.substring(colon + 1));
    }

    /**
     * Answers that a feed key is needed, so a feed reader asks for it.
     *
     * @return 401 with a Basic challenge
     */
    @NotNull
    private static ResponseEntity<byte[]> challenge() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"Aether Proposals feeds\", charset=\"UTF-8\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .build();
    }

    /**
     * Returns the owner of a feed key.
     *
     * @param secret the key
     * @return the owner
     * @throws ApiException with status 404 if the key is unknown or revoked
     */
    @NotNull
    private PersonId owner(@NotNull final String secret) {
        return this.keys.owner(secret).orElseThrow(() -> ApiException.notFound(MISSING));
    }

    /**
     * Builds a feed and answers with it or with 304.
     *
     * @param build    builds the feed on the instance's address
     * @param tag      the entity tag the reader has, or {@code null}
     * @param isPublic whether the feed is public, for caching
     * @return the answer
     * @throws ApiException with status 404 if the feed does not exist for the asker
     */
    @NotNull
    private ResponseEntity<byte[]> answer(@NotNull final Function<URI, Optional<byte[]>> build,
                                          @Nullable final String tag, final boolean isPublic) {
        final URI base = this.instance.publicAddress().orElse(NotificationLinks.RELATIVE);
        final byte[] feed = build.apply(base).orElseThrow(() -> ApiException.notFound(MISSING));
        final String etag = etag(feed);
        final String cache = isPublic ? "public, no-cache" : "private, no-cache";
        if (matches(tag, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag)
                    .header(HttpHeaders.CACHE_CONTROL, cache).build();
        }
        return ResponseEntity.ok().eTag(etag).header(HttpHeaders.CACHE_CONTROL, cache)
                .contentType(MediaType.parseMediaType(AtomFeed.MEDIA_TYPE + ";charset=UTF-8")).body(feed);
    }

    /**
     * Returns a feed's own address.
     *
     * @param base    the instance's address
     * @param request the request
     * @return the address
     */
    @NotNull
    private static String self(@NotNull final URI base, @NotNull final HttpServletRequest request) {
        return NotificationLinks.absolute(base, request.getRequestURI());
    }

    /**
     * Makes the entity tag of a feed.
     *
     * @param feed the feed
     * @return the tag, quoted
     */
    @NotNull
    private static String etag(@NotNull final byte[] feed) {
        try {
            return "\"" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(feed), 0, 16) + "\"";
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is missing from the Java runtime", exception);
        }
    }

    /**
     * Tells whether an {@code If-None-Match} header names a tag.
     *
     * @param header the header, or {@code null}
     * @param etag   the tag, quoted
     * @return {@code true} if the header holds the tag, weak or strong, or {@code *}
     */
    private static boolean matches(@Nullable final String header, @NotNull final String etag) {
        if (header == null) {
            return false;
        }
        for (final String part : header.split(",", -1)) {
            final String candidate = part.strip();
            if ("*".equals(candidate) || etag.equals(candidate.startsWith("W/") ? candidate.substring(2)
                    : candidate)) {
                return true;
            }
        }
        return false;
    }
}
