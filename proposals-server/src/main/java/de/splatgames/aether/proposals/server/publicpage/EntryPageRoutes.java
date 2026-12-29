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

import de.splatgames.aether.proposals.server.identity.setup.InstanceName;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ClientShell;
import de.splatgames.aether.proposals.server.project.listing.ProjectListing;
import de.splatgames.aether.proposals.server.project.listing.ProjectPage;
import de.splatgames.aether.proposals.server.publicpage.PublicPageWriter.Written;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Answers the start page, the list of projects and the sign-in with the browser application's page, a page for readers
 * without scripts written into it.
 *
 * <p>As with the public pages, a browser that runs scripts starts the application and never shows the written page.
 * Without scripts the page names the instance, lists its public projects as nobody signed in sees them, never a
 * private one, whoever asks, and says that signing in needs scripts; the sign-in leads with that note. The list
 * goes on through {@code /projects?after=}, the key the previous part ended with.
 *
 * <p>No answer is cached and every answer carries status 200; the words follow the browser's
 * {@code Accept-Language}. The canonical link comes from the public address set up for the instance and is left out
 * while none is set.
 *
 * <p>The class is thread-safe; it holds only thread-safe collaborators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class EntryPageRoutes {

    /**
     * The name of the product, shown while the instance has none of its own.
     */
    @NotNull
    private static final String PRODUCT = "Aether Proposals";

    /**
     * A project key to continue the list after: what keys are made of, at most 64 characters.
     */
    @NotNull
    private static final Pattern AFTER = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /**
     * Lists the projects.
     */
    @NotNull
    private final ProjectListing projects;

    /**
     * The instance's name.
     */
    @NotNull
    private final InstanceName name;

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
     * Reads in one snapshot.
     */
    @NotNull
    private final ReadSnapshot snapshot;

    /**
     * Creates the routes.
     *
     * @param projects lists the projects
     * @param name     the instance's name
     * @param writer   writes the pages
     * @param client   the browser application's page
     * @param settings the instance's settings, for its public address
     * @param snapshot reads in one snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    public EntryPageRoutes(@NotNull final ProjectListing projects, @NotNull final InstanceName name,
                           @NotNull final PublicPageWriter writer, @NotNull final ClientShell client,
                           @NotNull final InstanceSettings settings, @NotNull final ReadSnapshot snapshot) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.name = Objects.requireNonNull(name, "name");
        this.writer = Objects.requireNonNull(writer, "writer");
        this.client = Objects.requireNonNull(client, "client");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    /**
     * The route of the entry pages.
     *
     * @return the route, matching a {@code GET} of the start page, the list of projects or the sign-in
     */
    @NotNull
    @Bean
    public RouterFunction<ServerResponse> entryPages() {
        return RouterFunctions.route(request -> HttpMethod.GET.equals(request.method())
                && EntryPage.at(request.requestPath().pathWithinApplication().value()).isPresent(), this::page);
    }

    /**
     * Answers an entry page's address.
     *
     * @param request the request
     * @return the application's page with the entry page in it
     */
    @NotNull
    ServerResponse page(@NotNull final ServerRequest request) {
        final EntryPage page = EntryPage.at(request.requestPath().pathWithinApplication().value()).orElseThrow();
        final PublicPageTexts texts = PublicPageTexts.choose(PublicPageRoutes.languages(request));
        final String instance = this.name.value().filter(value -> !value.isBlank()).orElse(PRODUCT);
        final ProjectPage listed = this.snapshot.read(() -> this.list(after(request)));
        final Written written = this.writer.entry(page, instance, listed.projects(), listed.next(), texts,
                this.settings.publicAddress());
        final String document = new PageShell(this.client.document()).page(texts.language(), written.head(),
                written.content());
        return PublicPageRoutes.html(HttpStatus.OK, document);
    }

    /**
     * Lists the projects nobody signed in may read.
     *
     * @param after the key to continue after, or {@code null} for the start
     * @return one part of the list, from the start if the key is no longer one the list knows
     */
    @NotNull
    private ProjectPage list(@Nullable final String after) {
        try {
            return this.projects.page(null, after, ProjectListing.MAX_PAGE);
        } catch (final ApiException exception) {
            return this.projects.page(null, null, ProjectListing.MAX_PAGE);
        }
    }

    /**
     * Reads the key the list continues after.
     *
     * @param request the request
     * @return the key, or {@code null} if the request names none or names it wrongly
     */
    @Nullable
    private static String after(@NotNull final ServerRequest request) {
        return request.param("after").filter(value -> AFTER.matcher(value).matches()).orElse(null);
    }
}
