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

package de.splatgames.aether.proposals.server.publicpage;

import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.platform.web.ClientShell;
import de.splatgames.aether.proposals.server.publicpage.PublicPageReader.PageData;
import de.splatgames.aether.proposals.server.publicpage.PublicPageWriter.Written;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Answers the addresses of public pages with the browser application's page, the public page written into it.
 *
 * <p>The addresses are the application's own: a browser that runs scripts starts the application as on any other
 * address and never shows the written page; a browser, a reader or a link preview without scripts reads it. The
 * written page is in the document's {@code <noscript>}, so there is nothing to hydrate and nothing flashes.
 *
 * <p>For each address, in this order:
 * <ul>
 *   <li>a page of a public project is written for everybody, signed in or not, as anybody may read it;</li>
 *   <li>a signed-in person who may read the project, a private one included, gets the application's page alone,
 *       with status 200, and the application draws the page for them;</li>
 *   <li>everybody else gets status 404 with the application's page and a short note, the same document, the same
 *       headers and the same work for a private project as for a missing one, so neither tells the other apart.</li>
 * </ul>
 * No answer is cached: whether an address is a page depends on who asks. The words follow the browser's
 * {@code Accept-Language}; the canonical link and the preview's address come from the public address set up for the
 * instance, never from the request, and are left out while none is set.
 *
 * <p>The pages are no part of the HTTP interface described for programs: they are a functional route, outside the
 * controllers, and answer only {@code GET}. Every other address, the application's other routes included, goes on to
 * the application's files as before.
 *
 * <p>The class is thread-safe; it holds only thread-safe collaborators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class PublicPageRoutes {

    /**
     * A number to list below: up to nine digits without a leading zero.
     */
    @NotNull
    private static final Pattern BELOW = Pattern.compile("[1-9]\\d{0,8}");

    /**
     * Reads what a page shows.
     */
    @NotNull
    private final PublicPageReader reader;

    /**
     * Writes the pages.
     */
    @NotNull
    private final PublicPageWriter writer;

    /**
     * The browser application's page.
     */
    @NotNull
    private final ClientShell client;

    /**
     * The instance's settings, for its public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Who sent the request.
     */
    @NotNull
    private final CurrentActor current;

    /**
     * Creates the routes.
     *
     * @param reader   reads what a page shows
     * @param writer   writes the pages
     * @param client   the browser application's page
     * @param settings the instance's settings, for its public address
     * @param current  who sent the request
     * @throws NullPointerException if an argument is {@code null}
     */
    public PublicPageRoutes(@NotNull final PublicPageReader reader, @NotNull final PublicPageWriter writer,
                            @NotNull final ClientShell client, @NotNull final InstanceSettings settings,
                            @NotNull final CurrentActor current) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.writer = Objects.requireNonNull(writer, "writer");
        this.client = Objects.requireNonNull(client, "client");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.current = Objects.requireNonNull(current, "current");
    }

    /**
     * The route of the public pages.
     *
     * @return the route, matching a {@code GET} of a public page's address
     */
    @NotNull
    @Bean
    public RouterFunction<ServerResponse> publicPages() {
        return RouterFunctions.route(request -> HttpMethod.GET.equals(request.method())
                && PublicRoute.parse(request.requestPath().pathWithinApplication().value()).isPresent(), this::page);
    }

    /**
     * Answers a public page's address.
     *
     * @param request the request
     * @return the page, the application's page alone, or the page of a missing address
     */
    @NotNull
    ServerResponse page(@NotNull final ServerRequest request) {
        final PublicRoute route = PublicRoute.parse(request.requestPath().pathWithinApplication().value())
                .orElseThrow();
        final PublicPageTexts texts = PublicPageTexts.choose(languages(request));
        final PageShell shell = new PageShell(this.client.document());
        final Optional<PageData> data = this.reader.read(route, below(request));
        if (data.isPresent()) {
            final Written written = this.writer.write(route, data.get(), texts, this.settings.publicAddress());
            return html(HttpStatus.OK, shell.page(texts.language(), written.head(), written.content()));
        }
        final Optional<Actor> actor = this.current.current();
        if (actor.isPresent() && this.reader.readable(actor.get(), route)) {
            return html(HttpStatus.OK, shell.plain(texts.language()));
        }
        final Written missing = this.writer.notFound(texts);
        return html(HttpStatus.NOT_FOUND, shell.page(texts.language(), missing.head(), missing.content()));
    }

    /**
     * Reads the languages a browser asks for.
     *
     * @param request the request
     * @return the languages in the order of preference; empty if none or if the header cannot be read
     */
    @NotNull
    static List<Locale.LanguageRange> languages(@NotNull final ServerRequest request) {
        try {
            return request.headers().acceptLanguage();
        } catch (final IllegalArgumentException exception) {
            return List.of();
        }
    }

    /**
     * Reads the number a list starts below.
     *
     * @param request the request
     * @return the number, or {@code null} if the request names none or names it wrongly
     */
    @Nullable
    private static Integer below(@NotNull final ServerRequest request) {
        return request.param("below").filter(value -> BELOW.matcher(value).matches()).map(Integer::valueOf)
                .orElse(null);
    }

    /**
     * Builds an answer with a document.
     *
     * @param status   the status
     * @param document the document
     * @return the answer, never cached, varying with the language and the sign-in
     */
    @NotNull
    static ServerResponse html(@NotNull final HttpStatus status, @NotNull final String document) {
        return ServerResponse.status(status).contentType(new MediaType(MediaType.TEXT_HTML,
                        StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE + ", " + HttpHeaders.COOKIE)
                .body(document);
    }
}
