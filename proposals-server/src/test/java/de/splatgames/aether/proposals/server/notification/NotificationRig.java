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

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.notification.delivery.NotificationWorker;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * What the notification tests share: people with accounts, projects, topics and posts made through the API, and raw
 * requests for the endpoints that answer with something other than JSON.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NotificationRig {

    /**
     * The browser without a session.
     */
    @NotNull
    private final ApiClient anonymous;

    /**
     * The signed-in browser of each person.
     */
    @NotNull
    private final Map<UUID, ApiClient> browsers = new ConcurrentHashMap<>();

    /**
     * The server's port.
     */
    private final int port;

    /**
     * The client for raw requests.
     */
    @NotNull
    private final HttpClient http = HttpClient.newHttpClient();

    /**
     * The server's address.
     */
    @NotNull
    private final String origin;

    /**
     * The accounts, to make people.
     */
    @NotNull
    private final Accounts accounts;

    /**
     * The account rows, to find a new person's id.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * The database.
     */
    @NotNull
    final JdbcClient database;

    /**
     * The notification worker, drained after every change so the tests see its notifications at once.
     */
    @NotNull
    final NotificationWorker worker;

    /**
     * Creates the rig, running the instance's setup first if no test ran it yet: the setup sets the public address
     * the mails link to, and it must come before the first account.
     *
     * @param port     the server's port
     * @param accounts the accounts
     * @param rows     the account rows
     * @param database the database
     * @param worker   the notification worker
     */
    NotificationRig(final int port, @NotNull final Accounts accounts, @NotNull final AccountRows rows,
                    @NotNull final JdbcClient database, @NotNull final NotificationWorker worker) {
        this.worker = worker;
        ApiClient.administrator(port);
        this.port = port;
        this.anonymous = new ApiClient(port);
        this.origin = ApiClient.origin(port);
        this.accounts = accounts;
        this.rows = rows;
        this.database = database;
    }

    /**
     * Makes a person with an account and an e-mail address.
     *
     * @return the person's id
     */
    @NotNull
    UUID person() {
        return this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow().id();
    }

    /**
     * Returns a person's user name.
     *
     * @param person the person
     * @return the user name
     */
    @NotNull
    String username(@NotNull final UUID person) {
        return this.rows.findById(person).orElseThrow().username();
    }

    /**
     * Returns a person's e-mail address.
     *
     * @param person the person
     * @return the address
     */
    @NotNull
    String email(@NotNull final UUID person) {
        return Objects.requireNonNull(this.rows.findById(person).orElseThrow().email());
    }

    /**
     * Creates a project with the simple preset.
     *
     * @param owner      the owner
     * @param visibility {@code public} or {@code private}
     * @return the project key
     * @throws IOException if the request fails
     */
    @NotNull
    String project(@NotNull final UUID owner, @NotNull final String visibility) throws IOException {
        final String key = ProposalRig.uniqueKey("note");
        this.expect(201, "POST", "/api/v1/projects", owner, Map.of("key", key, "name", "Notes " + key, "visibility",
                visibility, "numberPrefix", "N", "numberWidth", 3, "preset", "simple"));
        return key;
    }

    /**
     * Opens a topic.
     *
     * @param project the project key
     * @param author  who opens it
     * @param title   the title
     * @return the topic's discussion number
     * @throws IOException if the request fails
     */
    int topic(@NotNull final String project, @NotNull final UUID author, @NotNull final String title)
            throws IOException {
        return this.expect(201, "POST", "/api/v1/projects/" + project + "/discussions", author, Map.of("title", title,
                "body", "Opening " + title + ".")).path("number").asInt();
    }

    /**
     * Opens a topic without waiting for the notification worker, for tests that stop it.
     *
     * @param project the project key
     * @param author  who opens it
     * @param title   the title
     * @return the topic's discussion number
     * @throws IOException if the request fails
     */
    int topicQuietly(@NotNull final String project, @NotNull final UUID author, @NotNull final String title)
            throws IOException {
        final ApiClient browser = this.browsers.computeIfAbsent(author,
                someone -> new ApiClient(this.port).signIn(this.username(someone)));
        final Reply reply = browser.send("POST", "/api/v1/projects/" + project + "/discussions", null, Map.of("title",
                title, "body", "Opening " + title + "."));
        if (reply.status() != 201) {
            throw new AssertionError("opening a topic answered " + reply.status() + ": " + reply.body());
        }
        return reply.body().path("number").asInt();
    }

    /**
     * Writes a reply to a post in a discussion.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param author     who writes
     * @param replyTo    the number of the post answered
     * @param body       the text
     * @return the reply's number
     * @throws IOException if the request fails
     */
    int reply(@NotNull final String project, final int discussion, @NotNull final UUID author, final int replyTo,
              @NotNull final String body) throws IOException {
        return this.expect(201, "POST", "/api/v1/projects/" + project + "/discussions/" + discussion + "/posts", author,
                Map.of("body", body, "replyTo", replyTo)).path("seq").asInt();
    }

    /**
     * Writes a post in a discussion without waiting for the notification worker, as a browser does.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param author     who writes
     * @param body       the text
     * @return the post's number
     * @throws IOException if the request fails
     */
    int postQuietly(@NotNull final String project, final int discussion, @NotNull final UUID author,
                    @NotNull final String body) throws IOException {
        final ApiClient browser = this.browsers.computeIfAbsent(author,
                someone -> new ApiClient(this.port).signIn(this.username(someone)));
        final Reply reply = browser.send("POST",
                "/api/v1/projects/" + project + "/discussions/" + discussion + "/posts",
                null, Map.of("body", body));
        if (reply.status() != 201) {
            throw new AssertionError("writing a post answered " + reply.status() + ": " + reply.body());
        }
        return reply.body().path("seq").asInt();
    }

    /**
     * Writes a post in a discussion.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param author     who writes
     * @param body       the text
     * @return the post's number
     * @throws IOException if the request fails
     */
    int post(@NotNull final String project, final int discussion, @NotNull final UUID author,
             @NotNull final String body) throws IOException {
        return this.expect(201, "POST", "/api/v1/projects/" + project + "/discussions/" + discussion + "/posts", author,
                Map.of("body", body)).path("seq").asInt();
    }

    /**
     * Writes a proposal and puts it into review, with its first version.
     *
     * @param project the project key
     * @param owner   who writes it, a decider of the project
     * @param title   the title
     * @return the proposal's number
     * @throws IOException if a request fails
     */
    int review(@NotNull final String project, @NotNull final UUID owner, @NotNull final String title)
            throws IOException {
        final String base = "/api/v1/projects/" + project + "/proposals";
        final int number = this.expect(201, "POST", base, owner, Map.of("title", title)).path("proposal")
                .path("number").asInt();
        this.expect(200, "PUT", base + "/" + number + "/draft", owner, Map.of("draftVersion", 1, "templateVersion", 1,
                "title", title, "fields", Map.of(), "sections", Map.of("summary", "About " + title + ".",
                        "motivation", "Because.", "design", "Like this.")));
        this.expect(201, "POST", base + "/" + number + "/revisions", owner, Map.of("draftVersion", 2, "message",
                ""));
        this.expect(200, "POST", base + "/" + number + "/state", owner, Map.of("from", "draft", "to", "review"));
        return number;
    }

    /**
     * Accepts a proposal in review.
     *
     * @param project the project key
     * @param number  the proposal's number
     * @param decider who decides
     * @param reason  the reason, the text of the decision post
     * @throws IOException if the request fails
     */
    void accept(@NotNull final String project, final int number, @NotNull final UUID decider,
                @NotNull final String reason) throws IOException {
        this.expect(201, "POST", "/api/v1/projects/" + project + "/proposals/" + number + "/decisions", decider,
                Map.of("from", "review", "to", "accepted", "revision", 1, "reason", reason));
    }

    /**
     * Sets how a person watches something.
     *
     * @param person  the person
     * @param project the project key
     * @param target  {@code project}, {@code proposal} or {@code discussion}
     * @param number  the number, 0 for the project
     * @param level   {@code all}, {@code important} or {@code none}
     * @throws IOException if the request fails
     */
    void watch(@NotNull final UUID person, @NotNull final String project, @NotNull final String target,
               final int number, @NotNull final String level) throws IOException {
        this.expect(200, "PUT", "/api/v1/notifications/subscriptions/" + project + "/" + target + "/" + number, person,
                Map.of("level", level));
    }

    /**
     * Lists a person's inbox, all of it in one page.
     *
     * @param person the person
     * @return the entries
     * @throws IOException if the request fails
     */
    @NotNull
    JsonNode inbox(@NotNull final UUID person) throws IOException {
        return this.expect(200, "GET", "/api/v1/notifications/inbox?limit=100", person, null).path("items");
    }

    /**
     * Returns a person's unread count.
     *
     * @param person the person
     * @return the count
     * @throws IOException if the request fails
     */
    int unread(@NotNull final UUID person) throws IOException {
        return this.expect(200, "GET", "/api/v1/notifications/inbox/unread-count", person, null).path("unread").asInt();
    }

    /**
     * Counts the notification mails waiting for an address with a template.
     *
     * @param address  the address
     * @param template the template
     * @return the count
     */
    int mails(@NotNull final String address, @NotNull final String template) {
        return this.database.sql("SELECT count(*) FROM mail_outbox WHERE recipient = ? AND template = ?")
                .params(List.of(address, template)).query(Integer.class).single();
    }

    /**
     * Sends a request from a person's signed-in browser, or without a session.
     *
     * @param method the method
     * @param path   the path
     * @param person who sends it, or {@code null} for nobody signed in
     * @param body   the body, or {@code null}
     * @return the answer
     * @throws IOException if the request fails
     */
    @NotNull
    Reply send(@NotNull final String method, @NotNull final String path, @Nullable final UUID person,
               @Nullable final Object body) throws IOException {
        final ApiClient browser = person == null ? this.anonymous : this.browsers.computeIfAbsent(person,
                someone -> new ApiClient(this.port).signIn(this.username(someone)));
        final Reply reply = browser.send(method, path, null, body);
        if (!"GET".equals(method)) {
            this.drain();
        }
        return reply;
    }

    /**
     * Waits until the worker delivered every notification due.
     */
    void drain() {
        if (!this.worker.drain(Duration.ofSeconds(30))) {
            throw new AssertionError("the notification worker did not finish");
        }
    }

    /**
     * Sends a request and expects a status.
     *
     * @param status the expected status
     * @param method the method
     * @param path   the path
     * @param person who sends it, or {@code null}
     * @param body   the body, or {@code null}
     * @return the answer's body
     * @throws IOException if the request fails
     */
    @NotNull
    JsonNode expect(final int status, @NotNull final String method, @NotNull final String path,
                    @Nullable final UUID person, @Nullable final Object body) throws IOException {
        final Reply reply = this.send(method, path, person, body);
        if (reply.status() != status) {
            throw new AssertionError(method + " " + path + " answered " + reply.status() + ": " + reply.body());
        }
        return reply.body();
    }

    /**
     * Sends a raw request without session, cookies or CSRF token, as a feed reader or mail program does.
     *
     * @param method  the method
     * @param path    the path and query
     * @param headers header names and values, alternating
     * @return the answer
     * @throws IOException if the request fails
     */
    @NotNull
    HttpResponse<byte[]> raw(@NotNull final String method, @NotNull final String path,
                             @NotNull final String... headers) throws IOException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.origin + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (headers.length > 0) {
            request.headers(headers);
        }
        try {
            return this.http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", exception);
        }
    }

    /**
     * Returns the session cookie of a person's signed-in browser, signing in first if needed.
     *
     * @param person the person
     * @return the value of the {@code SESSION} cookie
     */
    @NotNull
    String session(@NotNull final UUID person) {
        return Objects.requireNonNull(this.browsers.computeIfAbsent(person,
                someone -> new ApiClient(this.port).signIn(this.username(someone))).cookie("SESSION"), "session");
    }

    /**
     * Posts a form as a mail program does for RFC 8058, without CSRF token.
     *
     * @param path    the path and query
     * @param body    the form, URL-encoded
     * @param headers further header names and values, alternating
     * @return the answer
     * @throws IOException if the request fails
     */
    @NotNull
    HttpResponse<byte[]> form(@NotNull final String path, @NotNull final String body,
                              @NotNull final String... headers) throws IOException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.origin + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (headers.length > 0) {
            request.headers(headers);
        }
        try {
            return this.http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", exception);
        }
    }
}
