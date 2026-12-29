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

package de.splatgames.aether.proposals.server.identity.registration.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.notification.mail.EmailMode;
import de.splatgames.aether.proposals.server.notification.mail.NotificationSettings;
import de.splatgames.aether.proposals.server.notification.mail.SettingsStore;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

/**
 * Checks invitations into a project: the invitation carries the project and the role, accepting makes the account a
 * member there in the same step, a withdrawn or expired invitation adds nothing, a private project opens to the
 * person exactly when they joined, and whoever sent the invitation is told.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class ProjectInvitationApiTest {

    /**
     * The seeds a run uses unless {@code proposals.seeds} says otherwise.
     */
    private static final int DEFAULT_SEEDS = 2;

    /**
     * The seeds of {@code -Dproposals.seeds=all}.
     */
    private static final int ALL_SEEDS = 20;

    /**
     * The steps of one random sequence.
     */
    private static final int STEPS = 12;

    /**
     * How long an invitation works.
     */
    private static final Duration LIFETIME = Duration.ofDays(7);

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
     * Finds accounts.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The clock of the server.
     */
    @Autowired
    private MutableClock clock;

    /**
     * Catches the invitation mails.
     */
    @Autowired
    private RecordingConfirmationMailer mailer;

    /**
     * The mail settings, for the inviting person's language.
     */
    @Autowired
    private SettingsStore settings;

    /**
     * Counts what was stored.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The administrator, who owns the projects.
     */
    private ApiClient admin;

    /**
     * The administrator's account id.
     */
    private UUID adminId;

    /**
     * Signs the administrator in.
     */
    @BeforeEach
    void setUp() {
        this.admin = ApiClient.administrator(this.port);
        this.adminId = this.rows.findByUsername(ApiClient.ADMIN).orElseThrow().id();
    }

    /**
     * Puts the clock back.
     */
    @AfterEach
    void tearDown() {
        this.clock.reset();
    }

    /**
     * Returns the seeds of the random sequences.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        final String setting = System.getProperty("proposals.seeds", String.valueOf(DEFAULT_SEEDS));
        return LongStream.range(0, setting.equals("all") ? ALL_SEEDS : Long.parseLong(setting));
    }

    @Test
    @DisplayName("the invitation mail is in the language the inviting person chose for mails, not the one the "
            + "request asks for")
    void mailSpeaksTheInvitersLanguage() {
        final PersonId person = PersonId.of(this.adminId);
        final Optional<NotificationSettings> before = this.settings.chosen(person);
        this.settings.save(person, new NotificationSettings(EmailMode.IMMEDIATE, true, "de"), this.clock.instant());
        try {
            final String key = this.project("private");
            final String email = TestAccounts.freshName() + "@example.org";
            this.admin.header("Accept-Language", "en");
            assertThat(this.invite(key, email, "reader").status()).isEqualTo(201);
            assertThat(this.mailer.last(email)).hasValueSatisfying(mail ->
                    assertThat(mail.language().getLanguage()).isEqualTo("de"));
        } finally {
            if (before.isPresent()) {
                this.settings.save(person, before.get(), this.clock.instant());
            } else {
                this.jdbc.sql("DELETE FROM notification_settings WHERE person_id = ?").param(this.adminId).update();
            }
        }
    }

    @Test
    @DisplayName("the invitation names the project, the role and who sent it; accepting makes the person a member of "
            + "the private project, which opens to them, and tells the sender")
    void acceptJoinsTheProject() {
        final String key = this.project("private");
        final String email = TestAccounts.freshName() + "@example.org";

        final Answer sent = this.invite(key, email, "reader");
        assertThat(sent.status()).as(sent.body()).isEqualTo(201);
        final JsonNode invitation = sent.tree().get("invitation");
        assertThat(invitation.get("project").get("key").stringValue()).isEqualTo(key);
        assertThat(invitation.get("project").get("role").stringValue()).isEqualTo("reader");
        assertThat(invitation.get("createdByName").stringValue()).isEqualTo("Administrator");
        final JsonNode listed = this.admin.get(this.path(key)).tree();
        assertThat(listed).singleElement().satisfies(open -> {
            assertThat(open.get("email").stringValue()).isEqualTo(email);
            assertThat(open.get("project").get("role").stringValue()).isEqualTo("reader");
        });
        final String token = this.mailer.token(email);

        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        final JsonNode looked = browser.post("/api/v1/registration/invitation", Map.of("token", token)).tree();
        assertThat(looked.get("invitedBy").stringValue()).isEqualTo("Administrator");
        assertThat(looked.get("project").get("key").stringValue()).isEqualTo(key);
        assertThat(looked.get("project").get("name").stringValue()).isEqualTo("Invited " + key);
        assertThat(looked.get("project").get("role").stringValue()).isEqualTo("reader");
        assertThat(this.membersCount(key)).isZero();

        final String username = TestAccounts.freshName();
        final Answer accepted = browser.post("/api/v1/registration/invitation/acceptance", Map.of("token", token,
                "username", username, "password", ApiClient.PASSWORD));
        assertThat(accepted.status()).as(accepted.body()).isEqualTo(201);
        final String person = accepted.tree().get("id").stringValue();

        assertThat(this.roles(key)).containsExactly(Map.entry(person, "reader"));
        assertThat(browser.get("/api/v1/projects/" + key).status()).as("the private project opens").isEqualTo(200);
        assertThat(this.admin.get(this.path(key)).tree().isEmpty()).as("no longer open").isTrue();
        final JsonNode added = this.line(browser, key, "member");
        assertThat(added).as("the newcomer hears who added them").isNotNull();
        assertThat(added.get("lastActor").stringValue()).isEqualTo(this.adminId.toString());
        assertThat(added.get("lastActorName").stringValue()).as("by name").isEqualTo("Administrator");
        assertThat(added.get("to").stringValue()).isEqualTo("reader");
        final JsonNode joined = this.line(this.admin, key, "joined");
        assertThat(joined).as("the sender is told").isNotNull();
        assertThat(joined.get("lastActor").stringValue()).isEqualTo(person);
        assertThat(joined.get("lastActorName").stringValue()).as("the newcomer by name, before they wrote anything")
                .isEqualTo(username);
        assertThat(joined.get("to").stringValue()).isEqualTo("reader");
        assertThat(joined.get("unread").booleanValue()).isTrue();
        assertThat(joined.get("link").stringValue()).isEqualTo("/p/" + key + "/settings/members");
    }

    @Test
    @DisplayName("two people accepting their invitations are two entries for the sender, neither replaces the other")
    void eachAcceptanceIsTold() {
        final String key = this.project("private");
        final String first = TestAccounts.freshName() + "@example.org";
        final String second = TestAccounts.freshName() + "@example.org";
        assertThat(this.invite(key, first, "member").status()).isEqualTo(201);
        assertThat(this.invite(key, second, "reader").status()).isEqualTo(201);
        final String firstToken = this.mailer.token(first);
        final String secondToken = this.mailer.token(second);

        this.accept(firstToken);
        this.accept(secondToken);

        final List<String> told = new ArrayList<>();
        for (final JsonNode entry : this.admin.get("/api/v1/notifications/inbox?limit=100").tree().get("items")) {
            if (entry.get("project").stringValue().equals(key) && entry.get("reason").stringValue().equals("joined")) {
                told.add(entry.get("to").stringValue());
            }
        }
        assertThat(told).containsExactly("reader", "member");
    }

    @Test
    @DisplayName("a withdrawn or expired invitation adds nothing; one link takes every other open invitation along")
    void withdrawnAndExpiredAddNothing() {
        final String expired = this.project("private");
        final String withdrawn = this.project("private");
        final String joined = this.project("private");
        final String alsoOpen = this.project("public");
        final String email = TestAccounts.freshName() + "@example.org";
        assertThat(this.invite(expired, email, "member").status()).isEqualTo(201);
        this.pass(LIFETIME.minusDays(1));
        final Answer gone = this.invite(withdrawn, email, "member");
        assertThat(gone.status()).isEqualTo(201);
        assertThat(this.invite(alsoOpen, email, "reader").status()).isEqualTo(201);
        assertThat(this.invite(joined, email, "member").status()).isEqualTo(201);
        final String token = this.mailer.token(email);
        assertThat(this.admin.delete(this.path(withdrawn) + "/"
                + gone.tree().get("invitation").get("id").stringValue()).status()).isEqualTo(204);
        this.pass(Duration.ofDays(2));

        final ApiClient browser = this.accept(token);

        final String person = browser.get("/api/v1/account").tree().get("id").stringValue();
        assertThat(this.roles(joined)).containsExactly(Map.entry(person, "member"));
        assertThat(this.roles(alsoOpen)).containsExactly(Map.entry(person, "reader"));
        assertThat(this.roles(expired)).isEmpty();
        assertThat(this.roles(withdrawn)).isEmpty();
        assertThat(browser.get("/api/v1/projects/" + expired).status()).isEqualTo(404);
        assertThat(browser.get("/api/v1/projects/" + withdrawn).status()).isEqualTo(404);
        assertThat(browser.get("/api/v1/projects/" + joined).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("sending again replaces the link of the same project only; a withdrawn link creates no account")
    void resendReplacesOnlyTheSameProject() {
        final String first = this.project("private");
        final String second = this.project("private");
        final String email = TestAccounts.freshName() + "@example.org";
        assertThat(this.invite(first, email, "member").status()).isEqualTo(201);
        final String old = this.mailer.token(email);
        assertThat(this.invite(second, email, "reader").status()).isEqualTo(201);
        assertThat(this.invite(first, email, "reader").status()).isEqualTo(201);
        final String renewed = this.mailer.token(email);

        assertThat(this.admin.get(this.path(first)).tree()).singleElement().satisfies(open ->
                assertThat(open.get("project").get("role").stringValue()).isEqualTo("reader"));
        assertThat(this.admin.get(this.path(second)).tree()).hasSize(1);
        final Answer stale = this.acceptAnswer(old);
        assertThat(stale.status()).isEqualTo(410);
        assertThat(this.accountsWith(email)).isZero();

        this.accept(renewed);
        assertThat(this.roles(first).values()).containsExactly("reader");
        assertThat(this.roles(second).values()).containsExactly("reader");
    }

    @Test
    @DisplayName("only the owner sees and withdraws a project's invitations, only within that project, and sending "
            + "one also needs an administrator")
    void whoMay() {
        final String key = this.project("public");
        final String other = this.project("public");
        final String email = TestAccounts.freshName() + "@example.org";
        final String id = this.invite(key, email, "member").tree().get("invitation").get("id").stringValue();
        final String memberName = TestAccounts.member(this.accounts);
        final ApiClient member = new ApiClient(this.port).signIn(memberName);
        assertThat(this.admin.post("/api/v1/projects/" + key + "/members", Map.of("login", memberName, "role",
                "member")).status()).isEqualTo(201);

        assertThat(member.get(this.path(key)).status()).isEqualTo(403);
        assertThat(member.delete(this.path(key) + "/" + id).status()).isEqualTo(403);
        assertThat(member.post(this.path(key), Map.of("email", email, "role", "member")).status()).isEqualTo(403);
        assertThat(this.admin.delete(this.path(other) + "/" + id).status()).as("another project's").isEqualTo(404);
        assertThat(this.admin.get(this.path(key)).tree()).hasSize(1);

        final String own = ProposalRig.uniqueKey("own");
        assertThat(member.post("/api/v1/projects", this.projectBody(own, "public")).status()).isEqualTo(201);
        final Answer refused = member.post(this.path(own), Map.of("email", email, "role", "member"));
        assertThat(refused.status()).as("an owner who is no administrator").isEqualTo(403);
        assertThat(this.admin.post(this.path(key), Map.of("email", email)).status()).isEqualTo(400);
    }

    @Test
    @DisplayName("of a withdrawal and an acceptance at the same moment, either the person joins or nothing is stored")
    void withdrawRacesAccept() {
        for (int round = 0; round < 4; round++) {
            final String key = this.project("private");
            final String email = TestAccounts.freshName() + "@example.org";
            final String id = this.invite(key, email, "member").tree().get("invitation").get("id").stringValue();
            final String token = this.mailer.token(email);
            final CyclicBarrier start = new CyclicBarrier(2);
            final CompletableFuture<Answer> accepting = CompletableFuture.supplyAsync(() -> {
                await(start);
                return this.acceptAnswer(token);
            });
            final CompletableFuture<Answer> withdrawing = CompletableFuture.supplyAsync(() -> {
                await(start);
                return this.admin.delete(this.path(key) + "/" + id);
            });

            final int accepted = accepting.join().status();
            final int withdrew = withdrawing.join().status();

            if (accepted == 201) {
                assertThat(withdrew).isEqualTo(404);
                assertThat(this.membersCount(key)).isEqualTo(1);
                assertThat(this.accountsWith(email)).isEqualTo(1);
            } else {
                assertThat(accepted).isEqualTo(410);
                assertThat(withdrew).isEqualTo(204);
                assertThat(this.membersCount(key)).isZero();
                assertThat(this.accountsWith(email)).isZero();
            }
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random invitations, resends, withdrawals and waiting: accepting a link joins exactly the projects of "
            + "the invitations still open, each with its newest role, or nothing if the link no longer works")
    void randomSequences(final long seed) {
        final Random random = new Random(seed);
        final List<String> projects = List.of(this.project("private"), this.project("private"),
                this.project("public"));
        final String email = TestAccounts.freshName() + "@example.org";
        final Map<String, Open> open = new HashMap<>();
        final Map<String, Open> links = new LinkedHashMap<>();
        for (int step = 0; step < STEPS; step++) {
            final String context = "seed " + seed + " step " + step;
            final int pick = random.nextInt(4);
            final String key = projects.get(random.nextInt(projects.size()));
            if (pick <= 1) {
                final String role = random.nextBoolean() ? "member" : "reader";
                final Answer sent = this.invite(key, email, role);
                assertThat(sent.status()).as(context).isEqualTo(201);
                final Open made = new Open(sent.tree().get("invitation").get("id").stringValue(), key, role,
                        this.clock.instant().plus(LIFETIME));
                open.put(key, made);
                links.put(this.mailer.token(email), made);
            } else if (pick == 2 && open.containsKey(key)) {
                final Answer withdrawn = this.admin.delete(this.path(key) + "/" + open.get(key).id());
                assertThat(withdrawn.status()).as(context).isEqualTo(204);
                open.remove(key);
            } else {
                this.pass(Duration.ofDays(1 + random.nextInt(3)));
            }
            for (final String project : projects) {
                final Open expected = open.get(project);
                final boolean listed = expected != null && expected.expires().isAfter(this.clock.instant());
                assertThat(this.admin.get(this.path(project)).tree().size()).as(context).isEqualTo(listed ? 1 : 0);
            }
        }
        if (links.isEmpty()) {
            return;
        }
        final List<String> tokens = new ArrayList<>(links.keySet());
        final String token = tokens.get(random.nextInt(tokens.size()));
        final Open chosen = links.get(token);
        final boolean works = chosen.equals(open.get(chosen.project()))
                && chosen.expires().isAfter(this.clock.instant());

        final Answer accepted = this.acceptAnswer(token);

        assertThat(accepted.status()).as("seed " + seed + " accepts").isEqualTo(works ? 201 : 410);
        for (final String project : projects) {
            final Open expected = open.get(project);
            final boolean joins = works && expected != null
                    && (expected.equals(chosen) || expected.expires().isAfter(this.clock.instant()));
            assertThat(this.roles(project).values()).as("seed " + seed + " " + project)
                    .containsExactlyElementsOf(joins ? List.of(expected.role()) : List.of());
        }
        assertThat(this.accountsWith(email)).isEqualTo(works ? 1 : 0);
    }

    /**
     * Lets time pass, then signs the administrator in again: a sign-in days old is no longer recent.
     *
     * @param amount how much time
     */
    private void pass(@NotNull final Duration amount) {
        this.clock.advance(amount);
        this.admin = ApiClient.administrator(this.port);
    }

    /**
     * Waits at a barrier.
     *
     * @param barrier the barrier
     */
    private static void await(@NotNull final CyclicBarrier barrier) {
        try {
            barrier.await();
        } catch (final InterruptedException | BrokenBarrierException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Creates a project of the administrator.
     *
     * @param visibility {@code public} or {@code private}
     * @return the key
     */
    @NotNull
    private String project(@NotNull final String visibility) {
        final String key = ProposalRig.uniqueKey("inv");
        final Answer created = this.admin.post("/api/v1/projects", this.projectBody(key, visibility));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return key;
    }

    /**
     * Returns the body that creates a project.
     *
     * @param key        the key
     * @param visibility {@code public} or {@code private}
     * @return the body
     */
    @NotNull
    private Map<String, Object> projectBody(@NotNull final String key, @NotNull final String visibility) {
        return Map.of("key", key, "name", "Invited " + key, "visibility", visibility, "numberPrefix", "I",
                "numberWidth", 2, "preset", "simple");
    }

    /**
     * Returns the path of a project's invitations.
     *
     * @param key the project key
     * @return the path
     */
    @NotNull
    private String path(@NotNull final String key) {
        return "/api/v1/projects/" + key + "/invitations";
    }

    /**
     * Invites an address into a project as the administrator.
     *
     * @param key   the project key
     * @param email the address
     * @param role  the role
     * @return the answer
     */
    @NotNull
    private Answer invite(@NotNull final String key, @NotNull final String email, @NotNull final String role) {
        return this.admin.post(this.path(key), Map.of("email", email, "role", role));
    }

    /**
     * Accepts an invitation in a new browser.
     *
     * @param token the token
     * @return the answer
     */
    @NotNull
    private Answer acceptAnswer(@NotNull final String token) {
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        return browser.post("/api/v1/registration/invitation/acceptance", Map.of("token", token, "username",
                TestAccounts.freshName(), "password", ApiClient.PASSWORD));
    }

    /**
     * Accepts an invitation in a new browser, which is signed in afterwards.
     *
     * @param token the token
     * @return the browser
     */
    @NotNull
    private ApiClient accept(@NotNull final String token) {
        final ApiClient browser = new ApiClient(this.port);
        browser.get("/api/v1/registration");
        final Answer accepted = browser.post("/api/v1/registration/invitation/acceptance", Map.of("token", token,
                "username", TestAccounts.freshName(), "password", ApiClient.PASSWORD));
        assertThat(accepted.status()).as(accepted.body()).isEqualTo(201);
        return browser;
    }

    /**
     * Returns the members of a project with their roles.
     *
     * @param key the project key
     * @return the person ids and roles
     */
    @NotNull
    private Map<String, String> roles(@NotNull final String key) {
        final Answer members = this.admin.get("/api/v1/projects/" + key + "/members");
        assertThat(members.status()).as(members.body()).isEqualTo(200);
        final Map<String, String> roles = new LinkedHashMap<>();
        for (final JsonNode member : members.tree().get("members")) {
            roles.put(member.get("person").stringValue(), member.get("role").stringValue());
        }
        return roles;
    }

    /**
     * Counts the members of a project.
     *
     * @param key the project key
     * @return the number
     */
    private int membersCount(@NotNull final String key) {
        return this.roles(key).size();
    }

    /**
     * Counts the accounts with an address.
     *
     * @param email the address
     * @return the number
     */
    private int accountsWith(@NotNull final String email) {
        return this.jdbc.sql("SELECT count(*) FROM account WHERE email = ?").param(email).query(Integer.class)
                .single();
    }

    /**
     * Finds a person's inbox line of a project by reason.
     *
     * @param browser the person's browser
     * @param key     the project key
     * @param reason  the reason
     * @return the line, or {@code null}
     */
    @Nullable
    private JsonNode line(@NotNull final ApiClient browser, @NotNull final String key, @NotNull final String reason) {
        for (final JsonNode entry : browser.get("/api/v1/notifications/inbox?limit=100").tree().get("items")) {
            if (entry.get("project").stringValue().equals(key) && entry.get("reason").stringValue().equals(reason)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * An invitation the model expects open.
     *
     * @param id      its id
     * @param project the project key
     * @param role    the role
     * @param expires when it stops working
     */
    private record Open(@NotNull String id, @NotNull String project, @NotNull String role,
                        @NotNull Instant expires) {
    }
}
