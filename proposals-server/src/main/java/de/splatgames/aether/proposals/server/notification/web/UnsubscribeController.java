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

package de.splatgames.aether.proposals.server.notification.web;

import de.splatgames.aether.proposals.server.notification.mail.NotificationSettings;
import de.splatgames.aether.proposals.server.notification.mail.SettingsStore;
import de.splatgames.aether.proposals.server.notification.mail.UnsubscribeLinks;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.Locale;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * The one-click unsubscribe of notification mails (RFC 8058).
 *
 * <p>Every notification mail carries a link to this endpoint with the person's id and a signature, in the
 * {@code List-Unsubscribe} header and at its foot. A {@code POST} turns the person's notification mails off; mail
 * programs send it when the person clicks "unsubscribe", with neither session nor CSRF token, so the signature is the
 * only proof. A {@code GET}, which a person's browser sends from the link in the mail and which link scanners send on
 * their own, changes nothing and answers with a page whose button sends the {@code POST}. A link with a wrong
 * signature, or the signature of another person, answers 404. The page speaks the person's chosen language, else the
 * browser's, else English.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Unsubscribe", description = "Turns a person's notification mails off from the signed link every "
        + "notification mail carries, without signing in.")
@RestController
public class UnsubscribeController {

    /**
     * The answer for a link that is not valid.
     */
    @NotNull
    private static final String INVALID = "The unsubscribe link is not valid.";

    /**
     * The texts of the page, in {@code notification/unsubscribe*.properties}.
     */
    @NotNull
    private static final String BUNDLE = "notification.unsubscribe";

    /**
     * The languages the page has.
     */
    @NotNull
    private static final Set<String> LANGUAGES = Set.of("en", "de");

    /**
     * The links.
     */
    @NotNull
    private final UnsubscribeLinks links;

    /**
     * The settings.
     */
    @NotNull
    private final SettingsStore settings;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the controller.
     *
     * @param links    the links
     * @param settings the settings
     * @param clock    the clock
     * @throws NullPointerException if an argument is {@code null}
     */
    public UnsubscribeController(@NotNull final UnsubscribeLinks links, @NotNull final SettingsStore settings,
                                 @NotNull final Clock clock) {
        this.links = Objects.requireNonNull(links, "links");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Shows the page that confirms the unsubscribe.
     *
     * @param person the person the link names
     * @param token  the signature
     * @param locale the languages the browser asks for, used if the person chose none the page has
     * @return the page
     */
    @NotNull
    @Operation(summary = "Shows the unsubscribe page", description = "Checks the link and answers with a page whose "
            + "button turns the notification mails off. Changes nothing itself.")
    @ApiResponse(responseCode = "200", description = "The page.", content = @Content(mediaType =
            MediaType.TEXT_HTML_VALUE))
    @ApiResponse(responseCode = "404", description = INVALID)
    @GetMapping(UnsubscribeLinks.PATH)
    public ResponseEntity<String> page(@Parameter(description = "The person the link names.")
                                       @RequestParam(name = "person", required = false) @Nullable final String person,
                                       @Parameter(description = "The signature of the link.")
                                       @RequestParam(name = "token", required = false) @Nullable final String token,
                                       @NotNull final Locale locale) {
        final PersonId checked = this.check(person, token);
        final ResourceBundle texts = this.texts(checked, locale);
        final String action = HtmlUtils.htmlEscape(UnsubscribeLinks.PATH + "?person=" + checked.value() + "&token="
                + token);
        return html(texts, "<p>" + text(texts, "ask") + "</p><form method=\"post\" action=\"" + action
                + "\"><input type=\"hidden\" name=\"List-Unsubscribe\" value=\"One-Click\">"
                + "<button type=\"submit\">" + text(texts, "button") + "</button></form>");
    }

    /**
     * Turns the person's notification mails off.
     *
     * @param person the person the link names
     * @param token  the signature
     * @param locale the languages the browser asks for, used if the person chose none the page has
     * @return a page that says so
     */
    @NotNull
    @Operation(summary = "Unsubscribes", description = "Turns the notification mails of the person the link names "
            + "off; the inbox and the person's other settings stay. Mail programs send this as the one-click "
            + "unsubscribe of RFC 8058, without session or CSRF token. Doing it again changes nothing.")
    @ApiResponse(responseCode = "200", description = "The mails are off.", content = @Content(mediaType =
            MediaType.TEXT_HTML_VALUE))
    @ApiResponse(responseCode = "404", description = INVALID)
    @PostMapping(UnsubscribeLinks.PATH)
    public ResponseEntity<String> unsubscribe(@Parameter(description = "The person the link names.")
                                              @RequestParam(name = "person", required = false)
                                              @Nullable final String person,
                                              @Parameter(description = "The signature of the link.")
                                              @RequestParam(name = "token", required = false)
                                              @Nullable final String token,
                                              @NotNull final Locale locale) {
        final PersonId checked = this.check(person, token);
        this.settings.turnOff(checked, this.clock.instant());
        final ResourceBundle texts = this.texts(checked, locale);
        return html(texts, "<p>" + text(texts, "done") + "</p>");
    }

    /**
     * Returns the texts of the page in the person's language, else the browser's, else English.
     *
     * @param person the person
     * @param locale the languages the browser asks for
     * @return the texts
     */
    @NotNull
    private ResourceBundle texts(@NotNull final PersonId person, @NotNull final Locale locale) {
        final String chosen = this.settings.chosen(person).map(NotificationSettings::language).orElse("");
        final String language = LANGUAGES.contains(chosen) ? chosen
                : LANGUAGES.contains(locale.getLanguage()) ? locale.getLanguage() : "en";
        return ResourceBundle.getBundle(BUNDLE, Locale.of(language), ResourceBundle.Control.getNoFallbackControl(
                ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    /**
     * Returns one text of the page, escaped for HTML.
     *
     * @param texts the texts
     * @param key   the key
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final ResourceBundle texts, @NotNull final String key) {
        return HtmlUtils.htmlEscape(texts.getString(key));
    }

    /**
     * Checks a link.
     *
     * @param person the person the link names, or {@code null}
     * @param token  the signature, or {@code null}
     * @return the person
     * @throws ApiException with status 404 if the link is not valid
     */
    @NotNull
    private PersonId check(@Nullable final String person, @Nullable final String token) {
        final PersonId parsed;
        try {
            parsed = PersonId.parse(Objects.requireNonNullElse(person, ""));
        } catch (final IllegalArgumentException exception) {
            throw ApiException.notFound(INVALID);
        }
        if (!this.links.valid(parsed, token)) {
            throw ApiException.notFound(INVALID);
        }
        return parsed;
    }

    /**
     * Wraps a body into a page.
     *
     * @param texts the texts, for the title and the language
     * @param body  the body, HTML
     * @return the answer
     */
    @NotNull
    private static ResponseEntity<String> html(@NotNull final ResourceBundle texts, @NotNull final String body) {
        final String language = texts.getLocale().getLanguage().isEmpty() ? "en" : texts.getLocale().getLanguage();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .header("Cache-Control", "no-store")
                .body("<!DOCTYPE html><html lang=\"" + language + "\"><head><meta charset=\"utf-8\"><meta "
                        + "name=\"viewport\" content=\"width=device-width\"><title>" + text(texts, "title")
                        + "</title></head><body>" + body + "</body></html>");
    }
}
