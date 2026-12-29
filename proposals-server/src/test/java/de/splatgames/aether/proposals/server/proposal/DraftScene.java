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
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A public project with proposals drawn from a seed, some of them never published and some with an unpublished draft
 * over a published version, each unpublished text carrying a word of its own that nobody outside the project may
 * ever read.
 *
 * <p>The cast: the owner, a member, a reader (a member with the role reader), an outsider who is signed in, watches
 * the project and is named by it in no way, and an outside author: a signed-in person the project does not name
 * either, who starts a proposal of their own in the public project and never publishes it. The outsider watches the
 * project from before the first proposal, so every event of the project reaches their inbox if it is let through.
 *
 * <p>Thread safety: not thread-safe; one scene belongs to one test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DraftScene {

    /**
     * What became of a proposal.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * Started and saved, never published: the whole proposal is unpublished.
         */
        NEVER,

        /**
         * Published once, then saved again: the draft over the published version is unpublished.
         */
        CHANGED,

        /**
         * Published once and left as it is.
         */
        PUBLISHED
    }

    /**
     * One proposal of the scene.
     *
     * @param number the proposal's number
     * @param kind   what became of it
     * @param secret the word only its unpublished text holds, {@code null} for a published proposal without a draft
     * @param author who started it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Item(int number, @NotNull Kind kind, @Nullable String secret, @NotNull UUID author) {
    }

    /**
     * Reads answers to drop their echo.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The client the scene was built with.
     */
    @NotNull
    private final ApiClient api;

    /**
     * The project's key.
     */
    @NotNull
    private final String key;

    /**
     * The owner.
     */
    @NotNull
    private final UUID owner;

    /**
     * The member.
     */
    @NotNull
    private final UUID member;

    /**
     * The reader.
     */
    @NotNull
    private final UUID reader;

    /**
     * The outsider.
     */
    @NotNull
    private final UUID outsider;

    /**
     * The outsider's username.
     */
    @NotNull
    private final String outsiderName;

    /**
     * The outsider's browser, signed in: the notification operations read the session, not the test header.
     */
    @NotNull
    private final ApiClient outsiderBrowser;

    /**
     * The outside author.
     */
    @NotNull
    private final UUID outsideAuthor;

    /**
     * The proposals, by number.
     */
    @NotNull
    private final List<Item> items = new ArrayList<>();

    /**
     * Builds the scene.
     *
     * @param port     the port of the running server
     * @param accounts creates the accounts
     * @param rows     finds the accounts
     * @param seed     the seed that draws the proposals
     * @throws IOException if a request fails
     */
    public DraftScene(final int port, @NotNull final Accounts accounts, @NotNull final AccountRows rows,
                      final long seed) throws IOException {
        ApiClient.administrator(port);
        this.api = new ApiClient(port);
        final Random random = new Random(seed);
        this.owner = id(rows, TestAccounts.member(accounts));
        final String memberName = TestAccounts.member(accounts);
        this.member = id(rows, memberName);
        final String readerName = TestAccounts.member(accounts);
        this.reader = id(rows, readerName);
        this.outsiderName = TestAccounts.member(accounts);
        this.outsider = id(rows, this.outsiderName);
        this.outsideAuthor = id(rows, TestAccounts.member(accounts));
        this.key = ProposalRig.uniqueKey("dft");
        this.expect(201, "POST", "/api/v1/projects", this.owner, Map.of("key", this.key, "name", "Drafts",
                "visibility", "public", "numberPrefix", "DF", "numberWidth", 3, "preset", "simple"));
        this.expect(201, "POST", this.path("/members"), this.owner, Map.of("login", memberName, "role", "member"));
        this.expect(201, "POST", this.path("/members"), this.owner, Map.of("login", readerName, "role", "member"));
        this.outsiderBrowser = new ApiClient(port).signIn(this.outsiderName);
        final Reply watched = this.outsiderBrowser.send("PUT", "/api/v1/notifications/subscriptions/" + this.key
                + "/project/0", null, Map.of("level", "all"));
        assertThat(watched.status()).as(watched.body().toString()).isEqualTo(200);
        final int count = 3 + random.nextInt(4);
        for (int number = 1; number <= count; number++) {
            final Kind kind = Kind.values()[random.nextInt(Kind.values().length)];
            this.add(number, kind, random.nextBoolean() ? this.owner : this.member, seed);
        }
        this.add(count + 1, Kind.NEVER, this.outsideAuthor, seed);
        // Made a reader only now, as a reader starts and saves nothing.
        this.expect(200, "PUT", this.path("/members/" + this.reader), this.owner, Map.of("role", "reader"));
    }

    /**
     * Starts one proposal and brings it to its kind.
     *
     * @param number the number it gets
     * @param kind   what becomes of it
     * @param author who writes it
     * @param seed   the seed, for the secret word
     * @throws IOException if a request fails
     */
    private void add(final int number, @NotNull final Kind kind, @NotNull final UUID author, final long seed)
            throws IOException {
        final String secret = kind == Kind.PUBLISHED ? null : "zqhidden" + seed + "n" + number;
        final String started = kind == Kind.NEVER ? "Plan " + secret : "Plan " + number;
        final Reply created = this.expect(201, "POST", this.path("/proposals"), author, Map.of("title", started));
        assertThat(created.body().path("number").asInt(number)).isEqualTo(number);
        if (kind == Kind.NEVER) {
            this.save(author, number, 1, "Plan " + secret, secret);
        } else {
            this.save(author, number, 1, "Plan " + number, "open" + number);
            this.expect(201, "POST", this.path("/proposals/" + number + "/revisions"), author,
                    Map.of("draftVersion", 2, "message", ""));
            if (kind == Kind.CHANGED) {
                final long version = this.expect(200, "GET", this.path("/proposals/" + number + "/draft"), author,
                        null).body().path("draftVersion").asLong();
                this.save(author, number, version, "Plan " + secret, secret);
            }
        }
        this.items.add(new Item(number, kind, secret, author));
    }

    /**
     * Saves the whole draft.
     *
     * @param author  who saves
     * @param number  the proposal's number
     * @param version the save count the draft has
     * @param title   the title
     * @param word    a word every section holds
     * @throws IOException if the request fails
     */
    private void save(@NotNull final UUID author, final int number, final long version, @NotNull final String title,
                      @NotNull final String word) throws IOException {
        this.expect(200, "PUT", this.path("/proposals/" + number + "/draft"), author, Map.of("draftVersion",
                version, "templateVersion", 1, "title", title, "fields", Map.of(), "sections", Map.of("summary",
                        "Summary " + word, "motivation", "Motivation " + word, "design", "Design " + word)));
    }

    /**
     * Returns the client the scene was built with.
     *
     * @return the client
     */
    @NotNull
    public ApiClient api() {
        return this.api;
    }

    /**
     * Returns the project's key.
     *
     * @return the key
     */
    @NotNull
    public String key() {
        return this.key;
    }

    /**
     * Returns the owner.
     *
     * @return the owner's id
     */
    @NotNull
    public UUID owner() {
        return this.owner;
    }

    /**
     * Returns the member.
     *
     * @return the member's id
     */
    @NotNull
    public UUID member() {
        return this.member;
    }

    /**
     * Returns the reader.
     *
     * @return the reader's id
     */
    @NotNull
    public UUID reader() {
        return this.reader;
    }

    /**
     * Returns the outsider.
     *
     * @return the outsider's id
     */
    @NotNull
    public UUID outsider() {
        return this.outsider;
    }

    /**
     * Returns the outsider's username.
     *
     * @return the username
     */
    @NotNull
    public String outsiderName() {
        return this.outsiderName;
    }

    /**
     * Returns the outsider's browser, signed in.
     *
     * @return the browser, for the operations that read the session
     */
    @NotNull
    public ApiClient outsiderBrowser() {
        return this.outsiderBrowser;
    }

    /**
     * Returns the outside author.
     *
     * @return the outside author's id
     */
    @NotNull
    public UUID outsideAuthor() {
        return this.outsideAuthor;
    }

    /**
     * Returns the proposals.
     *
     * @return the proposals, by number
     */
    @NotNull
    @Unmodifiable
    public List<Item> items() {
        return List.copyOf(this.items);
    }

    /**
     * Returns the numbers of the proposals a person reads, by number.
     *
     * @param person the person, or {@code null} for nobody signed in
     * @return the numbers a person sees: every one for the project's people, else the published ones and their own
     */
    @NotNull
    @Unmodifiable
    public List<Integer> seen(@Nullable final UUID person) {
        final boolean named = this.named(person);
        return this.items.stream().filter(item -> named || item.kind() != Kind.NEVER || item.author().equals(person))
                .map(Item::number).toList();
    }

    /**
     * Tells whether the project names a person: the owner, the member and the reader.
     *
     * @param person the person, or {@code null} for nobody signed in
     * @return {@code true} for the project's people, who read every unpublished text
     */
    public boolean named(@Nullable final UUID person) {
        return this.owner.equals(person) || this.member.equals(person) || this.reader.equals(person);
    }

    /**
     * Returns the number no proposal of the project has.
     *
     * @return one above the highest number
     */
    public int missing() {
        return this.items.size() + 1;
    }

    /**
     * Returns a number far beyond the project's proposals, which no other part of an answer holds by chance.
     *
     * @return the number
     */
    public int far() {
        return 97_531;
    }

    /**
     * Rewrites the answer for the far number as it would read for another number: the label with the project's
     * prefix and width, then the bare number.
     *
     * @param answer the answer for {@link #far()}
     * @param number the number it is compared for
     * @return the answer with the far number replaced
     */
    @NotNull
    public String asIf(@NotNull final String answer, final int number) {
        return answer.replace("DF-" + this.far(), "DF-" + String.format("%03d", number))
                .replace(String.valueOf(this.far()), String.valueOf(number));
    }

    /**
     * Returns the secret words a person may not read.
     *
     * @param person the person, or {@code null} for nobody signed in
     * @return the words, by proposal number
     */
    @NotNull
    @Unmodifiable
    public Map<Integer, String> secretsHiddenFrom(@Nullable final UUID person) {
        final boolean named = this.named(person);
        final Map<Integer, String> hidden = new LinkedHashMap<>();
        for (final Item item : this.items) {
            if (item.secret() != null && !named && !item.author().equals(person)) {
                hidden.put(item.number(), item.secret());
            }
        }
        return Map.copyOf(hidden);
    }

    /**
     * Returns a project path.
     *
     * @param rest what follows the project
     * @return the path
     */
    @NotNull
    public String path(@NotNull final String rest) {
        return "/api/v1/projects/" + this.key + rest;
    }

    /**
     * Sends a request and checks its status.
     *
     * @param status the expected status
     * @param method the method
     * @param path   the path
     * @param person who sends it
     * @param body   the body, or {@code null}
     * @return the reply
     * @throws IOException if the request fails
     */
    @NotNull
    public Reply expect(final int status, @NotNull final String method, @NotNull final String path,
                        @Nullable final UUID person, @Nullable final Object body) throws IOException {
        final Reply reply = this.api.send(method, path, person, body);
        assertThat(reply.status()).as(method + " " + path + ": " + reply.body()).isEqualTo(status);
        return reply;
    }

    /**
     * Reads an answer's bytes as text, a zip archive as the text of all its files.
     *
     * @param bytes the answer's body
     * @return the text
     */
    @NotNull
    public static String text(@NotNull final byte[] bytes) {
        if (bytes.length < 2 || bytes[0] != 'P' || bytes[1] != 'K') {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        final StringBuilder text = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                text.append(entry.getName()).append('\n')
                        .append(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).append('\n');
                entry = zip.getNextEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return text.toString();
    }

    /**
     * Drops the asker's own search from a search answer: the words it understood and the query as asked, which echo
     * what the asker sent and are no text of the server.
     *
     * @param body the answer
     * @return the answer without its echo, or as it is if it is no JSON
     */
    @NotNull
    public static String withoutEcho(@NotNull final String body) {
        final JsonNode tree;
        try {
            tree = JSON.readTree(body);
        } catch (final JacksonException exception) {
            return body;
        }
        drop(tree);
        return tree.toString();
    }

    /**
     * Removes the echo fields from a tree.
     *
     * @param node the tree
     */
    private static void drop(@NotNull final JsonNode node) {
        if (node instanceof final ObjectNode object) {
            object.remove(List.of("understood", "query"));
        }
        for (final JsonNode child : node) {
            drop(child);
        }
    }

    /**
     * Returns an account's id.
     *
     * @param rows     finds the account
     * @param username the username
     * @return the id
     */
    @NotNull
    private static UUID id(@NotNull final AccountRows rows, @NotNull final String username) {
        return rows.findByUsername(username).orElseThrow().id();
    }
}
