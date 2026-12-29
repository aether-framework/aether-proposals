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
package de.splatgames.aether.proposals.server.identity.account.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.MutableClock;
import de.splatgames.aether.proposals.server.testing.RecordingConfirmationMailer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Checks the change of one's own address: the account keeps its old address until the link sent to the new one is
 * opened by the same account, and every failed step leaves the address as it was.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class EmailChangeApiTest {

    private static final String EMAIL = "/api/v1/account/email";

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private MutableClock clock;

    @Autowired
    private RecordingConfirmationMailer mailer;

    @BeforeEach
    void setUp() {
        ApiClient.administrator(this.port);
        this.mailer.reset();
    }

    @AfterEach
    void tearDown() {
        this.mailer.reset();
        this.clock.reset();
    }

    @Test
    @DisplayName("the new address is used only after its link is opened, and the link works once")
    void change() {
        final String name = TestAccounts.member(this.accounts);
        final ApiClient member = new ApiClient(this.port).signIn(name);
        final String fresh = TestAccounts.freshName() + "@example.net";

        final Answer asked = member.post(EMAIL, Map.of("email", "  " + fresh.toUpperCase(Locale.ROOT)));

        assertThat(asked.status()).isEqualTo(202);
        assertThat(asked.tree().get("email").asString()).isEqualTo(fresh);
        final ConfirmationMail mail = this.mailer.last(fresh).orElseThrow();
        assertThat(mail.kind()).isEqualTo(ConfirmationMail.Kind.CONFIRM_EMAIL_CHANGE);
        assertThat(mail.link().getPath()).isEqualTo("/confirm-email");
        assertThat(this.mailer.to(name + "@example.org")).as("nothing to the old address").isEmpty();
        assertThat(this.address(member)).as("still the old address").isEqualTo(name + "@example.org");
        assertThat(member.get(EMAIL).tree().get("email").asString()).isEqualTo(fresh);

        final Answer confirmed = member.post(EMAIL + "/confirmation", Map.of("token", this.mailer.token(fresh)));

        assertThat(confirmed.status()).isEqualTo(200);
        assertThat(this.address(member)).isEqualTo(fresh);
        assertThat(member.get(EMAIL).tree().get("email").isNull()).isTrue();
        assertThat(member.post(EMAIL + "/confirmation", Map.of("token", this.mailer.token(fresh))).status())
                .as("a second use").isEqualTo(404);
        assertThat(new ApiClient(this.port).signIn(fresh, ApiClient.PASSWORD).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a link opened by another account changes nothing for either")
    void otherAccount() {
        final String name = TestAccounts.member(this.accounts);
        final ApiClient member = new ApiClient(this.port).signIn(name);
        final String otherName = TestAccounts.member(this.accounts);
        final ApiClient other = new ApiClient(this.port).signIn(otherName);
        final String fresh = TestAccounts.freshName() + "@example.net";
        member.post(EMAIL, Map.of("email", fresh));

        final Answer stolen = other.post(EMAIL + "/confirmation", Map.of("token", this.mailer.token(fresh)));

        assertThat(stolen.status()).isEqualTo(404);
        assertThat(stolen.problem()).isEqualTo("link-unknown");
        assertThat(this.address(other)).isEqualTo(otherName + "@example.org");
        assertThat(this.address(member)).isEqualTo(name + "@example.org");
        assertThat(member.post(EMAIL + "/confirmation", Map.of("token", this.mailer.token(fresh))).status())
                .as("still works for its owner").isEqualTo(200);
    }

    @Test
    @DisplayName("an expired, replaced or dropped link and an address taken meanwhile keep the old address")
    void failures() {
        final String name = TestAccounts.member(this.accounts);
        final ApiClient member = new ApiClient(this.port).signIn(name);
        final String old = name + "@example.org";
        final String first = TestAccounts.freshName() + "@example.net";
        final String second = TestAccounts.freshName() + "@example.net";

        member.post(EMAIL, Map.of("email", first));
        final String replaced = this.mailer.token(first);
        member.post(EMAIL, Map.of("email", second));
        assertThat(member.post(EMAIL + "/confirmation", Map.of("token", replaced)).status()).as("replaced")
                .isEqualTo(404);

        final String taken = this.mailer.token(second);
        final String thief = TestAccounts.member(this.accounts);
        final ApiClient thiefClient = new ApiClient(this.port).signIn(thief);
        thiefClient.post(EMAIL, Map.of("email", second));
        thiefClient.post(EMAIL + "/confirmation", Map.of("token", this.mailer.token(second)));
        final Answer conflict = member.post(EMAIL + "/confirmation", Map.of("token", taken));
        assertThat(conflict.status()).as("taken meanwhile").isEqualTo(409);
        assertThat(conflict.problem()).isEqualTo("email-taken");
        assertThat(this.address(member)).isEqualTo(old);

        final String third = TestAccounts.freshName() + "@example.net";
        member.post(EMAIL, Map.of("email", third));
        final String expiring = this.mailer.token(third);
        this.clock.advance(Duration.ofHours(25));
        final Answer expired = member.post(EMAIL + "/confirmation", Map.of("token", expiring));
        assertThat(expired.status()).isEqualTo(410);
        assertThat(member.get(EMAIL).tree().get("email").isNull()).as("an expired change is not pending").isTrue();
        this.clock.reset();

        member.post(EMAIL, Map.of("email", third));
        final String dropped = this.mailer.token(third);
        assertThat(member.delete(EMAIL).status()).isEqualTo(204);
        assertThat(member.post(EMAIL + "/confirmation", Map.of("token", dropped)).status()).as("dropped")
                .isEqualTo(404);
        assertThat(this.address(member)).isEqualTo(old);
    }

    @Test
    @DisplayName("a request is refused for a bad, own or taken address, without mail and without a recent sign-in")
    void refusals() {
        final String name = TestAccounts.member(this.accounts);
        final ApiClient member = new ApiClient(this.port).signIn(name);
        final String other = TestAccounts.member(this.accounts);

        assertThat(member.post(EMAIL, Map.of("email", "no address")).status()).isEqualTo(422);
        assertThat(member.post(EMAIL, Map.of("email", name + "@example.org")).status()).isEqualTo(422);
        final Answer taken = member.post(EMAIL, Map.of("email", other + "@example.org"));
        assertThat(taken.status()).isEqualTo(409);
        assertThat(taken.problem()).isEqualTo("email-taken");

        this.mailer.available(false);
        final Answer noMail = member.post(EMAIL, Map.of("email", TestAccounts.freshName() + "@example.net"));
        assertThat(noMail.status()).isEqualTo(409);
        assertThat(noMail.problem()).isEqualTo("mail-unavailable");
        this.mailer.available(true);

        this.clock.advance(Duration.ofMinutes(16));
        final Answer stale = member.post(EMAIL, Map.of("email", TestAccounts.freshName() + "@example.net"));
        assertThat(stale.status()).isEqualTo(403);
        assertThat(stale.problem()).isEqualTo("confirmation-required");

        assertThat(member.get(EMAIL).tree().get("email").isNull()).as("nothing pending").isTrue();
        assertThat(new ApiClient(this.port).post(EMAIL, Map.of("email", "a@example.net")).status()).isEqualTo(401);
    }

    /**
     * Reads the signed-in account's address.
     *
     * @param client the client
     * @return the address
     */
    @NotNull
    private String address(@NotNull final ApiClient client) {
        return client.get("/api/v1/account").tree().get("email").asString();
    }
}
