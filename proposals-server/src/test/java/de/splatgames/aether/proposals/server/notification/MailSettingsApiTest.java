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
import de.splatgames.aether.proposals.server.notification.delivery.NotificationWorker;
import de.splatgames.aether.proposals.server.notification.mail.UnsubscribeLinks;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * The mail settings and the signed one-click unsubscribe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class MailSettingsApiTest {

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
     * The unsubscribe links.
     */
    @Autowired
    private UnsubscribeLinks links;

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

    @Test
    @DisplayName("settings start at immediate mail, change as a whole and refuse what they cannot hold")
    void settings() throws IOException {
        final UUID person = this.rig.person();
        final JsonNode start = this.rig.expect(200, "GET", "/api/v1/notifications/settings", person, null);
        assertThat(start.path("email").asString()).isEqualTo("immediate");
        assertThat(start.path("importantImmediately").asBoolean()).isTrue();
        final JsonNode changed = this.rig.expect(200, "PUT", "/api/v1/notifications/settings", person, Map.of("email",
                "daily", "importantImmediately", false, "language", "de"));
        assertThat(changed.path("email").asString()).isEqualTo("daily");
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/settings", person, null).path("language")
                .asString()).isEqualTo("de");
        assertThat(this.rig.send("PUT", "/api/v1/notifications/settings", person, Map.of("email", "hourly",
                "importantImmediately", true, "language", "en")).status()).isEqualTo(422);
        assertThat(this.rig.send("PUT", "/api/v1/notifications/settings", person, Map.of("email", "off",
                "importantImmediately", true, "language", "English")).status()).isEqualTo(422);
        assertThat(this.rig.send("PUT", "/api/v1/notifications/settings", person, Map.of("email", "off")).status())
                .isEqualTo(400);
        assertThat(this.rig.send("GET", "/api/v1/notifications/settings", null, null).status()).isEqualTo(401);
        assertThat(this.rig.expect(200, "GET", "/api/v1/notifications/settings", person, null).path("email")
                .asString()).as("refused changes leave the settings").isEqualTo("daily");
    }

    @Test
    @DisplayName("an unsubscribe link works only for its own person, never changes anything on GET, and is unforgeable")
    void unsubscribe() throws IOException {
        final UUID person = this.rig.person();
        final UUID other = this.rig.person();
        final String token = this.links.token(new PersonId(person));
        final String otherToken = this.links.token(new PersonId(other));

        assertThat(this.unsubscribe("POST", person, otherToken).statusCode()).as("another person's token")
                .isEqualTo(404);
        assertThat(this.unsubscribe("POST", other, token).statusCode()).as("a token for another person")
                .isEqualTo(404);
        assertThat(this.unsubscribe("POST", person, token.substring(1) + "A").statusCode()).isEqualTo(404);
        assertThat(this.unsubscribe("POST", person, "").statusCode()).isEqualTo(404);
        assertThat(this.rig.raw("POST", "/api/v1/unsubscribe?person=not-a-uuid&token=" + token).statusCode())
                .isEqualTo(404);
        assertThat(this.email(person)).isEqualTo("immediate");
        assertThat(this.email(other)).isEqualTo("immediate");

        final HttpResponse<byte[]> page = this.unsubscribe("GET", person, token);
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(new String(page.body(), StandardCharsets.UTF_8)).contains("<form method=\"post\"");
        assertThat(this.email(person)).as("a link scanner's GET changes nothing").isEqualTo("immediate");

        final HttpResponse<byte[]> done = this.unsubscribe("POST", person, token);
        assertThat(done.statusCode()).isEqualTo(200);
        assertThat(this.email(person)).isEqualTo("off");
        assertThat(this.email(other)).isEqualTo("immediate");
        assertThat(this.unsubscribe("POST", person, token).statusCode()).as("doing it again").isEqualTo(200);
    }

    @Test
    @DisplayName("a mail program's RFC 8058 POST unsubscribes even with a session cookie and without CSRF token")
    void oneClick() throws IOException {
        final UUID person = this.rig.person();
        final String token = this.links.token(new PersonId(person));
        final String path = UnsubscribeLinks.PATH + "?person=" + person + "&token=" + token;

        final HttpResponse<byte[]> page = this.rig.raw("GET", path);
        assertThat(page.headers().firstValue("Cache-Control")).hasValue("no-store");
        final String session = this.rig.session(person);
        final HttpResponse<byte[]> done = this.rig.form(path, "List-Unsubscribe=One-Click", "Cookie",
                "SESSION=" + session);
        assertThat(done.statusCode()).isEqualTo(200);
        assertThat(done.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(this.email(person)).isEqualTo("off");
    }

    @Test
    @DisplayName("the unsubscribe page speaks the person's language, else the browser's, else English")
    void language() throws IOException {
        final UUID german = this.rig.person();
        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", german, Map.of("email", "immediate",
                "importantImmediately", true, "language", "de"));
        final String page = this.page(german, "en");
        assertThat(page).contains("lang=\"de\"").contains("Mails abbestellen").doesNotContain("Stop the mails");

        final UUID browser = this.rig.person();
        assertThat(this.page(browser, "de-DE,de;q=0.9")).contains("lang=\"de\"");
        assertThat(this.page(browser, "fr")).contains("lang=\"en\"").contains("Stop the mails");

        final String done = new String(this.rig.form(UnsubscribeLinks.PATH + "?person=" + german + "&token="
                + this.links.token(new PersonId(german)), "List-Unsubscribe=One-Click").body(), StandardCharsets.UTF_8);
        assertThat(done).contains("Du bekommst keine Benachrichtigungsmails");
    }

    @Test
    @DisplayName("an immediate mail carries the person's own unsubscribe link and the proposal's thread")
    void mailCarriesUnsubscribe() throws IOException {
        final UUID owner = this.rig.person();
        final UUID reader = this.rig.person();
        final String project = this.rig.project(owner, "public");
        this.rig.watch(reader, project, "project", 0, "all");
        this.rig.topic(project, owner, "Mail me");
        final String address = this.rig.email(reader);
        assertThat(this.rig.mails(address, "notification.post")).isEqualTo(1);
        assertThat(this.rig.mails(this.rig.email(owner), "notification.post")).as("no mail about one's own post")
                .isZero();
        final String thread = this.database.sql("SELECT thread FROM mail_outbox WHERE recipient = ?").param(address)
                .query(String.class).single();
        assertThat(thread).startsWith("discussion-" + project + "-");

        this.rig.expect(200, "PUT", "/api/v1/notifications/settings", reader, Map.of("email", "off",
                "importantImmediately", true, "language", "en"));
        this.rig.topic(project, owner, "No more mail");
        assertThat(this.rig.mails(address, "notification.post")).as("mail off").isEqualTo(1);
        assertThat(this.rig.inbox(reader)).as("the inbox still fills").hasSize(2);
    }

    /**
     * Sends an unsubscribe request as a mail program does.
     *
     * @param method the method
     * @param person the person in the link
     * @param token  the signature in the link
     * @return the answer
     * @throws IOException if the request fails
     */
    @NotNull
    private HttpResponse<byte[]> unsubscribe(@NotNull final String method, @NotNull final UUID person,
                                             @NotNull final String token)
            throws IOException {
        return this.rig.raw(method, UnsubscribeLinks.PATH + "?person=" + person + "&token=" + token);
    }

    /**
     * Loads the unsubscribe page of a person with a browser language.
     *
     * @param person   the person
     * @param language the {@code Accept-Language} header
     * @return the page
     * @throws IOException if the request fails
     */
    @NotNull
    private String page(@NotNull final UUID person, @NotNull final String language) throws IOException {
        final HttpResponse<byte[]> page = this.rig.raw("GET", UnsubscribeLinks.PATH + "?person=" + person + "&token="
                + this.links.token(new PersonId(person)), "Accept-Language", language);
        assertThat(page.statusCode()).isEqualTo(200);
        return new String(page.body(), StandardCharsets.UTF_8);
    }

    /**
     * Reads a person's mail mode from the database.
     *
     * @param person the person
     * @return the mode, {@code immediate} without a row
     */
    @NotNull
    private String email(@NotNull final UUID person) {
        return this.database.sql("SELECT email FROM notification_settings WHERE person_id = ?").param(person)
                .query(String.class).optional().orElse("immediate");
    }
}
