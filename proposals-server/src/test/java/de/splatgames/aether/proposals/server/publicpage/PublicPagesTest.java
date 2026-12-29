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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.setup.InstanceName;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.TestActors;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * The public pages answer a fetch without scripts with the real content of public projects, written safely, with a
 * link preview, inside the browser application's page; a private project answers exactly like a missing one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PublicPagesTest {

    /**
     * The owner of both projects.
     */
    private static final UUID OWNER = UUID.randomUUID();

    /**
     * A signed-in person who is a member of neither project.
     */
    private static final UUID STRANGER = UUID.randomUUID();

    /**
     * A script tag an attacker writes.
     */
    private static final String SCRIPT = "<script>alert(1)</script>";

    /**
     * An attribute break-out an attacker writes.
     */
    private static final String BREAKOUT = "\"><img src=x onerror=alert(1)>";

    /**
     * The proposal's title, with both attacks in it.
     */
    private static final String TITLE = "Faster saves " + SCRIPT + BREAKOUT;

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * The instance's settings, for the public address set up.
     */
    @Autowired
    private InstanceSettings settings;

    /**
     * The instance's name, which the start page shows.
     */
    @Autowired
    private InstanceName instanceName;

    /**
     * The client for the HTTP interface.
     */
    private ApiClient api;

    /**
     * The key of the public project.
     */
    private String key;

    /**
     * The key of the private project.
     */
    private String hidden;

    /**
     * The number of the public project's topic.
     */
    private int topic;

    /**
     * Creates a public project with a decided, discussed proposal and a topic, and a private project with the same.
     */
    @BeforeEach
    void projects() {
        this.api = new ApiClient(this.port);
        this.key = ProposalRig.uniqueKey("pub");
        this.hidden = ProposalRig.uniqueKey("priv");
        this.project(this.key, "Glass " + SCRIPT, "public");
        this.project(this.hidden, "Secret engine", "private");
        this.proposal(this.key, TITLE, true);
        this.proposal(this.hidden, "Secret plan", true);
        this.proposal(this.key, "Only a draft", false);
        this.expect(201, "POST", "/api/v1/projects/" + this.key + "/proposals/1/decisions", Map.of("from", "review",
                "to", "accepted", "revision", 1, "reason", "Agreed " + SCRIPT + "\nsecond line"));
        final int discussion = this.send("GET", "/api/v1/projects/" + this.key + "/proposals/1/discussion", null)
                .body().path("number").asInt();
        final String posts = "/api/v1/projects/" + this.key + "/discussions/" + discussion + "/posts";
        final Reply first = this.send("POST", posts, Map.of("body", "Looks good. [click](javascript:alert(1)) "
                + BREAKOUT));
        assertThat(first.status()).as(first.body().toString()).isEqualTo(201);
        final Reply doomed = this.send("POST", posts, Map.of("body", "This post is hidden later."));
        this.expect(201, "POST", posts, Map.of("body", "**Bold** answer", "replyTo", first.body().path("seq")
                .asInt()));
        this.expect(201, "POST", posts, Map.of("body", "Too strict?", "concern", true, "quote", Map.of("section",
                "motivation", "revision", 1, "text", "Motivation " + SCRIPT)));
        this.expect(200, "POST", posts + "/" + doomed.body().path("seq").asInt() + "/hide", Map.of("reason", "x"));
        this.topic = this.send("POST", "/api/v1/projects/" + this.key + "/discussions", Map.of("title", "Topic "
                + SCRIPT, "body", "Should saves be *atomic*? " + SCRIPT)).body().path("number").asInt();
        this.expect(201, "POST", "/api/v1/projects/" + this.hidden + "/discussions", Map.of("title", "Secret topic",
                "body", "Secret words"));
    }

    @Test
    @DisplayName("a proposal page carries the title, state, sections, decision and visible posts, all escaped")
    void proposal() throws IOException, InterruptedException {
        final Page page = this.fetch("/p/" + this.key + "/1", null, "en");
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.header("content-type")).isEqualTo("text/html;charset=UTF-8");
        final String content = page.content();
        assertThat(content).contains("<h1 class=\"pp-title\">Faster saves &lt;script&gt;alert(1)&lt;/script&gt;"
                + "&quot;&gt;&lt;img src=x onerror=alert(1)&gt;</h1>");
        assertThat(content).contains("Accepted</span>").contains("pp-state-accepted");
        assertThat(content).contains("<h2 id=\"section-summary\">Summary</h2>").contains("Summary text")
                .contains("<h2 id=\"section-design\">Design</h2>").contains("Design text");
        assertThat(content).contains("Agreed &lt;script&gt;alert(1)&lt;/script&gt;<br>second line");
        assertThat(content).contains("Looks good.").contains("<strong>Bold</strong> answer");
        assertThat(content).doesNotContain("This post is hidden later.");
        assertThat(content).contains("class=\"pp-replies\"");
        assertThat(content).contains("href=\"/p/" + this.key + "/1/history\"");
        assertThat(content).contains("pp-kind-concern").contains(">Concern</span>")
                .contains("<figcaption>Motivation · v1</figcaption><blockquote>Motivation &lt;script&gt;alert(1)"
                        + "&lt;/script&gt;</blockquote>").contains("Too strict?");
        assertNoAttack(page.body());
    }

    @Test
    @DisplayName("the project page lists its published proposals with their state, never an unpublished one")
    void project() throws IOException, InterruptedException {
        final Page page = this.fetch("/p/" + this.key, null, "en");
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.content()).contains("<h1 class=\"pp-title\">Glass &lt;script&gt;alert(1)&lt;/script&gt;</h1>")
                .contains("href=\"/p/" + this.key + "/1\"").doesNotContain("href=\"/p/" + this.key + "/2\"")
                .doesNotContain("Only a draft").doesNotContain("not published yet").contains("Accepted</span>")
                .contains("aria-current=\"page\">Proposals</a>");
        assertThat(page.title())
                .isEqualTo("Proposals · Glass &lt;script&gt;alert(1)&lt;/script&gt; · Aether Proposals");
        assertNoAttack(page.body());
    }

    @Test
    @DisplayName("the history page lists the published versions and links back")
    void history() throws IOException, InterruptedException {
        final Page page = this.fetch("/p/" + this.key + "/1/history", null, "en");
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.content()).contains("<h1 class=\"pp-title\">History of P-001</h1>").contains("Version 1")
                .contains("First version").contains("Back to the proposal");
        final Page draft = this.fetch("/p/" + this.key + "/2/history", null, "en");
        assertThat(draft.status()).as("a proposal never published is missing to the public").isEqualTo(this.fetch(
                "/p/" + this.key + "/99/history", null, "en").status()).isEqualTo(404);
        assertThat(draft.content()).doesNotContain("Only a draft");
        assertNoAttack(page.body());
    }

    @Test
    @DisplayName("the topics page and a topic page show the discussion read-only, escaped")
    void topics() throws IOException, InterruptedException {
        final Page list = this.fetch("/p/" + this.key + "/discussions", null, "en");
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.content()).contains("Topic &lt;script&gt;alert(1)&lt;/script&gt;").contains("Open")
                .contains("1 post").contains("href=\"/p/" + this.key + "/discussions/" + this.topic + "\"")
                .doesNotContain("Secret topic");
        final Page topicPage = this.fetch("/p/" + this.key + "/discussions/" + this.topic, null, "en");
        assertThat(topicPage.status()).isEqualTo(200);
        assertThat(topicPage.content()).contains("<h1 class=\"pp-title\">Topic &lt;script&gt;alert(1)&lt;/script&gt;"
                + "</h1>").contains("<em>atomic</em>");
        assertThat(topicPage.meta("og:description")).isEqualTo("Should saves be atomic? &lt;script&gt;alert(1)"
                + "&lt;/script&gt;");
        assertNoAttack(list.body());
        assertNoAttack(topicPage.body());
    }

    @Test
    @DisplayName("a proposal's own discussion is no topic page")
    void proposalDiscussionIsNoTopic() throws IOException, InterruptedException {
        final int discussion = this.send("GET", "/api/v1/projects/" + this.key + "/proposals/1/discussion", null)
                .body().path("number").asInt();
        final Page page = this.fetch("/p/" + this.key + "/discussions/" + discussion, null, "en");
        assertThat(page.status()).isEqualTo(404);
    }

    @Test
    @DisplayName("the link preview names the page, describes it and points at the public address set up")
    void preview() throws IOException, InterruptedException {
        ApiClient.administrator(this.port);
        final Page page = this.fetch("/p/" + this.key + "/0001", null, "en");
        final String title = "P-001 Faster saves &lt;script&gt;alert(1)&lt;/script&gt;&quot;&gt;&lt;img src=x "
                + "onerror=alert(1)&gt;";
        assertThat(page.title()).isEqualTo(title + " · Glass &lt;script&gt;alert(1)&lt;/script&gt; · Aether "
                + "Proposals");
        assertThat(page.meta("og:title")).isEqualTo(title);
        assertThat(page.meta("twitter:title")).isEqualTo(title);
        assertThat(page.meta("description")).isEqualTo("Summary text");
        assertThat(page.meta("og:description")).isEqualTo("Summary text");
        assertThat(page.meta("og:type")).isEqualTo("article");
        assertThat(page.meta("og:site_name")).isEqualTo("Aether Proposals");
        assertThat(page.meta("og:locale")).isEqualTo("en_US");
        assertThat(page.meta("twitter:card")).isEqualTo("summary");
        final String canonical = this.settings.publicAddress().orElseThrow() + "/p/" + this.key + "/1";
        assertThat(page.meta("og:url")).isEqualTo(canonical);
        assertThat(page.body()).contains("<link rel=\"canonical\" href=\"" + canonical + "\">");
        final Page forged = this.fetch("/p/" + this.key + "/1", null, "en", "X-Forwarded-Host", "evil.example",
                "Forwarded", "host=evil.example");
        assertThat(forged.body()).doesNotContain("evil.example");
    }

    @Test
    @DisplayName("the words follow Accept-Language, German included, English otherwise")
    void language() throws IOException, InterruptedException {
        final Page german = this.fetch("/p/" + this.key + "/1", null, "de-DE,de;q=0.9,en;q=0.5");
        assertThat(german.body()).contains("<html lang=\"de\">").contains("Diskussion");
        assertThat(german.meta("og:locale")).isEqualTo("de_DE");
        final Page french = this.fetch("/p/" + this.key + "/1", null, "fr");
        assertThat(french.body()).contains("<html lang=\"en\">").contains(">Discussion</h2>");
        final Page broken = this.fetch("/p/" + this.key + "/1", null, ";;;q=x");
        assertThat(broken.status()).isEqualTo(200);
        assertThat(broken.body()).contains("<html lang=\"en\">");
    }

    @Test
    @DisplayName("a private project's pages answer exactly like missing ones, for strangers signed in or not")
    void privateIsMissing() throws IOException, InterruptedException {
        final List<String[]> pairs = List.of(
                new String[] {"/p/" + this.hidden, "/p/" + ProposalRig.uniqueKey("none")},
                new String[] {"/p/" + this.hidden + "/1", "/p/" + this.key + "/99"},
                new String[] {"/p/" + this.hidden + "/1/history", "/p/" + this.key + "/99/history"},
                new String[] {"/p/" + this.hidden + "/discussions", "/p/" + ProposalRig.uniqueKey("none")
                        + "/discussions"},
                new String[] {"/p/" + this.hidden + "/discussions/2", "/p/" + this.key + "/discussions/99"});
        for (final UUID person : new UUID[] {null, STRANGER}) {
            for (final String[] pair : pairs) {
                final Page secret = this.fetch(pair[0], person, "en");
                final Page missing = this.fetch(pair[1], person, "en");
                assertThat(secret.status()).as(pair[0]).isEqualTo(404);
                assertThat(secret.body()).as(pair[0]).isEqualTo(missing.body());
                assertThat(secret.comparable()).as(pair[0]).isEqualTo(missing.comparable());
                assertThat(secret.body()).doesNotContain("Secret").doesNotContain(this.hidden);
                assertThat(secret.meta("robots")).isEqualTo("noindex");
                assertThat(secret.content()).contains("This page does not exist, or it is not public.");
            }
        }
    }

    @Test
    @DisplayName("a member of a private project gets the application on the same address, with no page in it")
    void memberGetsTheApplication() throws IOException, InterruptedException {
        final Page page = this.fetch("/p/" + this.hidden + "/1", OWNER, "en");
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body()).contains("<div id=\"root\"></div>").doesNotContain("<noscript>")
                .doesNotContain("Secret");
        assertThat(page.header("cache-control")).contains("no-store");
    }

    @Test
    @DisplayName("every page keeps the application's shell, is never cached and carries the strict policy")
    void shellAndHeaders() throws IOException, InterruptedException {
        for (final String path : new String[] {"/p/" + this.key, "/p/" + this.key + "/1", "/p/" + this.key
                + "/1/history", "/p/" + this.key + "/discussions", "/p/" + this.key + "/discussions/"
                + this.topic, "/p/" + this.hidden + "/1"}) {
            final Page page = this.fetch(path, null, "en");
            assertThat(page.body()).as(path).contains("<div id=\"root\"></div><noscript>");
            assertThat(page.header("cache-control")).as(path).contains("no-store");
            assertThat(page.header("vary")).as(path).containsIgnoringCase("Accept-Language")
                    .containsIgnoringCase("Cookie");
            final String policy = page.header("content-security-policy");
            assertThat(policy).as(path).contains("default-src 'self'").contains("object-src 'none'")
                    .contains("frame-ancestors 'none'").doesNotContain("'unsafe-eval'");
            assertThat(policy.replaceFirst("^.*script-src ([^;]*);.*$", "$1")).doesNotContain("unsafe-inline");
        }
    }

    @Test
    @DisplayName("the start page, the projects and the sign-in read without scripts: the instance, only its public "
            + "projects and a note that signing in needs scripts")
    void entryPages() throws IOException, InterruptedException {
        final String instance = Html.escape(this.instanceName.value().orElse("Aether Proposals"));
        for (final String path : new String[] {"/", "/projects", "/sign-in"}) {
            for (final UUID person : new UUID[] {null, OWNER}) {
                final Page page = this.fetch(path, person, "en");
                assertThat(page.status()).as(path).isEqualTo(200);
                assertThat(page.body()).as(path).contains("<div id=\"root\"></div><noscript>");
                assertThat(page.header("cache-control")).as(path).contains("no-store");
                final String policy = page.header("content-security-policy");
                assertThat(policy).as(path).contains("default-src 'self'").contains("frame-ancestors 'none'");
                assertThat(policy.replaceFirst("^.*script-src ([^;]*);.*$", "$1")).doesNotContain("unsafe-inline");
                assertThat(page.content()).as(path).contains("JavaScript");
                final String listed = this.allListed(page);
                assertThat(listed).as(path).contains("href=\"/p/" + this.key + "\"")
                        .contains("Glass &lt;script&gt;").doesNotContain("Secret engine")
                        .doesNotContain("/p/" + this.hidden + "\"");
                assertNoAttack(listed);
                assertNoAttack(page.body());
            }
        }
        assertThat(this.fetch("/", null, "en").content()).contains("<h1 class=\"pp-title\">" + instance + "</h1>");
        assertThat(this.fetch("/sign-in", null, "en").content()).contains("Signing in needs JavaScript.");
        final Page german = this.fetch("/projects", null, "de");
        assertThat(german.body()).contains("<html lang=\"de\">").contains("Öffentliche Projekte");
        assertThat(this.fetch("/projects?after=" + "x".repeat(500), null, "en").status()).isEqualTo(200);
    }

    @Test
    @DisplayName("the application's own routes and the HTTP interface are not public pages")
    void otherRoutes() throws IOException, InterruptedException {
        final Page settings = this.fetch("/p/" + this.key + "/settings", null, "en");
        final Page inbox = this.fetch("/inbox", null, "en");
        assertThat(settings.status()).isEqualTo(inbox.status());
        assertThat(settings.body()).doesNotContain("<noscript>");
        assertThat(inbox.body()).doesNotContain("<noscript>");
        final Page api = this.fetch("/api/v1/projects/" + this.key, null, "en");
        assertThat(api.header("content-type")).startsWith("application/");
        assertThat(api.body()).doesNotContain("<noscript>");
        final Page older = this.fetch("/p/" + this.key + "?below=x", null, "en");
        assertThat(older.status()).isEqualTo(200);
    }

    /**
     * Reads every project an entry page lists, following its links to more projects.
     *
     * @param first the first page
     * @return the content of all pages
     * @throws IOException          if a request fails
     * @throws InterruptedException if the test is interrupted
     */
    @NotNull
    private String allListed(@NotNull final Page first) throws IOException, InterruptedException {
        final StringBuilder all = new StringBuilder(first.content());
        Page page = first;
        for (int round = 0; round < 50; round++) {
            final Matcher more = Pattern.compile("href=\"(/projects\\?after=[^\"]+)\"").matcher(page.content());
            if (!more.find()) {
                break;
            }
            page = this.fetch(more.group(1).replace("&amp;", "&"), null, "en");
            all.append(page.content());
        }
        return all.toString();
    }

    /**
     * Fails if a page carries any attack unescaped.
     *
     * @param body the page
     */
    private static void assertNoAttack(@NotNull final String body) {
        assertThat(body).doesNotContain("<script>alert").doesNotContain("<img src=x").doesNotContain("onerror=alert"
                .replace("=", "=\"")).doesNotContain("javascript:");
        assertThat(Pattern.compile("<[a-z][a-z0-9]*(?:\\s+[a-z:-]+(?:=\"[^\"]*\")?)*\\s+on[a-z]+\\s*=",
                Pattern.CASE_INSENSITIVE).matcher(body).find())
                .as("an element with an event handler").isFalse();
    }

    /**
     * Creates a project with the simple template.
     *
     * @param key        its key
     * @param name       its name
     * @param visibility {@code public} or {@code private}
     */
    private void project(@NotNull final String key, @NotNull final String name, @NotNull final String visibility) {
        this.expect(201, "POST", "/api/v1/projects", Map.of("key", key, "name", name, "visibility", visibility,
                "numberPrefix", "P", "numberWidth", 3, "preset", "simple"));
    }

    /**
     * Creates a proposal, publishing it and sending it to review if asked.
     *
     * @param key     the project key
     * @param title   its title
     * @param publish whether to publish a first version and start the review
     */
    private void proposal(@NotNull final String key, @NotNull final String title, final boolean publish) {
        final int number = this.send("POST", "/api/v1/projects/" + key + "/proposals", Map.of("title", title)).body()
                .path("proposal").path("number").asInt();
        if (!publish) {
            return;
        }
        final String path = "/api/v1/projects/" + key + "/proposals/" + number;
        this.expect(200, "PUT", path + "/draft", Map.of("draftVersion", 1, "templateVersion", 1, "title", title,
                "fields", Map.of(), "sections", Map.of("summary", "Summary text", "motivation", "Motivation " + SCRIPT,
                        "design", "Design text\n\n<img src=x onerror=alert(1)>\n\n[x](javascript:alert(1))")));
        this.expect(201, "POST", path + "/revisions", Map.of("draftVersion", 2, "message", "First version"));
        this.expect(200, "POST", path + "/state", Map.of("from", "draft", "to", "review"));
    }

    /**
     * Sends a request as the owner and checks its status.
     *
     * @param status the status expected
     * @param method the method
     * @param path   the path
     * @param body   the body
     */
    private void expect(final int status, @NotNull final String method, @NotNull final String path,
                        @Nullable final Object body) {
        final Reply reply = this.send(method, path, body);
        assertThat(reply.status()).as(method + " " + path + ": " + reply.body()).isEqualTo(status);
    }

    /**
     * Sends a request as the owner.
     *
     * @param method the method
     * @param path   the path
     * @param body   the body
     * @return the reply
     */
    @NotNull
    private Reply send(@NotNull final String method, @NotNull final String path, @Nullable final Object body) {
        try {
            return this.api.send(method, path, OWNER, body);
        } catch (final IOException exception) {
            throw new AssertionError(exception);
        }
    }

    /**
     * Fetches a page the way a browser without scripts does.
     *
     * @param path     the path
     * @param person   the signed-in person, or {@code null} for nobody
     * @param language the {@code Accept-Language} header
     * @param extra    further header names and values
     * @return the page
     * @throws IOException          if the request fails
     * @throws InterruptedException if the test is interrupted
     */
    @NotNull
    private Page fetch(@NotNull final String path, @Nullable final UUID person, @NotNull final String language,
                       @NotNull final String... extra) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(ApiClient.origin(this.port) + path))
                .timeout(Duration.ofSeconds(30)).header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", language).GET();
        if (person != null) {
            request.header(TestActors.PERSON, person.toString());
        }
        for (int index = 0; index + 1 < extra.length; index += 2) {
            request.header(extra[index], extra[index + 1]);
        }
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            final HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            final Map<String, String> headers = new TreeMap<>();
            response.headers().map().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT),
                    String.join(", ", values)));
            return new Page(response.statusCode(), headers, response.body());
        }
    }

    /**
     * A fetched page.
     *
     * @param status  the status
     * @param headers the headers, by lowercase name
     * @param body    the document
     */
    private record Page(int status, @NotNull Map<String, String> headers, @NotNull String body) {

        /**
         * Returns a header.
         *
         * @param name its lowercase name
         * @return its value, empty if absent
         */
        @NotNull
        String header(@NotNull final String name) {
            return this.headers.getOrDefault(name, "");
        }

        /**
         * Returns the headers that must not tell two answers apart: all but the date and the cookie values.
         *
         * @return the headers
         */
        @NotNull
        Map<String, String> comparable() {
            final Map<String, String> kept = new TreeMap<>(this.headers);
            kept.remove("date");
            kept.computeIfPresent("set-cookie", (name, value) -> value.replaceAll("=[^;,]*", "="));
            return kept;
        }

        /**
         * Returns the written page inside the {@code noscript} element.
         *
         * @return the content, empty if there is none
         */
        @NotNull
        String content() {
            final int start = this.body.indexOf("<noscript>");
            final int end = this.body.lastIndexOf("</noscript>");
            return start < 0 || end < start ? "" : this.body.substring(start, end);
        }

        /**
         * Returns the document title.
         *
         * @return the text between the title tags
         */
        @NotNull
        String title() {
            final Matcher matcher = Pattern.compile("<title>(.*?)</title>").matcher(this.body);
            return matcher.find() ? matcher.group(1) : "";
        }

        /**
         * Returns a meta element's content.
         *
         * @param name its {@code name} or {@code property}
         * @return its content, empty if absent
         */
        @NotNull
        String meta(@NotNull final String name) {
            final Matcher matcher = Pattern.compile("<meta (?:name|property)=\"" + Pattern.quote(name)
                    + "\" content=\"([^\"]*)\">").matcher(this.body);
            return matcher.find() ? matcher.group(1) : "";
        }
    }
}
