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

package de.splatgames.aether.proposals.server.proposal;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestActors;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

/**
 * Holds every read of the server to the rule that the unpublished text of a public project stays with the project's
 * people: a proposal that has never been published, and the draft over a published version, are read by the owner,
 * the deciders, the members, the readers and the proposal's own authors, and by nobody else.
 *
 * <p>Seeded: each seed draws a project of never published, changed and published proposals, each unpublished text
 * with a word of its own. Every {@code GET} operation the server maps, every public page and every feed is then asked
 * as an outsider who is signed in and watches the project, and as nobody signed in, for every proposal number and
 * one beyond, and no answer may hold a word the asker may not read. A hidden proposal answers exactly as a missing
 * one, and the lists, the search and its totals leave hidden proposals out, while the project's people and the
 * authors keep reading everything they read before.
 *
 * <p>The number of seeds comes from {@code proposals.seeds}: a number, or {@code all} for {@value #ALL_SEEDS} seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class DraftPrivacyTest {

    /**
     * The seeds of a normal build.
     */
    private static final int DEFAULT_SEEDS = 2;

    /**
     * The seeds of the long run.
     */
    private static final int ALL_SEEDS = 20;

    /**
     * The path variables of the mapped operations.
     */
    @NotNull
    private static final Pattern VARIABLE = Pattern.compile("\\{([a-zA-Z]+)[^}]*}");

    /**
     * The longest wait for one answer.
     */
    @NotNull
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * Finds accounts by username.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The operations the server maps.
     */
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    /**
     * The outsider of the current scene, whose requests carry the session of their browser.
     */
    @Nullable
    private UUID outsider;

    /**
     * The session of the outsider's browser.
     */
    @Nullable
    private String session;

    /**
     * Sends the raw requests of the walk.
     */
    @NotNull
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    /**
     * Returns the seeds to run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("no read of the server shows an outsider or an anonymous reader an unpublished word")
    void nothingUnpublishedLeaks(final long seed) throws IOException {
        final DraftScene scene = this.scene(seed);
        final List<String> paths = this.paths(scene);
        for (final UUID asker : new UUID[] {scene.outsider(), null}) {
            final Map<Integer, String> hidden = scene.secretsHiddenFrom(asker);
            assertThat(hidden).isNotEmpty();
            for (final String path : paths) {
                final String text = path.contains("q=") ? DraftScene.withoutEcho(this.get(path, asker).body())
                        : this.get(path, asker).body();
                for (final Map.Entry<Integer, String> secret : hidden.entrySet()) {
                    assertThat(text).as("%s as %s shows the unpublished text of proposal %d", path,
                                    asker == null ? "nobody" : "the outsider", secret.getKey())
                            .doesNotContain(secret.getValue());
                }
            }
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a proposal never published answers an outsider exactly as a proposal that does not exist")
    void hiddenIsMissing(final long seed) throws IOException {
        final DraftScene scene = this.scene(seed);
        final int missing = scene.far();
        final List<String> templates = this.templates().stream()
                .filter(template -> template.contains("{number}") && !template.contains("/discussions/")
                        && !template.contains("/subscriptions/"))
                .toList();
        for (final DraftScene.Item item : scene.items()) {
            for (final UUID asker : new UUID[] {scene.outsider(), null}) {
                if (scene.seen(asker).contains(item.number())) {
                    continue;
                }
                for (final String template : templates) {
                    final Answer hidden = this.get(fill(template, scene, item.number()), asker);
                    final Answer absent = this.get(fill(template, scene, missing), asker);
                    assertThat(hidden.status()).as(template).isEqualTo(absent.status());
                    assertThat(hidden.body()).as(template)
                            .isEqualTo(scene.asIf(absent.body(), item.number()));
                }
                for (final String page : List.of("/p/%s/%d", "/p/%s/%d/history")) {
                    final Answer hidden = this.get(page.formatted(scene.key(), item.number()), asker);
                    final Answer absent = this.get(page.formatted(scene.key(), missing), asker);
                    assertThat(hidden.status()).as(page).isEqualTo(absent.status());
                    assertThat(hidden.body()).as(page)
                            .isEqualTo(scene.asIf(absent.body(), item.number()));
                }
                if (asker != null) {
                    final Reply watched = scene.outsiderBrowser().send("PUT", "/api/v1/notifications/subscriptions/"
                            + scene.key() + "/proposal/" + item.number(), null, Map.of("level", "all"));
                    final Reply unknown = scene.outsiderBrowser().send("PUT", "/api/v1/notifications/subscriptions/"
                            + scene.key() + "/proposal/" + missing, null, Map.of("level", "all"));
                    assertThat(watched.status()).as("watching").isEqualTo(404);
                    assertThat(watched.body().toString())
                            .isEqualTo(scene.asIf(unknown.body().toString(), item.number()));
                }
            }
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("lists, the search and its totals count only what the asker sees; members and authors keep all")
    void listsAndTotals(final long seed) throws IOException {
        final DraftScene scene = this.scene(seed);
        final List<UUID> askers = new ArrayList<>(List.of(scene.owner(), scene.member(), scene.reader(),
                scene.outsider(), scene.outsideAuthor()));
        askers.add(null);
        for (final UUID asker : askers) {
            final List<Integer> seen = scene.seen(asker);
            final Reply list = scene.expect(200, "GET", scene.path("/proposals?limit=100"), asker, null);
            assertThat(numbers(list.body().path("items"))).as("the list").containsExactlyInAnyOrderElementsOf(seen);
            final Reply search = scene.expect(200, "GET", scene.path("/proposals/search?limit=100"), asker, null);
            assertThat(search.body().path("total").asInt()).as("the search total").isEqualTo(seen.size());
            assertThat(numbers(search.body().path("items"))).containsExactlyInAnyOrderElementsOf(seen);
            final Reply counts = scene.expect(200, "GET", scene.path("/proposals/search/counts?q="
                    + URLEncoder.encode("is:draft", StandardCharsets.UTF_8)), asker, null);
            assertThat(counts.body().path(0).path("count").asInt()).as("the count").isEqualTo(seen.size());
            assertThat(this.listed(scene, asker).path("openProposals").asInt()).as("the project list")
                    .isEqualTo(seen.size());
            for (final DraftScene.Item item : scene.items()) {
                final boolean sees = seen.contains(item.number());
                final Reply read = scene.api().send("GET", scene.path("/proposals/" + item.number()), asker, null);
                assertThat(read.status()).as("proposal %d", item.number()).isEqualTo(sees ? 200 : 404);
                final boolean draft = scene.named(asker) || item.author().equals(asker);
                final Reply text = scene.api().send("GET", scene.path("/proposals/" + item.number() + "/draft"),
                        asker, null);
                assertThat(text.status()).as("the draft of %d", item.number()).isEqualTo(draft ? 200 : 404);
                if (draft && item.secret() != null) {
                    assertThat(text.body().toString()).contains(item.secret());
                }
            }
        }
    }

    /**
     * Builds a scene and keeps its outsider's session for the walk.
     *
     * @param seed the seed
     * @return the scene
     * @throws IOException if a request fails
     */
    @NotNull
    private DraftScene scene(final long seed) throws IOException {
        final DraftScene scene = new DraftScene(this.port, this.accounts, this.rows, seed);
        this.outsider = scene.outsider();
        this.session = scene.outsiderBrowser().cookie("SESSION");
        return scene;
    }

    /**
     * Returns every address of the walk: the mapped {@code GET} operations for every number, the public pages and
     * the search for every secret word.
     *
     * @param scene the scene
     * @return the paths
     */
    @NotNull
    private List<String> paths(@NotNull final DraftScene scene) {
        final Set<String> paths = new LinkedHashSet<>();
        for (final String template : this.templates()) {
            for (int number = 1; number <= scene.missing(); number++) {
                paths.add(fill(template, scene, number));
            }
        }
        for (int number = 1; number <= scene.missing(); number++) {
            paths.add("/p/" + scene.key() + "/" + number);
            paths.add("/p/" + scene.key() + "/" + number + "/history");
            paths.add("/p/" + scene.key() + "/topics/" + number);
        }
        paths.add("/projects");
        paths.add("/p/" + scene.key());
        paths.add("/p/" + scene.key() + "/topics");
        for (final DraftScene.Item item : scene.items()) {
            if (item.secret() != null) {
                final String word = URLEncoder.encode(item.secret(), StandardCharsets.UTF_8);
                paths.add(scene.path("/proposals/search?q=" + word));
                paths.add(scene.path("/proposals/search/counts?q=" + word));
                paths.add("/api/v1/projects/" + scene.key() + "/people/suggestions?q=" + word);
            }
        }
        return List.copyOf(paths);
    }

    /**
     * Returns the path patterns of every mapped {@code GET} operation.
     *
     * @return the patterns
     */
    @NotNull
    private List<String> templates() {
        final Set<String> templates = new LinkedHashSet<>();
        for (final RequestMappingInfo info : this.mappings.getHandlerMethods().keySet()) {
            final Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            if (!methods.isEmpty() && !methods.contains(RequestMethod.GET)) {
                continue;
            }
            if (info.getPathPatternsCondition() != null) {
                templates.addAll(info.getPathPatternsCondition().getPatternValues());
            }
        }
        return templates.stream().filter(template -> template.startsWith("/api/")).sorted().toList();
    }

    /**
     * Fills a path pattern's variables.
     *
     * @param template the pattern
     * @param scene    the scene
     * @param number   the number for proposal and discussion numbers
     * @return the path, with the search word of the walk where the operation takes one
     */
    @NotNull
    private static String fill(@NotNull final String template, @NotNull final DraftScene scene, final int number) {
        final Matcher matcher = VARIABLE.matcher(template);
        final StringBuilder path = new StringBuilder();
        while (matcher.find()) {
            final String value = switch (matcher.group(1)) {
                case "key", "project" -> scene.key();
                case "number" -> String.valueOf(number);
                case "target" -> "proposal";
                case "username" -> scene.outsiderName();
                case "person" -> scene.outsider().toString();
                default -> "1";
            };
            matcher.appendReplacement(path, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(path);
        return path + "?limit=100";
    }


    /**
     * Returns the numbers of a list of summaries or hits.
     *
     * @param items the items
     * @return their numbers
     */
    @NotNull
    private static List<Integer> numbers(@NotNull final JsonNode items) {
        final List<Integer> numbers = new ArrayList<>();
        for (final JsonNode item : items) {
            numbers.add(item.path("number").asInt());
        }
        return numbers;
    }

    /**
     * Finds the scene's project in the project list as a person sees it.
     *
     * @param scene the scene
     * @param asker the person, or {@code null} for nobody signed in
     * @return the project's entry
     * @throws IOException if a request fails
     */
    @NotNull
    private JsonNode listed(@NotNull final DraftScene scene, @Nullable final UUID asker) throws IOException {
        String cursor = null;
        do {
            final Reply page = scene.expect(200, "GET", "/api/v1/projects?limit=100"
                    + (cursor == null ? "" : "&cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8)), asker,
                    null);
            for (final JsonNode item : page.body().path("items")) {
                if (item.path("key").asString().equals(scene.key())) {
                    return item;
                }
            }
            cursor = page.body().path("nextCursor").isNull() ? null : page.body().path("nextCursor").asString(null);
        } while (cursor != null);
        throw new AssertionError("the project list does not show " + scene.key());
    }

    /**
     * Sends a {@code GET} with any answer type accepted.
     *
     * @param path  the path
     * @param asker who asks, or {@code null} for nobody signed in
     * @return the answer
     * @throws IOException if the request fails
     */
    @NotNull
    private Answer get(@NotNull final String path, @Nullable final UUID asker) throws IOException {
        return this.send("GET", path, asker);
    }

    /**
     * Sends a request with any answer type accepted.
     *
     * @param method the method
     * @param path   the path
     * @param asker  who asks, or {@code null} for nobody signed in
     * @return the answer, a zip archive read as the text of its files
     * @throws IOException if the request fails
     */
    @NotNull
    private Answer send(@NotNull final String method, @NotNull final String path, @Nullable final UUID asker)
            throws IOException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(ApiClient.origin(this.port) + path))
                .timeout(TIMEOUT).header("Accept", "*/*");
        if (asker != null) {
            request.header(TestActors.PERSON, asker.toString());
            if (asker.equals(this.outsider) && this.session != null) {
                request.header("Cookie", "SESSION=" + this.session);
            }
        }
        request.method(method, HttpRequest.BodyPublishers.noBody());
        try {
            final HttpResponse<byte[]> response = this.http.send(request.build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            return new Answer(response.statusCode(), DraftScene.text(response.body()));
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("the request was interrupted", exception);
        }
    }

    /**
     * An answer of the walk.
     *
     * @param status the status code
     * @param body   the body as text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Answer(int status, @NotNull String body) {
    }
}
