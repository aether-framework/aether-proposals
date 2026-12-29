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


package de.splatgames.aether.proposals.server.exchange.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.exchange.ExchangeRig;
import de.splatgames.aether.proposals.server.exchange.XiniExchange;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.TestActors;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks the exchange endpoints over HTTP: format, import of a zip body, export as a zip download, and the problem
 * documents of refusals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ExchangeApiTest {

    /**
     * The owner of the project.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * Someone who may read the public project but not import.
     */
    private static final UUID GUEST = UUID.randomUUID();

    /**
     * The first file of the tests.
     */
    private static final String XIP6 = "XIP-0006-traits-and-generic-bounds.md";

    /**
     * Reads JSON answers.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The port of the test server.
     */
    @LocalServerPort
    private int port;

    /**
     * The database of the test server.
     */
    @Autowired
    private JdbcClient database;

    /**
     * Its transactions.
     */
    @Autowired
    private TransactionTemplate transactions;

    /**
     * Its read snapshots.
     */
    @Autowired
    private ReadSnapshot snapshot;

    /**
     * Sends requests.
     */
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /**
     * The base path of the project's exchange endpoints.
     */
    private String base;

    /**
     * The CSRF token the server handed out, sent with every request that changes something.
     */
    private String csrf;

    /**
     * Creates a XINI project owned by {@link #OWNER}.
     */
    @BeforeEach
    void project() {
        final ExchangeRig x = new ExchangeRig(this.database, this.transactions, this.snapshot,
                Actor.person(new PersonId(OWNER)));
        this.base = "/api/v1/projects/" + x.project.key() + "/exchange";
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        this.csrf = browser.cookie("XSRF-TOKEN");
        assertThat(this.csrf).isNotNull();
    }

    /**
     * Sends a request with a raw body.
     *
     * @param method the method
     * @param path   the path
     * @param person who asks
     * @param type   the body's media type, or {@code null} for no body
     * @param body   the body
     * @return the answer
     * @throws IOException if the request fails
     */
    @NotNull
    private HttpResponse<byte[]> send(@NotNull final String method,
                                      @NotNull final String path,
                                      @NotNull final UUID person,
                                      @Nullable final String type,
                                      @NotNull final byte[] body) throws IOException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.port
                + path)).timeout(Duration.ofSeconds(10)).header(TestActors.PERSON, person.toString())
                .header("Accept", "application/json, application/zip, application/problem+json");
        if (!"GET".equals(method)) {
            // As a browser does: the token from the cookie, echoed in the header.
            request.header("Cookie", "XSRF-TOKEN=" + this.csrf).header("X-XSRF-TOKEN", this.csrf);
        }
        if (type == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", type).method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        }
        try {
            return this.http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", exception);
        }
    }

    /**
     * Reads a JSON answer.
     *
     * @param response the answer
     * @return its body
     */
    @NotNull
    private static JsonNode json(@NotNull final HttpResponse<byte[]> response) {
        return JSON.readTree(new String(response.body(), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("the owner imports a zip and downloads the same file back as an attachment")
    void importAndExport() throws IOException {
        final byte[] archive = ExchangeRig.zip(Map.of(XIP6, XiniExchange.file(XIP6)));

        final HttpResponse<byte[]> dry = this.send("POST", this.base + "/import?dryRun=true", OWNER,
                ExchangeController.ZIP, archive);
        assertThat(dry.statusCode()).isEqualTo(200);
        assertThat(json(dry).path("applied").asBoolean()).isFalse();

        final HttpResponse<byte[]> imported = this.send("POST", this.base + "/import", OWNER,
                ExchangeController.ZIP, archive);
        assertThat(imported.statusCode()).as(new String(imported.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        final JsonNode report = json(imported);
        assertThat(report.path("applied").asBoolean()).isTrue();
        assertThat(report.path("files").get(0).path("outcome").asString()).isEqualTo("created");
        assertThat(report.path("files").get(0).path("number").asInt()).isEqualTo(6);

        final HttpResponse<byte[]> exported = this.send("GET", this.base + "/export", GUEST, null, new byte[0]);
        assertThat(exported.statusCode()).isEqualTo(200);
        assertThat(exported.headers().firstValue("Content-Type")).hasValueSatisfying(type -> assertThat(type)
                .startsWith("application/zip"));
        assertThat(exported.headers().firstValue("Content-Disposition")).hasValueSatisfying(value ->
                assertThat(value).contains("attachment").contains("-proposals.zip"));
        assertThat(ExchangeRig.unzip(exported.body()).get(XIP6)).isEqualTo(XiniExchange.file(XIP6));
        assertThat(exported.headers().firstValue(ExchangeController.WARNINGS)).hasValue("0");
        final HttpResponse<byte[]> warnings = this.send("GET", this.base + "/export/warnings", GUEST, null,
                new byte[0]);
        assertThat(warnings.statusCode()).isEqualTo(200);
        assertThat(json(warnings).path("warnings").isArray()).isTrue();
        assertThat(json(warnings).path("warnings").size()).isZero();
    }

    @Test
    @DisplayName("a text change to an accepted proposal needs the message parameter, which the new version keeps")
    void amendmentMessage() throws IOException {
        final String text = new String(XiniExchange.file(XIP6), StandardCharsets.UTF_8);
        this.send("POST", this.base + "/import", OWNER, ExchangeController.ZIP, ExchangeRig.zip(Map.of(XIP6,
                XiniExchange.file(XIP6))));
        final String accepted = text.replace("| Status | Draft |", "| Status | Accepted |");
        assertThat(this.send("POST", this.base + "/import", OWNER, ExchangeController.ZIP, ExchangeRig.zip(Map.of(
                XIP6, accepted.getBytes(StandardCharsets.UTF_8)))).statusCode()).isEqualTo(200);
        final byte[] amended = ExchangeRig.zip(Map.of(XIP6, accepted.replace("## Security\n",
                "## Security\n\nAmended.\n").getBytes(StandardCharsets.UTF_8)));

        final HttpResponse<byte[]> without = this.send("POST", this.base + "/import", OWNER, ExchangeController.ZIP,
                amended);
        assertThat(without.statusCode()).isEqualTo(422);
        assertThat(json(without).path("report").path("files").get(0).path("reason").asString()).contains("amend");

        final HttpResponse<byte[]> with = this.send("POST", this.base + "/import?message=Clarify%20security", OWNER,
                ExchangeController.ZIP, amended);
        assertThat(with.statusCode()).as(new String(with.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(json(with).path("files").get(0).path("outcome").asString()).isEqualTo("revised");

        final HttpResponse<byte[]> tooLong = this.send("POST", this.base + "/import?message=" + "x".repeat(2_001),
                OWNER, ExchangeController.ZIP, amended);
        assertThat(tooLong.statusCode()).isEqualTo(422);
        assertThat(json(tooLong).path("detail").asString()).contains("2000");
    }

    @Test
    @DisplayName("refusals answer with problem documents: a guest 403, a broken archive 400, a broken file 422 "
            + "with the report, a body over the limit 413")
    void refusals() throws IOException {
        final byte[] archive = ExchangeRig.zip(Map.of(XIP6, XiniExchange.file(XIP6)));
        assertThat(this.send("POST", this.base + "/import", GUEST, ExchangeController.ZIP, archive).statusCode())
                .isEqualTo(403);

        final HttpResponse<byte[]> notZip = this.send("POST", this.base + "/import", OWNER, ExchangeController.ZIP,
                "plain".getBytes(StandardCharsets.UTF_8));
        assertThat(notZip.statusCode()).isEqualTo(400);
        assertThat(json(notZip).path("type").asString()).endsWith("archive-invalid");

        final byte[] broken = ExchangeRig.zip(Map.of(XIP6, "# XIP-0006: Traits and generic bounds\n"
                .getBytes(StandardCharsets.UTF_8)));
        final HttpResponse<byte[]> refused = this.send("POST", this.base + "/import", OWNER,
                ExchangeController.ZIP, broken);
        assertThat(refused.statusCode()).isEqualTo(422);
        assertThat(refused.headers().firstValue("Content-Type")).hasValueSatisfying(type -> assertThat(type)
                .startsWith("application/problem+json"));
        final JsonNode problem = json(refused);
        assertThat(problem.path("type").asString()).endsWith("import-refused");
        assertThat(problem.path("report").path("files").get(0).path("outcome").asString()).isEqualTo("refused");
        assertThat(problem.path("report").path("files").get(0).path("reason").asString()).isNotBlank();

        final HttpResponse<byte[]> large = this.send("POST", this.base + "/import", OWNER, ExchangeController.ZIP,
                new byte[3 * 1024 * 1024]);
        assertThat(large.statusCode()).isEqualTo(413);

        assertThat(this.send("POST", this.base + "/import", OWNER, "application/json", "{}".getBytes(
                StandardCharsets.UTF_8)).statusCode()).isEqualTo(415);
    }

    @Test
    @DisplayName("the format is read by anyone who reads the project and changed only by the owner")
    void format() throws IOException {
        final ApiClient api = new ApiClient(this.port);
        final Reply read = api.send("GET", this.base + "/format", GUEST, null);
        assertThat(read.status()).isEqualTo(200);
        assertThat(read.body().path("stored").asBoolean()).isTrue();
        assertThat(read.body().path("format").path("fileName").asString()).isEqualTo("{prefix}-{number}-{slug}.md");
        assertThat(read.body().path("problems").isEmpty()).isTrue();

        final JsonNode format = read.body().path("format");
        assertThat(api.send("PUT", this.base + "/format", GUEST, format).status()).isEqualTo(403);
        final Reply saved = api.send("PUT", this.base + "/format", OWNER, format);
        assertThat(saved.status()).as(saved.body().toString()).isEqualTo(200);

        final Reply invalid = api.send("PUT", this.base + "/format", OWNER, Map.of("fileName", "{slug}.md",
                "titleLine", "# {title}"));
        assertThat(invalid.status()).isEqualTo(422);
        assertThat(invalid.problem()).isEqualTo("exchange-format-invalid");
        assertThat(invalid.body().path("problems").size()).isPositive();
    }
}
