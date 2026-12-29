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

package de.splatgames.aether.proposals.server.publicpage;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.util.UriUtils;

/**
 * An address the server draws as a public page: one of the browser application's routes that shows a project, a
 * proposal, a proposal's versions, the topics or a topic.
 *
 * <p>The addresses are read as the browser application reads them, so both answer the same link: a trailing slash is
 * ignored, every segment is percent-decoded, and a proposal is named by its number, with leading zeros or with the
 * project's prefix ({@code XIP-0004}). Every other address, the application's own routes such as {@code /p/xini/new}
 * or {@code /p/xini/settings} included, is no public page and stays with the application.
 *
 * <p>Instances are immutable values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface PublicRoute {

    /**
     * A proposal number as the browser application reads it: an optional prefix, leading zeros, up to nine digits.
     */
    @NotNull
    Pattern PROPOSAL_NUMBER = Pattern.compile("^(?:[A-Za-z][A-Za-z0-9]*-)?0*(\\d{1,9})$");

    /**
     * A topic number: up to nine digits without a leading zero.
     */
    @NotNull
    Pattern TOPIC_NUMBER = Pattern.compile("^[1-9]\\d{0,8}$");

    /**
     * Returns the project key the page belongs to.
     *
     * @return the key, as decoded from the address
     */
    @NotNull
    String project();

    /**
     * Returns the page's own address, the one its canonical link and its link preview name.
     *
     * @return the path, starting with {@code /p/}, the key percent-encoded
     */
    @NotNull
    String path();

    /**
     * Reads an address.
     *
     * @param path the path of the request, percent-encoded as it arrived
     * @return the page, or empty if the address is no public page or is malformed
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    static Optional<PublicRoute> parse(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        String trimmed = path;
        while (trimmed.length() > 1 && trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (!trimmed.startsWith("/p/")) {
            return Optional.empty();
        }
        final List<String> segments = new ArrayList<>();
        for (final String raw : trimmed.substring(3).split("/", -1)) {
            final String decoded;
            try {
                decoded = UriUtils.decode(raw, StandardCharsets.UTF_8);
            } catch (final IllegalArgumentException exception) {
                return Optional.empty();
            }
            segments.add(decoded);
        }
        final String key = segments.getFirst();
        if (key.isEmpty()) {
            return Optional.empty();
        }
        return switch (segments.size()) {
            case 1 -> Optional.of(new ProjectPage(key));
            case 2 -> "discussions".equals(segments.get(1)) ? Optional.of(new TopicsPage(key))
                    : number(segments.get(1)).map(number -> new ProposalPage(key, number));
            case 3 -> {
                if ("discussions".equals(segments.get(1))) {
                    yield TOPIC_NUMBER.matcher(segments.get(2)).matches()
                            ? Optional.of(new TopicPage(key, Integer.parseInt(segments.get(2)))) : Optional.empty();
                }
                yield "history".equals(segments.get(2))
                        ? number(segments.get(1)).map(number -> new HistoryPage(key, number)) : Optional.empty();
            }
            default -> Optional.empty();
        };
    }

    /**
     * Reads a proposal number.
     *
     * @param segment the segment
     * @return the number, or empty if the segment names none or names 0
     */
    @NotNull
    private static Optional<Integer> number(@NotNull final String segment) {
        final Matcher match = PROPOSAL_NUMBER.matcher(segment);
        if (!match.matches()) {
            return Optional.empty();
        }
        final int number = Integer.parseInt(match.group(1));
        return number > 0 ? Optional.of(number) : Optional.empty();
    }

    /**
     * Returns the address of a project's pages.
     *
     * @param key the project key
     * @return {@code /p/} and the encoded key
     */
    @NotNull
    private static String base(@NotNull final String key) {
        return "/p/" + UriUtils.encodePathSegment(key, StandardCharsets.UTF_8);
    }

    /**
     * A project's overview: its proposals with their states.
     *
     * @param project the project key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ProjectPage(@NotNull String project) implements PublicRoute {

        /**
         * Checks the key.
         *
         * @param project the project key
         * @throws NullPointerException if {@code project} is {@code null}
         */
        public ProjectPage {
            Objects.requireNonNull(project, "project");
        }

        /**
         * Returns the page's address.
         *
         * @return {@code /p/<key>}
         */
        @NotNull
        @Override
        public String path() {
            return base(this.project);
        }
    }

    /**
     * A proposal: its head, its newest version, its decision and its discussion.
     *
     * @param project the project key
     * @param number  the proposal number, positive
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ProposalPage(@NotNull String project, int number) implements PublicRoute {

        /**
         * Checks the key.
         *
         * @param project the project key
         * @param number  the number
         * @throws NullPointerException if {@code project} is {@code null}
         */
        public ProposalPage {
            Objects.requireNonNull(project, "project");
        }

        /**
         * Returns the page's address.
         *
         * @return {@code /p/<key>/<number>}
         */
        @NotNull
        @Override
        public String path() {
            return base(this.project) + "/" + this.number;
        }
    }

    /**
     * The list of a proposal's published versions.
     *
     * @param project the project key
     * @param number  the proposal number, positive
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record HistoryPage(@NotNull String project, int number) implements PublicRoute {

        /**
         * Checks the key.
         *
         * @param project the project key
         * @param number  the number
         * @throws NullPointerException if {@code project} is {@code null}
         */
        public HistoryPage {
            Objects.requireNonNull(project, "project");
        }

        /**
         * Returns the page's address.
         *
         * @return {@code /p/<key>/<number>/history}
         */
        @NotNull
        @Override
        public String path() {
            return base(this.project) + "/" + this.number + "/history";
        }
    }

    /**
     * A project's general topics.
     *
     * @param project the project key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TopicsPage(@NotNull String project) implements PublicRoute {

        /**
         * Checks the key.
         *
         * @param project the project key
         * @throws NullPointerException if {@code project} is {@code null}
         */
        public TopicsPage {
            Objects.requireNonNull(project, "project");
        }

        /**
         * Returns the page's address.
         *
         * @return {@code /p/<key>/discussions}
         */
        @NotNull
        @Override
        public String path() {
            return base(this.project) + "/discussions";
        }
    }

    /**
     * A general topic and its posts.
     *
     * @param project the project key
     * @param number  the discussion number, positive
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TopicPage(@NotNull String project, int number) implements PublicRoute {

        /**
         * Checks the key.
         *
         * @param project the project key
         * @param number  the number
         * @throws NullPointerException if {@code project} is {@code null}
         */
        public TopicPage {
            Objects.requireNonNull(project, "project");
        }

        /**
         * Returns the page's address.
         *
         * @return {@code /p/<key>/discussions/<number>}
         */
        @NotNull
        @Override
        public String path() {
            return base(this.project) + "/discussions/" + this.number;
        }
    }
}
