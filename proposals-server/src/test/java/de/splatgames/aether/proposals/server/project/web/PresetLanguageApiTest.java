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
package de.splatgames.aether.proposals.server.project.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.template.TemplateCodec;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.preset.Preset;
import de.splatgames.aether.proposals.server.testing.ApiClient;
import de.splatgames.aether.proposals.server.testing.ApiClient.Reply;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import de.splatgames.aether.proposals.server.testing.TestAccounts;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * The language of the template a project gets from a preset: the screen language the request names first, the
 * creator's chosen language next, English last; and the list of presets in the language asked for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class PresetLanguageApiTest {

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
     * Sets the instance up, so that accounts can be made.
     */
    @BeforeEach
    void instance() {
        ApiClient.administrator(this.port);
    }

    /**
     * Makes a member and returns the person's id.
     *
     * @return the id
     */
    @NotNull
    private UUID member() {
        return this.rows.findByUsername(TestAccounts.member(this.accounts)).orElseThrow().id();
    }

    /**
     * Sets the language a person chose for mail, signed in as the person, since the settings need a session.
     *
     * @param person   the person
     * @param language the language code
     * @throws IOException if the request fails
     */
    private void choose(@NotNull final UUID person, @NotNull final String language) throws IOException {
        final ApiClient browser = new ApiClient(this.port).signIn(this.rows.findById(person).orElseThrow().username());
        final Reply chosen = browser.send("PUT", "/api/v1/notifications/settings", null, Map.of("email", "immediate",
                "importantImmediately", true, "language", language));
        assertThat(chosen.status()).as(chosen.body().toString()).isEqualTo(200);
    }

    /**
     * Creates a project from a preset and returns the definition of its first template version.
     *
     * @param client the client that sends the request
     * @param person the person for the test header, or {@code null} for whoever the client is signed in as
     * @param preset the preset
     * @return the definition the project got
     * @throws IOException if a request fails
     */
    @NotNull
    private static TemplateDefinition create(@NotNull final ApiClient client,
                                             @Nullable final UUID person,
                                             @NotNull final Preset preset) throws IOException {
        final String key = ProposalRig.uniqueKey("lng");
        final Reply created = client.send("POST", "/api/v1/projects", person, Map.of("key", key, "name", "Languages",
                "visibility", "public", "numberPrefix", "L", "numberWidth", 2, "preset",
                preset.name().toLowerCase(Locale.ROOT)));
        assertThat(created.status()).as(created.body().toString()).isEqualTo(201);
        final Reply template = client.send("GET", "/api/v1/projects/" + key + "/template", person, null);
        assertThat(template.status()).as(template.body().toString()).isEqualTo(200);
        return TemplateCodec.read(template.body().path("definition").toString(), TemplateCodec.FORMAT.current());
    }

    /**
     * Reads the presets.
     *
     * @param client the client
     * @param query  the query string with its question mark, or empty
     * @param person the person for the test header, or {@code null} for nobody
     * @param preset the preset to return
     * @return that preset's definition
     * @throws IOException if the request fails
     */
    @NotNull
    private static TemplateDefinition listed(@NotNull final ApiClient client,
                                             @NotNull final String query,
                                             @Nullable final UUID person,
                                             @NotNull final Preset preset) throws IOException {
        final Reply list = client.send("GET", "/api/v1/presets" + query, person, null);
        assertThat(list.status()).as(list.body().toString()).isEqualTo(200);
        for (final JsonNode offer : list.body()) {
            if (offer.path("preset").asString().equals(preset.name().toLowerCase(Locale.ROOT))) {
                return TemplateCodec.read(offer.path("definition").toString(), TemplateCodec.FORMAT.current());
            }
        }
        throw new AssertionError("The list lacks " + preset + ": " + list.body());
    }

    @Test
    @DisplayName("the screen language the request names wins over the language a person chose; without one the "
            + "chosen language applies, and each preset is created wholly in the language picked")
    void screenLanguageWins() throws IOException {
        final UUID german = this.member();
        this.choose(german, "de");
        final UUID english = this.member();
        this.choose(english, "en");
        final ApiClient askingEnglish = new ApiClient(this.port).header("Accept-Language", "en-US,en;q=0.9");
        final ApiClient askingGerman = new ApiClient(this.port).header("Accept-Language", "de-DE,de;q=0.9");
        final ApiClient askingFrench = new ApiClient(this.port).header("Accept-Language", "fr-FR,fr;q=0.9");
        final ApiClient silent = new ApiClient(this.port);
        for (final Preset preset : Preset.values()) {
            assertThat(create(askingEnglish, german, preset)).as(preset + " on English screens, German chosen")
                    .isEqualTo(preset.definition(Locale.ENGLISH));
            assertThat(create(askingGerman, english, preset)).as(preset + " on German screens, English chosen")
                    .isEqualTo(preset.definition(Locale.GERMAN));
            assertThat(create(silent, german, preset)).as(preset + " without a header, German chosen")
                    .isEqualTo(preset.definition(Locale.GERMAN));
            assertThat(create(askingFrench, german, preset)).as(preset + " asking in French, German chosen")
                    .isEqualTo(preset.definition(Locale.GERMAN));
        }
    }

    @Test
    @DisplayName("without a chosen language a signed-in creator gets the language the request asks for, English for "
            + "one without texts or without a header")
    void requestLanguage() throws IOException {
        final String username = TestAccounts.member(this.accounts);
        final ApiClient german = new ApiClient(this.port).header("Accept-Language", "de-AT,de;q=0.9,en;q=0.5")
                .signIn(username);
        final ApiClient french = new ApiClient(this.port).header("Accept-Language", "fr-FR,fr;q=0.9").signIn(username);
        final ApiClient silent = new ApiClient(this.port).signIn(username);
        final ApiClient malformed = new ApiClient(this.port).header("Accept-Language", ";;;=").signIn(username);
        for (final Preset preset : Preset.values()) {
            assertThat(create(german, null, preset)).as(preset + " in German").isEqualTo(
                    preset.definition(Locale.GERMAN));
            assertThat(create(french, null, preset)).as(preset + " in French").isEqualTo(
                    preset.definition(Locale.ENGLISH));
            assertThat(create(silent, null, preset)).as(preset + " without a header").isEqualTo(
                    preset.definition(Locale.ENGLISH));
            assertThat(create(malformed, null, preset)).as(preset + " with a broken header").isEqualTo(
                    preset.definition(Locale.ENGLISH));
        }
    }

    @Test
    @DisplayName("the presets list in the language asked for, else in the language a project of the asker would get")
    void list() throws IOException {
        final ApiClient plain = new ApiClient(this.port);
        final ApiClient askingGerman = new ApiClient(this.port).header("Accept-Language", "de");
        final UUID german = this.member();
        this.choose(german, "de");
        for (final Preset preset : Preset.values()) {
            assertThat(listed(plain, "?language=de", null, preset)).isEqualTo(preset.definition(Locale.GERMAN));
            assertThat(listed(askingGerman, "?language=en-US", null, preset)).isEqualTo(preset.definition(
                    Locale.ENGLISH));
            assertThat(listed(plain, "?language=xx", null, preset)).isEqualTo(preset.definition(Locale.ENGLISH));
            assertThat(listed(plain, "", null, preset)).isEqualTo(preset.definition(Locale.ENGLISH));
            assertThat(listed(askingGerman, "", null, preset)).as("signed out, asking in German").isEqualTo(
                    preset.definition(Locale.GERMAN));
            assertThat(listed(plain, "", german, preset)).as("a German person without a header").isEqualTo(
                    preset.definition(Locale.GERMAN));
            assertThat(listed(new ApiClient(this.port).header("Accept-Language", "en"), "", german, preset))
                    .as("a German person on English screens").isEqualTo(preset.definition(Locale.ENGLISH));
        }
    }
}
