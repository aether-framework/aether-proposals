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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Runs random sequences of saving, renaming, changing, deleting and ordering views from two browser tabs of the same
 * person, each knowing only what it read last, against a model: after every step the stored views equal the model,
 * no change based on an older version is written, and no number is given twice.
 *
 * <p>The number of seeds comes from {@code proposals.seeds}: a number, or {@code all} for {@value #ALL_SEEDS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SavedViewModelTest {

    /**
     * How many seeds run by default.
     */
    private static final int DEFAULT_SEEDS = 3;

    /**
     * How many seeds run with {@code all}.
     */
    private static final int ALL_SEEDS = 60;

    /**
     * How many steps a sequence takes.
     */
    private static final int STEPS = 30;

    /**
     * The names the steps choose from; two differ only in case.
     */
    private static final List<String> NAMES = List.of("Mine", "mine", "Kabuki", "Open work", "Decided", " Spaced ");

    /**
     * The searches the steps choose from; the last ones are refused.
     */
    private static final List<String> QUERIES = List.of("is:review", "by:me", "pattern -draft", "sort:number",
            "", "status:open", "is:bogus");

    /**
     * How many of {@link #QUERIES} the project accepts.
     */
    private static final int VALID_QUERIES = 5;

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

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
    @DisplayName("random changes from two tabs keep the views equal to the model and never overwrite unseen")
    void randomSequences(final long seed) throws IOException {
        final Random random = new Random(seed);
        final ApiClient api = new ApiClient(this.port);
        final UUID person = UUID.randomUUID();
        final String key = ProposalRig.uniqueKey("views");
        final Reply project = api.send("POST", "/api/v1/projects", person, Map.of("key", key, "name", "Views",
                "visibility", "public", "numberPrefix", "VW", "numberWidth", 3, "preset", "simple"));
        assertThat(project.status()).isEqualTo(201);
        final String base = "/api/v1/projects/" + key + "/views";

        final Map<Integer, View> model = new LinkedHashMap<>();
        final List<Map<Integer, Long>> tabs = List.of(new HashMap<>(), new HashMap<>());
        final List<String> steps = new ArrayList<>();
        int highest = 0;
        for (int step = 0; step < STEPS; step++) {
            final Map<Integer, Long> tab = tabs.get(random.nextInt(tabs.size()));
            final String where = "seed " + seed + ", step " + step + ": " + steps;
            switch (random.nextInt(6)) {
                case 0, 1 -> {
                    final String name = NAMES.get(random.nextInt(NAMES.size()));
                    final int choice = random.nextInt(QUERIES.size());
                    steps.add("create " + name + " " + QUERIES.get(choice));
                    final Reply reply = api.send("POST", base, person, Map.of("name", name, "query",
                            QUERIES.get(choice)));
                    if (choice >= VALID_QUERIES) {
                        assertThat(reply.status()).as(where).isEqualTo(400);
                        assertThat(reply.problem()).as(where).isEqualTo("query-invalid");
                    } else if (taken(model, name.strip(), null)) {
                        assertThat(reply.status()).as(where).isEqualTo(409);
                        assertThat(reply.problem()).as(where).isEqualTo("view-name-taken");
                    } else {
                        assertThat(reply.status()).as(where + " " + reply.body()).isEqualTo(201);
                        final int number = reply.body().path("number").asInt();
                        assertThat(number).as(where + ": numbers are never given twice").isGreaterThan(highest);
                        highest = number;
                        model.put(number, new View(name.strip(), QUERIES.get(choice).strip(), 1));
                        tab.put(number, 1L);
                    }
                }
                case 2 -> {
                    final Integer number = pick(random, tab, highest);
                    final long version = tab.getOrDefault(number, 1L);
                    final String name = random.nextBoolean() ? NAMES.get(random.nextInt(NAMES.size())) : null;
                    final String query = random.nextBoolean() || name == null
                            ? QUERIES.get(random.nextInt(VALID_QUERIES)) : null;
                    steps.add("change " + number + "@" + version + " " + name + " " + query);
                    final Map<String, Object> body = new HashMap<>();
                    body.put("version", version);
                    if (name != null) {
                        body.put("name", name);
                    }
                    if (query != null) {
                        body.put("query", query);
                    }
                    final Reply reply = api.send("PATCH", base + "/" + number, person, body);
                    final View now = model.get(number);
                    if (now == null) {
                        assertThat(reply.status()).as(where).isEqualTo(404);
                        tab.remove(number);
                    } else if (now.version() != version) {
                        assertThat(reply.status()).as(where).isEqualTo(409);
                        assertThat(reply.problem()).as(where).isEqualTo("version-conflict");
                        tab.put(number, reply.body().path("view").path("version").asLong());
                    } else if (name != null && taken(model, name.strip(), number)) {
                        assertThat(reply.status()).as(where).isEqualTo(409);
                        assertThat(reply.problem()).as(where).isEqualTo("view-name-taken");
                    } else {
                        assertThat(reply.status()).as(where + " " + reply.body()).isEqualTo(200);
                        final String newName = name == null ? now.name() : name.strip();
                        final String newQuery = query == null ? now.query() : query.strip();
                        final boolean same = newName.equals(now.name()) && newQuery.equals(now.query());
                        final View changed = new View(newName, newQuery, same ? now.version() : now.version() + 1);
                        model.put(number, changed);
                        tab.put(number, changed.version());
                    }
                }
                case 3 -> {
                    final Integer number = pick(random, tab, highest);
                    final boolean checked = random.nextBoolean();
                    final long version = tab.getOrDefault(number, 1L);
                    steps.add("delete " + number + (checked ? "@" + version : ""));
                    final Reply reply = api.send("DELETE", base + "/" + number + (checked ? "?version=" + version
                            : ""), person, null);
                    final View now = model.get(number);
                    if (now == null) {
                        assertThat(reply.status()).as(where).isEqualTo(404);
                    } else if (checked && now.version() != version) {
                        assertThat(reply.status()).as(where).isEqualTo(409);
                    } else {
                        assertThat(reply.status()).as(where).isEqualTo(204);
                        model.remove(number);
                    }
                    tab.remove(number);
                }
                case 4 -> {
                    final List<Integer> order = new ArrayList<>(tab.keySet());
                    Collections.shuffle(order, random);
                    steps.add("order " + order);
                    final Reply reply = api.send("PUT", base + "/order", person, Map.of("numbers", order));
                    if (!new HashSet<>(order).equals(model.keySet())) {
                        assertThat(reply.status()).as(where).isEqualTo(409);
                        assertThat(reply.problem()).as(where).isEqualTo("version-conflict");
                    } else {
                        assertThat(reply.status()).as(where + " " + reply.body()).isEqualTo(200);
                        final Map<Integer, View> ordered = new LinkedHashMap<>();
                        order.forEach(number -> ordered.put(number, model.get(number)));
                        model.clear();
                        model.putAll(ordered);
                    }
                }
                default -> {
                    steps.add("read");
                    tab.clear();
                    final Reply reply = api.send("GET", base, person, null);
                    reply.body().forEach(view -> tab.put(view.path("number").asInt(),
                            view.path("version").asLong()));
                }
            }
            this.expect(api, base, person, model, where);
        }
        final Reply other = api.send("GET", base, UUID.randomUUID(), null);
        assertThat(other.body().size()).as("views are personal").isZero();
    }

    /**
     * Checks that the stored views equal the model, in order.
     *
     * @param api    the client
     * @param base   the views path
     * @param person the person
     * @param model  the model
     * @param where  the seed and steps, for the message
     * @throws IOException if the request fails
     */
    private void expect(@NotNull final ApiClient api, @NotNull final String base, @NotNull final UUID person,
                        @NotNull final Map<Integer, View> model, @NotNull final String where) throws IOException {
        final JsonNode stored = api.send("GET", base, person, null).body();
        final List<String> actual = new ArrayList<>();
        stored.forEach(view -> actual.add(view.path("number").asInt() + " " + view.path("name").asString() + " | "
                + view.path("query").asString() + " v" + view.path("version").asLong()));
        final List<String> expected = new ArrayList<>();
        model.forEach((number, view) -> expected.add(number + " " + view.name() + " | " + view.query() + " v"
                + view.version()));
        assertThat(actual).as(where).isEqualTo(expected);
    }

    /**
     * Tells whether another view has a name, ignoring case.
     *
     * @param model the model
     * @param name  the name
     * @param self  the view being renamed, or {@code null}
     * @return whether the name is taken
     */
    private static boolean taken(@NotNull final Map<Integer, View> model, @NotNull final String name,
                                 @Nullable final Integer self) {
        return model.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(self)
                && entry.getValue().name().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT)));
    }

    /**
     * Picks a view number: mostly one the tab knows, sometimes one that never existed or was deleted.
     *
     * @param random  the randomness
     * @param tab     what the tab knows
     * @param highest the highest number given
     * @return the number
     */
    @NotNull
    private static Integer pick(@NotNull final Random random, @NotNull final Map<Integer, Long> tab,
                                final int highest) {
        if (tab.isEmpty() || random.nextInt(5) == 0) {
            return 1 + random.nextInt(highest + 1);
        }
        final List<Integer> known = new ArrayList<>(tab.keySet());
        return known.get(random.nextInt(known.size()));
    }

    /**
     * A view as the model holds it.
     *
     * @param name    the name
     * @param query   the search
     * @param version the version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record View(@NotNull String name, @NotNull String query, long version) {
    }
}
