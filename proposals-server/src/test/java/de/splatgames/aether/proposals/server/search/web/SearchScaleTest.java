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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks that the search stays fast in a project of 10,000 proposals and that the database answers its kinds of
 * search from the search indexes, not by reading every row.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SearchScaleTest {

    /**
     * How many proposals the project holds.
     */
    private static final int PROPOSALS = 10_000;

    /**
     * How many proposals one statement writes. Each proposal opens its discussion by a trigger that counts up one
     * row per project; in one statement the versions of that row pile up and every insert walks them all, so small
     * statements are many times faster than one big one.
     */
    private static final int BATCH = 200;

    /**
     * The slowest a search may answer, in milliseconds: far above what it takes, so that only a search that reads
     * every row fails, never a slow machine.
     */
    private static final long LIMIT_MILLIS = 1_500;

    /**
     * The owner of the project.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The words the generated titles are made of.
     */
    private static final String WORDS = "'{alpha,bravo,charlie,delta,echo,foxtrot,golf,hotel,india,juliet,kilo,"
            + "lima,mike,november,oscar,papa,quebec,romeo,sierra,tango,uniform,victor,whiskey,xray,yankee,zulu,"
            + "section,syntax,value,array,include,schema,version,comment,table,key}'";

    /**
     * The syllables the words of the generated texts are made of, three each: 8,000 words, as varied as real text.
     */
    private static final String SYLLABLES = "'{ka,lo,mi,ne,ru,ta,vo,shi,pe,da,zo,fu,gi,be,xa,qui,ro,lu,se,wa}'";

    /**
     * The project with the generated proposals, made once for the class.
     */
    private static String key;

    /**
     * The port of the test server.
     */
    @LocalServerPort
    private int port;

    /**
     * Writes the generated proposals.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Creates the project and its proposals once.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void generate() throws IOException {
        if (key != null) {
            return;
        }
        final String created = ProposalRig.uniqueKey("scale");
        final Reply reply = new ApiClient(this.port).send("POST", "/api/v1/projects", OWNER, Map.of("key", created,
                "name", "Scale", "visibility", "public", "numberPrefix", "SCL", "numberWidth", 5, "preset",
                "simple"));
        assertThat(reply.status()).as(reply.body().toString()).isEqualTo(201);
        final UUID project = this.database.sql("SELECT id FROM project WHERE key = ?").param(created)
                .query(UUID.class).single();
        final String title = "(SELECT string_agg((" + WORDS + "::text[])[1 + ((n * 7 + k * 13) % 36)], ' ') "
                + "FROM generate_series(1, 4) k) || ' ' || chr(98 + n % 24) || chr(97 + (n / 24) % 26) "
                + "|| chr(97 + (n / 624) % 26) || 'ing'";
        final String body = "(SELECT string_agg(s[1 + (n * 31 + k * k * 17) % 20] || s[1 + (n * 7 + k * 11) % 20] "
                + "|| s[1 + (n * k * 3 + 5) % 20], ' ') FROM generate_series(1, 40) k, (SELECT " + SYLLABLES
                + "::text[] AS s) v)";
        for (int from = 1; from <= PROPOSALS; from += BATCH) {
            this.database.sql("INSERT INTO proposal (id, project_id, number, title, state, state_entered_at, draft, "
                            + "draft_format, draft_template_version, draft_updated_at, draft_updated_by, created_at, "
                            + "created_by) SELECT gen_random_uuid(), ?, n, " + title + ", CASE WHEN n % 5 = 0 THEN "
                            + "'review' ELSE 'draft' END, now(), '{}', 1, 1, now(), ?, now(), ? "
                            + "FROM generate_series(?, ?) n")
                    .params(project, OWNER, OWNER, from, from + BATCH - 1).update();
        }
        this.database.sql("INSERT INTO proposal_search (proposal_id, project_id, number, title, state, fields, "
                + "lead, body, authors, activity_at, document) SELECT p.id, p.project_id, p.number, p.title, "
                + "p.state, '{}', left(b.body, 200), b.body, ARRAY[CAST(? AS uuid)], now() - p.number * interval "
                + "'1 minute', setweight(to_tsvector('simple', p.title), 'A') || setweight(to_tsvector('simple', "
                + "b.body), 'C') FROM proposal p, LATERAL (SELECT p.number AS n) x, LATERAL (SELECT " + body
                + " AS body) b WHERE p.project_id = ?").params(OWNER, project).update();
        this.database.sql("ANALYZE proposal_search").update();
        key = created;
    }

    @Test
    @DisplayName("every kind of search answers within the limit in a project of 10,000 proposals")
    void fast() throws IOException {
        final ApiClient api = new ApiClient(this.port);
        final List<String> queries = List.of("4711", "syntax", "\"section syntax\"", "secton",
                "is:review schema -alpha", "by:me sort:number", "number:100..200");
        assertThat(api.send("GET", this.path(""), OWNER, null).status()).isEqualTo(200);
        for (final String query : queries) {
            final long started = System.nanoTime();
            final Reply reply = api.send("GET", this.path(query), OWNER, null);
            final long millis = (System.nanoTime() - started) / 1_000_000;
            assertThat(reply.status()).as(query + ": " + reply.body()).isEqualTo(200);
            assertThat(millis).as("search %s took %d ms", query, millis).isLessThan(LIMIT_MILLIS);
        }
        final Reply number = api.send("GET", this.path("4711"), OWNER, null);
        assertThat(number.body().path("items").get(0).path("number").asInt()).isEqualTo(4711);
        assertThat(api.send("GET", this.path("is:review"), OWNER, null).body().path("total").asInt())
                .isEqualTo(PROPOSALS / 5);
        final long started = System.nanoTime();
        final Reply counts = api.send("GET", "/api/v1/projects/" + key + "/proposals/search/counts?q=is:review"
                + "&q=&q=by:me&q=decided:2026", OWNER, null);
        assertThat(counts.status()).isEqualTo(200);
        assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(LIMIT_MILLIS);
    }

    @Test
    @DisplayName("words, typos, numbers and the recent order are answered from their indexes")
    void indexes() {
        // New entries of a GIN index wait in its pending list, which every index scan reads in full, until a vacuum
        // merges them. How long the list is here depends on what was written before and on when autovacuum last ran,
        // and a long one rightly makes the planner read the rows instead. VACUUM empties it, as autovacuum does.
        this.database.sql("VACUUM ANALYZE proposal_search").update();
        final UUID project = this.database.sql("SELECT id FROM project WHERE key = ?").param(key).query(UUID.class)
                .single();
        assertThat(this.plan("SELECT s.number FROM proposal_search s WHERE s.project_id = ? AND s.document @@ "
                + "to_tsquery('simple', 'syntax:* & schema:*')", project)).contains("proposal_search_document");
        assertThat(this.plan("SELECT s.number FROM proposal_search s WHERE s.project_id = ? AND lower(s.title) %> "
                + "lower('quokkas')", project)).contains("proposal_search_title_trigram");
        // Read a column outside the number indexes and order as a jump to a number does. A query for the number
        // alone is also answered by an index-only scan over every number of the project, which the planner picks or
        // not by the rows other test classes left in the table.
        assertThat(this.plan("SELECT s.number, s.title FROM proposal_search s WHERE s.project_id = ? AND (s.number = "
                + "47 OR s.number::text LIKE '47%') ORDER BY CASE WHEN s.number = 47 THEN 0 ELSE 1 END, "
                + "length(s.number::text), s.number LIMIT 51", project)).contains("proposal_search_number_text");
        assertThat(this.plan("SELECT s.number FROM proposal_search s WHERE s.project_id = ? ORDER BY "
                + "s.activity_at DESC, s.number DESC LIMIT 51", project)).contains("proposal_search_recent");
    }

    /**
     * Returns the plan of a query.
     *
     * @param sql     the query
     * @param project the project the query names
     * @return the plan, one line per node
     */
    @NotNull
    private String plan(@NotNull final String sql, @NotNull final UUID project) {
        final List<String> lines = this.database.sql("EXPLAIN " + sql).param(project).query(String.class).list();
        final String plan = String.join("\n", lines);
        assertThat(Arrays.stream(plan.split("\n")).noneMatch(line -> line.contains("Seq Scan on proposal_search")))
                .as(plan).isTrue();
        return plan;
    }

    /**
     * Returns the search path of a query.
     *
     * @param query the query
     * @return the path
     */
    @NotNull
    private String path(@NotNull final String query) {
        return "/api/v1/projects/" + key + "/proposals/search?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
    }
}
