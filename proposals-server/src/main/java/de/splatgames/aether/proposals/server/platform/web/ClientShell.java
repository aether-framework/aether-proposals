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

package de.splatgames.aether.proposals.server.platform.web;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * The browser application's page, {@value ClientRouteResolver#PAGE}, read once from the static locations, and the
 * hashes of the scripts written into it.
 *
 * <p>The page carries one script of its own, which puts the theme on the page before its first paint; the content
 * security policy admits it by its hash, so no other script written into a page can run. Where the application was
 * not built into the server, as in tests of the server alone, the page is a small stand-in of the same shape: a
 * document with a language, a title and the application's root element, and no script.
 *
 * <p>The class is thread-safe; it holds immutable state read at start.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ClientShell {

    /**
     * The stand-in for a server without the browser application.
     */
    @NotNull
    public static final String STAND_IN = """
            <!doctype html>
            <html lang="en">
              <head>
                <meta charset="UTF-8" />
                <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                <title>Aether Proposals</title>
              </head>
              <body>
                <div id="root"></div>
              </body>
            </html>
            """;

    /**
     * The logger.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ClientShell.class);

    /**
     * A script written into the page, without a source of its own, and its text.
     */
    @NotNull
    private static final Pattern INLINE_SCRIPT = Pattern.compile("<script>([\\s\\S]*?)</script>");

    /**
     * The parts every page must hold: the language, the title and the application's root element.
     */
    @NotNull
    private static final List<Pattern> REQUIRED = List.of(Pattern.compile("<html lang=\"[^\"]*\">"),
            Pattern.compile("<title>[^<]*</title>"), Pattern.compile(Pattern.quote("<div id=\"root\"></div>")));

    /**
     * The page.
     */
    @NotNull
    private final String document;

    /**
     * The hashes of the page's own scripts, as content security policy sources.
     */
    @NotNull
    @Unmodifiable
    private final List<String> scriptHashes;

    /**
     * Reads the page from the first static location that holds it.
     *
     * @param web       the settings of the static files
     * @param resources reads the static locations
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public ClientShell(@NotNull final WebProperties web, @NotNull final ResourceLoader resources) {
        this(read(Objects.requireNonNull(web, "web").getResources().getStaticLocations(),
                Objects.requireNonNull(resources, "resources")));
    }

    /**
     * Takes a page as given.
     *
     * @param document the page; one without a language, a title or the root element is replaced by the stand-in
     * @throws NullPointerException if {@code document} is {@code null}
     */
    public ClientShell(@NotNull final String document) {
        Objects.requireNonNull(document, "document");
        final boolean complete = REQUIRED.stream().allMatch(part -> part.matcher(document).find());
        if (!complete) {
            LOG.warn("The browser application's page lacks its language, title or root element; the server uses a "
                    + "stand-in");
        }
        this.document = complete ? document : STAND_IN;
        this.scriptHashes = hashes(this.document);
    }

    /**
     * Returns the page.
     *
     * @return the page, or the stand-in
     */
    @NotNull
    public String document() {
        return this.document;
    }

    /**
     * Returns the hashes of the scripts written into the page, the way a content security policy names them.
     *
     * @return the sources, such as {@code 'sha256-…'}, in the page's order; empty for the stand-in
     */
    @NotNull
    @Unmodifiable
    public List<String> scriptHashes() {
        return this.scriptHashes;
    }

    /**
     * Reads the page.
     *
     * @param locations the static locations, in order
     * @param resources reads them
     * @return the first page found, or the stand-in
     */
    @NotNull
    private static String read(@NotNull final String[] locations, @NotNull final ResourceLoader resources) {
        for (final String location : locations) {
            final String base = location.endsWith("/") ? location : location + "/";
            final Resource page = resources.getResource(base + ClientRouteResolver.PAGE);
            if (!page.isReadable()) {
                continue;
            }
            try (InputStream in = page.getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (final IOException exception) {
                LOG.warn("The browser application's page at {} could not be read", base, exception);
            }
        }
        return STAND_IN;
    }

    /**
     * Hashes the scripts written into a page.
     *
     * @param document the page
     * @return the sources
     */
    @NotNull
    @Unmodifiable
    private static List<String> hashes(@NotNull final String document) {
        final List<String> found = new ArrayList<>();
        final Matcher script = INLINE_SCRIPT.matcher(document);
        while (script.find()) {
            found.add("'sha256-" + Base64.getEncoder().encodeToString(sha256(script.group(1))) + "'");
        }
        return List.copyOf(found);
    }

    /**
     * Hashes a text.
     *
     * @param text the text
     * @return its SHA-256 over UTF-8
     */
    private static byte @NotNull [] sha256(@NotNull final String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java runtime has SHA-256", exception);
        }
    }
}
