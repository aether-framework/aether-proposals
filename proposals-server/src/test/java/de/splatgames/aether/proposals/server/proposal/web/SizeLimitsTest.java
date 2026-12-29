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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.platform.web.BodyLimitFilter;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.proposal.content.ContentRules;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks the edges of the size limits over HTTP: a section of exactly the most characters passes and one more is
 * refused, and a body of exactly 2 MiB is read while one byte more is refused, with and without a length.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class SizeLimitsTest {

    /**
     * The owner of the project and author of its proposal.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * The port of the test server.
     */
    @LocalServerPort
    private int port;

    /**
     * Talks to the server.
     */
    private ApiClient api;

    /**
     * The draft address of the test's proposal.
     */
    private String draft;

    /**
     * Creates a project with one proposal.
     *
     * @throws IOException if a request fails
     */
    @BeforeEach
    void proposal() throws IOException {
        this.api = new ApiClient(this.port);
        final String key = ProposalRig.uniqueKey("size");
        assertThat(this.api.send("POST", "/api/v1/projects", OWNER, Map.of("key", key, "name", "Size",
                "visibility", "public", "numberPrefix", "S", "numberWidth", 2, "preset", "simple")).status())
                .isEqualTo(201);
        assertThat(this.api.send("POST", "/api/v1/projects/" + key + "/proposals", OWNER, Map.of("title", "Big"))
                .status()).isEqualTo(201);
        this.draft = "/api/v1/projects/" + key + "/proposals/1/draft";
    }

    /**
     * Returns a draft save whose summary holds a text.
     *
     * @param summary the summary
     * @return the body
     */
    @NotNull
    private static Map<String, Object> save(@NotNull final String summary) {
        return Map.of("draftVersion", 1, "templateVersion", 1, "title", "Big", "fields", Map.of(),
                "sections", Map.of("summary", summary));
    }

    /**
     * Returns the bytes of a draft save padded to an exact size.
     *
     * @param size the size in bytes
     * @return the body
     */
    @NotNull
    private static byte[] body(final long size) {
        final String prefix = "{\"draftVersion\":1,\"templateVersion\":1,\"title\":\"Big\",\"fields\":{},"
                + "\"sections\":{\"summary\":\"";
        final String suffix = "\"}}";
        final int text = (int) (size - prefix.length() - suffix.length());
        final byte[] bytes = (prefix + "a".repeat(text) + suffix).getBytes(StandardCharsets.UTF_8);
        assertThat(bytes).hasSize((int) size);
        return bytes;
    }

    @Test
    @DisplayName("a section of exactly the most characters is saved, one character more is refused")
    void sectionEdge() throws IOException {
        final Reply over = this.api.send("PUT", this.draft, OWNER, save("a".repeat(ContentRules.SECTION_LENGTH + 1)));
        assertThat(over.status()).isEqualTo(422);
        assertThat(over.problem()).isEqualTo("section-too-long");
        assertThat(over.body().path("sections").get(0).asString()).isEqualTo("summary");
        assertThat(over.body().path("limit").asInt()).isEqualTo(ContentRules.SECTION_LENGTH);
        assertThat(this.api.send("GET", this.draft, OWNER, null).body().path("draftVersion").asLong()).isEqualTo(1);

        final Reply exact = this.api.send("PUT", this.draft, OWNER, save("a".repeat(ContentRules.SECTION_LENGTH)));
        assertThat(exact.status()).as(exact.body().toString()).isEqualTo(200);
        assertThat(exact.body().path("draftVersion").asLong()).isEqualTo(2);
    }

    @Test
    @DisplayName("characters outside the Basic Multilingual Plane count once")
    void codePoints() throws IOException {
        final String emoji = new String(Character.toChars(0x1F600));
        final Reply exact = this.api.send("PUT", this.draft, OWNER, save(emoji.repeat(ContentRules.SECTION_LENGTH)));
        assertThat(exact.status()).as(exact.body().toString()).isEqualTo(200);
    }

    @Test
    @DisplayName("a body of exactly 2 MiB is read, one byte more is refused before it is read")
    void announcedBody() throws IOException {
        final Reply exact = this.api.sendRaw("PUT", this.draft, OWNER, body(BodyLimitFilter.LIMIT), false);
        assertThat(exact.problem()).as(exact.body().toString()).isEqualTo("section-too-long");

        final Reply over = this.api.sendRaw("PUT", this.draft, OWNER, body(BodyLimitFilter.LIMIT + 1), false);
        assertThat(over.status()).isEqualTo(413);
        assertThat(over.problem()).isEqualTo("body-too-large");
        assertThat(over.body().path("limit").asLong()).isEqualTo(BodyLimitFilter.LIMIT);
    }

    @Test
    @DisplayName("a body without a length is counted while read and refused at the first byte past 2 MiB")
    void chunkedBody() throws IOException {
        final Reply exact = this.api.sendRaw("PUT", this.draft, OWNER, body(BodyLimitFilter.LIMIT), true);
        assertThat(exact.problem()).as(exact.body().toString()).isEqualTo("section-too-long");

        final Reply over = this.api.sendRaw("PUT", this.draft, OWNER, body(BodyLimitFilter.LIMIT + 1), true);
        assertThat(over.status()).as(over.body().toString()).isEqualTo(413);
        assertThat(over.problem()).isEqualTo("body-too-large");
        assertThat(this.api.send("GET", this.draft, OWNER, null).body().path("draftVersion").asLong()).isEqualTo(1);
    }
}
