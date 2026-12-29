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

package de.splatgames.aether.proposals.server.identity.securitylog.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * Checks what a member sees in their own security log: their own requests in full, but not where another person
 * acted from.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class OwnSecurityLogApiTest {

    @LocalServerPort
    private int port;

    @Autowired
    private Accounts accounts;

    @Test
    @DisplayName("entries another person acted on show no address and no user agent; the member's own entries do")
    void othersStayPrivate() {
        final ApiClient admin = ApiClient.administrator(this.port);
        final String member = TestAccounts.member(this.accounts);
        final ApiClient browser = new ApiClient(this.port).signIn(member);
        final long version = admin.get("/api/v1/accounts/" + member).tree().get("version").longValue();
        assertThat(admin.patch("/api/v1/accounts/" + member, Map.of("role", "ADMINISTRATOR", "version", version))
                .status()).isEqualTo(200);

        final List<JsonNode> entries = new ArrayList<>();
        browser.get("/api/v1/account/security-events").tree().get("items").forEach(entries::add);

        final JsonNode byAdmin = entries.stream().filter(entry -> ApiClient.ADMIN.equals(entry.path("actor")
                .asString(""))).findFirst().orElseThrow();
        assertThat(byAdmin.get("address").isNull()).isTrue();
        assertThat(byAdmin.get("userAgent").isNull()).isTrue();
        final JsonNode own = entries.stream().filter(entry -> member.equals(entry.path("actor").asString("")))
                .findFirst().orElseThrow();
        assertThat(own.get("address").isNull()).isFalse();
        final JsonNode seenByAdmin = admin.get("/api/v1/security-events?account=" + member).tree().get("items")
                .get(0);
        assertThat(seenByAdmin.get("address").isNull()).as("the administrator's view stays whole").isFalse();
    }
}
