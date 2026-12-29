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
package de.splatgames.aether.proposals.server.agent.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.agent.token.AgentTokenScope;
import de.splatgames.aether.proposals.server.agent.token.AgentTokens;
import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.template.TemplateCodec;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * An agent creates projects from presets in its person's language and lists the presets in the language it asks for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PresetLanguageAgentTest {

    /**
     * The port of the running server.
     */
    @LocalServerPort
    private int port;

    /**
     * The accounts service.
     */
    @Autowired
    private Accounts accounts;

    /**
     * The account rows.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The agent tokens.
     */
    @Autowired
    private AgentTokens tokens;

    /**
     * Sets the instance up, so that accounts can be made.
     */
    @BeforeEach
    void instance() {
        ApiClient.administrator(this.port);
    }

    /**
     * Makes a member with a token that may write.
     *
     * @return the token's secret
     */
    @NotNull
    private String token() {
        final Account member = this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow();
        return this.tokens.create(member, "Languages", AgentTokenScope.WRITE, null).secret();
    }

    /**
     * Creates a project from a preset through the agent and reads its template back.
     *
     * @param client the client
     * @param secret the token
     * @param preset the preset
     * @return the definition the project got
     * @throws IOException if a request fails
     */
    @NotNull
    private static TemplateDefinition create(@NotNull final McpClient client,
                                             @NotNull final String secret,
                                             @NotNull final Preset preset) throws IOException {
        final String key = ProposalRig.uniqueKey("agl");
        final McpClient.Answer created = client.call(secret, "project_create", Map.of("body", Map.of("key", key,
                "name", "Languages", "visibility", "public", "numberPrefix", "AL", "numberWidth", 2, "preset",
                preset.name().toLowerCase(Locale.ROOT))));
        assertThat(created.refused()).as(created.body().toString()).isFalse();
        final McpClient.Answer template = client.call(secret, "template_read", Map.of("key", key));
        assertThat(template.refused()).as(template.body().toString()).isFalse();
        return TemplateCodec.read(template.content().path("definition").toString(), TemplateCodec.FORMAT.current());
    }

    /**
     * Lists the presets through the agent and returns one.
     *
     * @param client    the client
     * @param secret    the token
     * @param arguments the call's arguments
     * @param preset    the preset to return
     * @return its definition
     * @throws IOException if the call fails
     */
    @NotNull
    private static TemplateDefinition listed(@NotNull final McpClient client,
                                             @NotNull final String secret,
                                             @NotNull final Map<String, Object> arguments,
                                             @NotNull final Preset preset) throws IOException {
        final McpClient.Answer list = client.call(secret, "preset_list", arguments);
        assertThat(list.refused()).as(list.body().toString()).isFalse();
        for (final JsonNode offer : list.content().path("items")) {
            if (offer.path("preset").asString().equals(preset.name().toLowerCase(Locale.ROOT))) {
                return TemplateCodec.read(offer.path("definition").toString(), TemplateCodec.FORMAT.current());
            }
        }
        throw new AssertionError("The list lacks " + preset + ": " + list.body());
    }

    @Test
    @DisplayName("an agent creates each preset in its person's chosen language, and in English while none is chosen")
    void createsInPersonsLanguage() throws IOException {
        final McpClient client = new McpClient(this.port);
        final String secret = this.token();
        for (final Preset preset : Preset.values()) {
            assertThat(create(client, secret, preset)).as(preset + " before a choice").isEqualTo(
                    preset.definition(Locale.ENGLISH));
        }
        final McpClient.Answer chosen = client.call(secret, "mail_settings_change", Map.of("body", Map.of("email",
                "immediate", "importantImmediately", true, "language", "de")));
        assertThat(chosen.refused()).as(chosen.body().toString()).isFalse();
        for (final Preset preset : Preset.values()) {
            assertThat(create(client, secret, preset)).as(preset + " after choosing German").isEqualTo(
                    preset.definition(Locale.GERMAN));
        }
    }

    @Test
    @DisplayName("preset_list writes in the language the agent names, else in its person's language")
    void listsInLanguage() throws IOException {
        final McpClient client = new McpClient(this.port);
        final String secret = this.token();
        for (final Preset preset : Preset.values()) {
            assertThat(listed(client, secret, Map.of("language", "de"), preset)).isEqualTo(
                    preset.definition(Locale.GERMAN));
            assertThat(listed(client, secret, Map.of(), preset)).isEqualTo(preset.definition(Locale.ENGLISH));
        }
        assertThat(client.call(secret, "mail_settings_change", Map.of("body", Map.of("email", "immediate",
                "importantImmediately", true, "language", "de"))).refused()).isFalse();
        for (final Preset preset : Preset.values()) {
            assertThat(listed(client, secret, Map.of(), preset)).isEqualTo(preset.definition(Locale.GERMAN));
            assertThat(listed(client, secret, Map.of("language", "en"), preset)).isEqualTo(
                    preset.definition(Locale.ENGLISH));
        }
    }
}
