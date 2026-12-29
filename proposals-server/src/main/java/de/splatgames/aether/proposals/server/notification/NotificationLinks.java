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

package de.splatgames.aether.proposals.server.notification;

import java.net.URI;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes the addresses in the application that notifications, mails and feeds link to.
 *
 * <p>A proposal's discussion is shown on the proposal's page, a general topic on its own page; a link to a post ends
 * in {@code #post-<number>}, so the page opens at the exact post:
 * <ul>
 *   <li>{@code /p/xini/12#post-7} for post 7 in the discussion of proposal 12;</li>
 *   <li>{@code /p/xini/discussions/3#post-1} for post 1 of general topic 3.</li>
 * </ul>
 *
 * <p>Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NotificationLinks {

    /**
     * Not to be created: the class only holds functions.
     */
    private NotificationLinks() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the path of a post in a discussion.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null} for a general topic
     * @param post       the post number
     * @return the path, starting with {@code /}
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public static String post(@NotNull final String project, final int discussion, @Nullable final Integer proposal,
                              final int post) {
        return item(project, discussion, proposal) + "#post-" + post;
    }

    /**
     * Returns the path of a discussion's page.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null} for a general topic
     * @return the path, starting with {@code /}
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public static String item(@NotNull final String project, final int discussion, @Nullable final Integer proposal) {
        Objects.requireNonNull(project, "project");
        return proposal == null ? "/p/" + project + "/discussions/" + discussion
                : proposal(project, proposal);
    }

    /**
     * Returns the path of a proposal's page.
     *
     * @param project  the project key
     * @param proposal the proposal number
     * @return the path, starting with {@code /}
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public static String proposal(@NotNull final String project, final int proposal) {
        Objects.requireNonNull(project, "project");
        return "/p/" + project + "/" + proposal;
    }

    /**
     * Returns the path of a project's page.
     *
     * @param project the project key
     * @return the path, starting with {@code /}
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public static String project(@NotNull final String project) {
        Objects.requireNonNull(project, "project");
        return "/p/" + project;
    }

    /**
     * Returns the path of a project's members in its settings.
     *
     * @param project the project key
     * @return the path, such as {@code /p/xini/settings/members}
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    public static String members(@NotNull final String project) {
        Objects.requireNonNull(project, "project");
        return "/p/" + project + "/settings/members";
    }

    /**
     * Returns the path of the inbox page.
     *
     * @return the path, starting with {@code /}
     */
    @NotNull
    public static String inbox() {
        return "/inbox";
    }

    /**
     * Returns the path of the page where a person chooses their notifications.
     *
     * @return the path, starting with {@code /}
     */
    @NotNull
    public static String settings() {
        return "/settings/notifications";
    }

    /**
     * The base of links on an instance without a public address: {@link #absolute} then gives the path alone, which a
     * browser or a feed reader resolves against the address it reached the server at. The request's {@code Host}
     * header is never used instead, as whoever sends the request chooses it.
     */
    @NotNull
    public static final URI RELATIVE = URI.create("");

    /**
     * Makes a path absolute on the instance's public address.
     *
     * @param base the public address, such as {@code https://proposals.example.org}, or {@link #RELATIVE}
     * @param path the path, starting with {@code /}
     * @return the absolute address, or the path alone on {@link #RELATIVE}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String absolute(@NotNull final URI base, @NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final String text = Objects.requireNonNull(base, "base").toString();
        return (text.endsWith("/") ? text.substring(0, text.length() - 1) : text) + path;
    }
}
