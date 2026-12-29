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
package de.splatgames.aether.proposals.server.identity.setup.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks the mail page of the administration on an instance without a mail server, as the tests run: it says so,
 * shows no password, refuses a test mail with a reason and is closed to everybody but administrators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class MailCheckApiTest {

    private static final String MAIL = "/api/v1/instance-settings/mail";

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("an instance without a mail server says so and never names a password")
    void withoutServer() {
        final Answer read = ApiClient.administrator(this.port).get(MAIL);

        assertThat(read.status()).isEqualTo(200);
        assertThat(read.tree().get("available").booleanValue()).isFalse();
        assertThat(read.tree().get("host").isNull()).isTrue();
        assertThat(read.tree().has("password")).isFalse();
        assertThat(read.body()).doesNotContainIgnoringCase("password");
    }

    @Test
    @DisplayName("a test mail without a mail server is refused with the reason and leaves the outbox as it was")
    void testWithoutServer() {
        final ApiClient admin = ApiClient.administrator(this.port);
        final long before = this.outbox();

        final Answer sent = admin.post(MAIL + "/test", null);

        assertThat(sent.status()).isEqualTo(409);
        assertThat(sent.problem()).isEqualTo("mail-unavailable");
        assertThat(this.outbox()).isEqualTo(before);
    }

    @Test
    @DisplayName("only administrators see the mail server or send a test mail")
    void onlyAdministrators() {
        ApiClient.administrator(this.port);
        final ApiClient member = new ApiClient(this.port).signIn(TestAccounts.member(this.accounts));

        assertThat(member.get(MAIL).status()).isEqualTo(403);
        assertThat(member.post(MAIL + "/test", null).status()).isEqualTo(403);
        assertThat(new ApiClient(this.port).get(MAIL).status()).isEqualTo(401);
        assertThat(new ApiClient(this.port).post(MAIL + "/test", null).status()).isEqualTo(401);
    }

    /**
     * Counts the mails in the outbox.
     *
     * @return the number of waiting mails
     */
    private long outbox() {
        return this.jdbc.sql("SELECT count(*) FROM mail_outbox").query(Long.class).single();
    }
}
