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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.notification.delivery.NotificationWorker;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import tools.jackson.databind.JsonNode;

/**
 * The Atom feeds: their structure after RFC 4287, the entity tags, and the personal feed key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class FeedApiTest {

    /**
     * The Atom namespace.
     */
    private static final String ATOM = "http://www.w3.org/2005/Atom";

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * The account rows.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * The notification worker, drained after every change.
     */
    @Autowired
    private NotificationWorker worker;

    /**
     * The server's clock, moved forward to make a sign-in old.
     */
    @Autowired
    private MutableClock clock;

    /**
     * The instance settings, whose public address one test takes away for a while.
     */
    @Autowired
    private InstanceSettings settings;

    /**
     * The rig.
     */
    private NotificationRig rig;

    /**
     * Creates the rig.
     */
    @BeforeEach
    void rig() {
        this.rig = new NotificationRig(this.port, this.accounts, this.rows, this.database, this.worker);
    }

    /**
     * Publishes the first version of a proposal as it stands, which makes it public.
     *
     * @param project the project key
     * @param number  the proposal's number
     * @param owner   its author
     * @throws IOException if the request fails
     */
    private void publish(@NotNull final String project, final int number, @NotNull final UUID owner)
            throws IOException {
        this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/proposals/" + number + "/revisions", owner,
                Map.of("draftVersion", 1, "message", ""));
    }

    @Test
    @DisplayName("a public project's and a public proposal's feeds are valid Atom 1.0 with stable ids")
    void publicFeeds() throws Exception {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/proposals", owner, Map.of("title",
                "Typed <attributes> & more"));
        final Document unpublished = atom(this.rig.raw("GET", "/api/v1/projects/" + project + "/feed.atom").body());
        assertThat(children(unpublished.getDocumentElement(), "entry")).as("nothing is published yet").isEmpty();
        assertThat(this.rig.raw("GET", "/api/v1/projects/" + project + "/proposals/1/feed.atom").statusCode())
                .as("a proposal never published is missing to the public").isEqualTo(404);
        publish(project, 1, owner);
        final HttpResponse<byte[]> first = this.rig.raw("GET", "/api/v1/projects/" + project + "/feed.atom");
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/atom+xml");
        final Document feed = atom(first.body());
        final List<Element> entries = children(feed.getDocumentElement(), "entry");
        assertThat(entries).hasSize(1);
        assertThat(text(entries.get(0), "title")).endsWith("Typed <attributes> & more");
        final Document again = atom(this.rig.raw("GET", "/api/v1/projects/" + project + "/feed.atom").body());
        assertThat(text(children(again.getDocumentElement(), "entry").get(0), "id"))
                .as("ids stay the same between reads").isEqualTo(text(entries.get(0), "id"));

        final HttpResponse<byte[]> proposal = this.rig.raw("GET", "/api/v1/projects/" + project
                + "/proposals/1/feed.atom");
        assertThat(proposal.statusCode()).isEqualTo(200);
        atom(proposal.body());
        assertThat(this.rig.raw("GET", "/api/v1/projects/" + project + "/proposals/99/feed.atom").statusCode())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("without a public address the links are paths alone, never built from the request's Host header")
    void withoutPublicAddress() throws Exception {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/proposals", owner, Map.of("title", "Paths"));
        publish(project, 1, owner);
        final String address = this.settings.publicAddress().orElseThrow().toString();
        this.settings.set(InstanceSettings.PUBLIC_ADDRESS, "", null);
        try {
            final Document feed = atom(this.rig.raw("GET", "/api/v1/projects/" + project + "/feed.atom").body(), false);
            assertThat(children(feed.getDocumentElement(), "entry")).hasSize(1);
            final JsonNode made = this.rig.expect(201, "POST", "/api/v1/notifications/feed-key", owner, null);
            assertThat(made.path("projects").asString()).startsWith("/api/v1/feeds/")
                    .endsWith("/projects/{project}.atom");
            assertThat(made.path("proposals").asString()).startsWith("/api/v1/feeds/");
        } finally {
            this.settings.set(InstanceSettings.PUBLIC_ADDRESS, address, null);
        }
    }

    @Test
    @DisplayName("a reader that sends the entity tag back gets 304 until the feed changes")
    void entityTags() throws IOException {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final String path = "/api/v1/projects/" + project + "/feed.atom";
        final HttpResponse<byte[]> first = this.rig.raw("GET", path);
        final String tag = first.headers().firstValue("ETag").orElseThrow();
        assertThat(this.rig.raw("GET", path, "If-None-Match", tag).statusCode()).isEqualTo(304);
        assertThat(this.rig.raw("GET", path, "If-None-Match", "W/" + tag).statusCode()).isEqualTo(304);
        assertThat(this.rig.raw("GET", path, "If-None-Match", "\"other\"").statusCode()).isEqualTo(200);
        this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/proposals", owner, Map.of("title", "News"));
        assertThat(this.rig.raw("GET", path, "If-None-Match", tag).statusCode())
                .as("a draft nobody outside the project sees leaves the public feed unchanged").isEqualTo(304);
        publish(project, 1, owner);
        final HttpResponse<byte[]> changed = this.rig.raw("GET", path, "If-None-Match", tag);
        assertThat(changed.statusCode()).isEqualTo(200);
        assertThat(changed.headers().firstValue("ETag").orElseThrow()).isNotEqualTo(tag);
    }

    @Test
    @DisplayName("a private project has no public feed; the feed key opens it until revoked, replaced or access ends")
    void feedKey() throws Exception {
        final UUID owner = this.rig.person();
        final UUID decider = this.rig.person();
        final String project = this.rig.project(owner, "private");
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders",
                List.of(decider)));
        this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/proposals", owner, Map.of("title", "Secret"));
        assertThat(this.rig.raw("GET", "/api/v1/projects/" + project + "/feed.atom").statusCode()).isEqualTo(404);
        assertThat(this.rig.raw("GET", "/api/v1/projects/" + project + "/proposals/1/feed.atom").statusCode())
                .isEqualTo(404);

        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/feed-key", decider, null).path("active")
                .asBoolean()).isFalse();
        final String key = this.rig.expect(201, "POST", "/api/v1/notifications/feed-key", decider, null).path("key")
                .asString();
        final String keyed = "/api/v1/feeds/" + key + "/projects/" + project + ".atom";
        final HttpResponse<byte[]> open = this.rig.raw("GET", keyed);
        assertThat(open.statusCode()).isEqualTo(200);
        assertThat(children(atom(open.body()).getDocumentElement(), "entry")).hasSize(1);
        assertThat(this.rig.raw("GET", "/api/v1/feeds/" + key + "/projects/" + project + "/proposals/1.atom")
                .statusCode()).isEqualTo(200);
        assertThat(this.rig.raw("GET", "/api/v1/feeds/x" + key + "/projects/" + project + ".atom").statusCode())
                .isEqualTo(404);

        final String replaced = this.rig.expect(201, "POST", "/api/v1/notifications/feed-key", decider, null)
                .path("key").asString();
        assertThat(this.rig.raw("GET", keyed).statusCode()).as("the replaced key").isEqualTo(404);
        final String current = "/api/v1/feeds/" + replaced + "/projects/" + project + ".atom";
        assertThat(this.rig.raw("GET", current).statusCode()).isEqualTo(200);

        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders", List.of()));
        assertThat(this.rig.raw("GET", current).statusCode()).as("access ended").isEqualTo(404);
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner, Map.of("deciders",
                List.of(decider)));
        assertThat(this.rig.raw("GET", current).statusCode()).isEqualTo(200);
        this.rig.expect(204, "DELETE", "/api/v1/notifications/feed-key", decider, null);
        assertThat(this.rig.raw("GET", current).statusCode()).as("the revoked key").isEqualTo(404);
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/feed-key", decider, null).path("active")
                .asBoolean()).isFalse();
    }

    @Test
    @DisplayName("a feed key also works as the HTTP Basic password; without a known key the reader is asked for one")
    void basicPassword() throws Exception {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "private");
        this.rig.expect(201, "POST", "/api/v1/projects/" + project + "/proposals", owner, Map.of("title", "Secret"));
        final String key = this.rig.expect(201, "POST", "/api/v1/notifications/feed-key", owner, null).path("key")
                .asString();
        final String path = "/api/v1/feeds/projects/" + project + ".atom";

        final HttpResponse<byte[]> asked = this.rig.raw("GET", path);
        assertThat(asked.statusCode()).isEqualTo(401);
        assertThat(asked.headers().firstValue("WWW-Authenticate").orElseThrow()).startsWith("Basic ");
        assertThat(this.rig.raw("GET", path, "Authorization", basic("reader", "x" + key)).statusCode())
                .isEqualTo(401);
        assertThat(this.rig.raw("GET", path, "Authorization", "Basic not-base64!").statusCode()).isEqualTo(401);
        assertThat(this.rig.raw("GET", path, "Authorization", "Bearer " + key).statusCode()).isEqualTo(401);

        final HttpResponse<byte[]> open = this.rig.raw("GET", path, "Authorization", basic("anyone", key));
        assertThat(open.statusCode()).isEqualTo(200);
        assertThat(children(atom(open.body()).getDocumentElement(), "entry")).hasSize(1);
        assertThat(this.rig.raw("GET", "/api/v1/feeds/projects/" + project + "/proposals/1.atom", "Authorization",
                basic("", key)).statusCode()).isEqualTo(200);
        assertThat(this.rig.raw("GET", "/api/v1/feeds/projects/nothing-here.atom", "Authorization", basic("", key))
                .statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("making a feed key needs a recent sign-in")
    void feedKeyNeedsRecentSignIn() throws IOException {
        final UUID person = this.rig.person();
        this.rig.expect(200, "GET", "/api/v1/notifications/feed-key", person, null);
        this.clock.advance(BrowserSession.RECENT.plus(Duration.ofMinutes(1)));
        final Reply stale = this.rig.send("POST", "/api/v1/notifications/feed-key", person, null);
        assertThat(stale.status()).isEqualTo(403);
        assertThat(stale.problem()).isEqualTo("confirmation-required");
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/feed-key", person, null).path("active")
                .asBoolean()).isFalse();
    }

    @Test
    @DisplayName("control characters in titles still give a well-formed feed, and a hidden decision keeps no text")
    void unusualText() throws Exception {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int number = this.rig.review(project, owner, "Plain");
        this.rig.accept(project, number, owner, "Secret reasoning that a moderator hid.");
        this.database.sql("UPDATE proposal SET title = 'Bell' || chr(7) || ' and escape' || chr(27) || ' end' "
                + "WHERE number = ? AND project_id = (SELECT id FROM project WHERE key = ?)")
                .params(List.of(number, project)).update();
        this.database.sql("UPDATE post SET hidden_at = now(), hidden_by = ?, hidden_reason = 'Leaked.' "
                + "WHERE kind = 'decision' AND discussion_id IN (SELECT d.id FROM discussion d JOIN project p "
                + "ON p.id = d.project_id WHERE p.key = ?)").params(List.of(owner, project)).update();

        for (final String path : List.of("/api/v1/projects/" + project + "/feed.atom",
                "/api/v1/projects/" + project + "/proposals/" + number + "/feed.atom")) {
            final HttpResponse<byte[]> feed = this.rig.raw("GET", path);
            assertThat(feed.statusCode()).isEqualTo(200);
            final Document document = atom(feed.body());
            final String all = document.getDocumentElement().getTextContent();
            assertThat(all).as(path).contains("Bell and escape end").doesNotContain("Secret reasoning");
        }
    }

    @Test
    @DisplayName("every entry names who did it, every later version is an entry, and every title reads label: step")
    void authorsAndVersions() throws Exception {
        final UUID owner = this.rig.person();
        final UUID decider = this.rig.person();
        this.database.sql("UPDATE account SET display_name = 'Dana Weber' WHERE id = ?").params(owner).update();
        this.database.sql("UPDATE account SET display_name = 'Olaf Krüger' WHERE id = ?").params(decider).update();
        final String project = this.rig.project(owner, "public");
        this.rig.expect(200, "PUT", "/api/v1/projects/" + project + "/deciders", owner,
                Map.of("deciders", List.of(owner, decider)));
        final int number = this.rig.review(project, owner, "Smooth pans");
        final String base = "/api/v1/projects/" + project + "/proposals/" + number;
        this.rig.expect(200, "PUT", base + "/draft", owner, Map.of("draftVersion", 2, "templateVersion", 1,
                "title", "Smooth pans", "fields", Map.of(), "sections", Map.of("summary", "About smooth pans.",
                        "motivation", "Because slow pans stutter.", "design", "Like this.")));
        this.rig.expect(201, "POST", base + "/revisions", owner, Map.of("draftVersion", 3, "message",
                "Smoothing for slow pans"));
        this.rig.expect(201, "POST", base + "/decisions", decider, Map.of("from", "review", "to", "accepted",
                "revision", 2, "reason", "The benchmark shows a clear win."));

        final String label = "N-" + String.format(Locale.ROOT, "%03d", number);
        final Document feed = atom(this.rig.raw("GET", base + "/feed.atom").body());
        final Map<String, String> told = new LinkedHashMap<>();
        for (final Element entry : children(feed.getDocumentElement(), "entry")) {
            told.put(text(entry, "title"), text(children(entry, "author").getFirst(), "name"));
        }
        assertThat(told).containsEntry(label + ": Version 2 · Smoothing for slow pans", "Dana Weber")
                .containsEntry(label + ": Review → Accepted (decision)", "Olaf Krüger")
                .containsEntry(label + ": Draft → Review", "Dana Weber")
                .containsEntry(label + ": created in Draft", "Dana Weber");
        assertThat(told.keySet()).as("the first version is the proposal's creation, not news of its own")
                .noneMatch(title -> title.contains("Version 1"));

        final Document all = atom(this.rig.raw("GET", "/api/v1/projects/" + project + "/feed.atom").body());
        final Map<String, String> projectTold = new LinkedHashMap<>();
        for (final Element entry : children(all.getDocumentElement(), "entry")) {
            projectTold.put(text(entry, "title"), text(children(entry, "author").getFirst(), "name"));
        }
        assertThat(projectTold).containsEntry(label + " Smooth pans", "Dana Weber")
                .containsEntry(label + " Smooth pans: Review → Accepted (decision)", "Olaf Krüger");
    }

    @Test
    @DisplayName("a decision appears once in a proposal's feed, and every step names its states as the template does")
    void decisionOnce() throws Exception {
        final UUID owner = this.rig.person();
        final String project = this.rig.project(owner, "public");
        final int number = this.rig.review(project, owner, "Smooth pans");
        this.rig.accept(project, number, owner, "The benchmark shows a clear win.");

        final Document feed = atom(this.rig.raw("GET", "/api/v1/projects/" + project + "/proposals/" + number
                + "/feed.atom").body());
        final List<Element> entries = children(feed.getDocumentElement(), "entry");
        final List<String> titles = entries.stream().map(entry -> text(entry, "title")).toList();
        assertThat(entries.stream().filter(entry -> entry.getTextContent().contains("clear win")))
                .as("the decision is one entry, not also its move: %s", titles).hasSize(1);
        final String label = "N-" + String.format(Locale.ROOT, "%03d", number);
        assertThat(titles).filteredOn(title -> title.endsWith("(decision)")).singleElement()
                .isEqualTo(label + ": Review → Accepted (decision)");
        assertThat(titles).anySatisfy(title -> assertThat(title).isEqualTo(label + ": Draft → Review"))
                .anySatisfy(title -> assertThat(title).endsWith(": created in Draft"))
                .noneSatisfy(title -> assertThat(title).containsAnyOf("review to accepted", "draft to review",
                        "accepted", " to review"));

        final Document all = atom(this.rig.raw("GET", "/api/v1/projects/" + project + "/feed.atom").body());
        assertThat(children(all.getDocumentElement(), "entry")).extracting(entry -> text(entry, "title"))
                .filteredOn(title -> title.endsWith("(decision)")).singleElement()
                .isEqualTo(label + " Smooth pans: Review → Accepted (decision)");
        assertThat(children(all.getDocumentElement(), "entry")).filteredOn(entry -> text(entry, "id")
                .startsWith("urn:aether-proposals:proposal:")).singleElement()
                .satisfies(entry -> assertThat(text(entry, "content")).isEqualTo("State: Accepted"));
    }

    /**
     * Makes an HTTP Basic header value.
     *
     * @param user     the user name
     * @param password the password
     * @return the value
     */
    @NotNull
    private static String basic(@NotNull final String user, @NotNull final String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password)
                .getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Parses a feed of an instance with a public address and checks the structure RFC 4287 requires of the feed and of
     * every entry, with absolute links.
     *
     * @param bytes the feed
     * @return the document
     * @throws ParserConfigurationException if the parser cannot be made
     * @throws SAXException                 if the feed is no well-formed XML
     * @throws IOException                  if reading fails
     */
    @NotNull
    private static Document atom(@NotNull final byte[] bytes)
            throws ParserConfigurationException, SAXException, IOException {
        return atom(bytes, true);
    }

    /**
     * Parses a feed and checks the structure RFC 4287 requires of the feed and of every entry.
     *
     * @param bytes    the feed
     * @param absolute {@code true} if every link must be absolute, {@code false} if every link must be a path alone
     * @return the document
     * @throws ParserConfigurationException if the parser cannot be made
     * @throws SAXException                 if the feed is no well-formed XML
     * @throws IOException                  if reading fails
     */
    @NotNull
    private static Document atom(@NotNull final byte[] bytes, final boolean absolute)
            throws ParserConfigurationException, SAXException, IOException {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        final DocumentBuilder builder = factory.newDocumentBuilder();
        final Document document = builder.parse(new ByteArrayInputStream(bytes));
        final Element feed = document.getDocumentElement();
        assertThat(feed.getNamespaceURI()).isEqualTo(ATOM);
        assertThat(feed.getLocalName()).isEqualTo("feed");
        assertThat(children(feed, "id")).hasSize(1);
        assertThat(children(feed, "title")).hasSize(1);
        assertThat(children(feed, "updated")).hasSize(1);
        assertThat(children(feed, "author")).as("a feed without an author in every entry needs one").hasSize(1);
        assertThat(text(children(feed, "author").getFirst(), "name")).as("an author has a name").isNotBlank();
        assertThat(text(feed, "title")).isNotBlank();
        assertThat(URI.create(text(feed, "id")).isAbsolute()).as("the feed id is an absolute IRI").isTrue();
        final OffsetDateTime feedUpdated = OffsetDateTime.parse(text(feed, "updated"));
        assertThat(links(feed)).contains("self", "alternate");
        checkLinks(feed, absolute);
        assertThat(children(feed, "link")).filteredOn(link -> "self".equals(link.getAttribute("rel"))).singleElement()
                .satisfies(link -> assertThat(link.getAttribute("type")).isEqualTo("application/atom+xml"));
        final Set<String> ids = new HashSet<>();
        for (final Element entry : children(feed, "entry")) {
            assertThat(children(entry, "id")).hasSize(1);
            assertThat(children(entry, "title")).hasSize(1);
            assertThat(text(entry, "title")).isNotBlank();
            assertThat(children(entry, "updated")).hasSize(1);
            assertThat(children(entry, "published")).hasSizeLessThanOrEqualTo(1);
            assertThat(children(entry, "content")).hasSizeLessThanOrEqualTo(1);
            assertThat(children(entry, "author")).hasSizeLessThanOrEqualTo(1);
            for (final Element author : children(entry, "author")) {
                assertThat(text(author, "name")).as("an entry's author has a name").isNotBlank();
            }
            final OffsetDateTime updated = OffsetDateTime.parse(text(entry, "updated"));
            assertThat(updated).as("no entry is newer than its feed").isBeforeOrEqualTo(feedUpdated);
            if (!children(entry, "published").isEmpty()) {
                assertThat(OffsetDateTime.parse(text(entry, "published"))).isBeforeOrEqualTo(updated);
            }
            assertThat(links(entry)).contains("alternate");
            checkLinks(entry, absolute);
            assertThat(ids.add(text(entry, "id"))).as("ids are unique").isTrue();
            assertThat(text(entry, "id")).startsWith("urn:");
            assertThat(URI.create(text(entry, "id")).isAbsolute()).isTrue();
            for (final Element content : children(entry, "content")) {
                assertThat(content.getAttribute("type")).isEqualTo("text");
                assertThat(content.getElementsByTagName("*").getLength())
                        .as("text content is escaped, never markup").isZero();
            }
        }
        return document;
    }

    /**
     * Checks the links of a feed or an entry: every one has an absolute address, or is a path alone, and no two
     * alternates share a media type.
     *
     * @param parent   the feed or the entry
     * @param absolute {@code true} if every link must be absolute, {@code false} if every link must be a path alone
     */
    private static void checkLinks(@NotNull final Element parent, final boolean absolute) {
        final Set<String> alternates = new HashSet<>();
        for (final Element link : children(parent, "link")) {
            final String href = link.getAttribute("href");
            assertThat(URI.create(href).isAbsolute()).as("link %s", href).isEqualTo(absolute);
            if (!absolute) {
                assertThat(href).as("link %s", href).startsWith("/").doesNotStartWith("//");
            }
            if (!link.hasAttribute("rel") || "alternate".equals(link.getAttribute("rel"))) {
                assertThat(alternates.add(link.getAttribute("type") + "|" + link.getAttribute("hreflang")))
                        .as("one alternate per media type").isTrue();
            }
        }
    }

    /**
     * Returns the Atom child elements of an element with a name.
     *
     * @param parent the element
     * @param name   the local name
     * @return the children
     */
    @NotNull
    private static List<Element> children(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> found = new ArrayList<>();
        final NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Node node = nodes.item(index);
            if (node instanceof Element element && ATOM.equals(element.getNamespaceURI())
                    && name.equals(element.getLocalName())) {
                found.add(element);
            }
        }
        return found;
    }

    /**
     * Returns the text of an element's only Atom child with a name.
     *
     * @param parent the element
     * @param name   the local name
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Element parent, @NotNull final String name) {
        return children(parent, name).getFirst().getTextContent();
    }

    /**
     * Returns the relations of an element's links; a link without {@code rel} counts as {@code alternate}.
     *
     * @param parent the element
     * @return the relations
     */
    @NotNull
    private static List<String> links(@NotNull final Element parent) {
        return children(parent, "link").stream().map(link -> link.hasAttribute("rel") ? link.getAttribute("rel")
                : "alternate").toList();
    }
}
