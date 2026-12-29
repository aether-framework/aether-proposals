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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * The content security policy of every answer: what a page of this server may load and run.
 *
 * <p>Everything comes from this server alone, as the product promises: no other server is asked for a script, a
 * style, a font, an image or a connection. Scripts are the application's files and the one script written into its
 * page, admitted by its hash; nothing else runs, so a text that slipped past escaping could still not execute.
 * Styles allow attributes written by the application's code, which positions menus and draws diagrams through them.
 * No page may be framed, no form may send elsewhere, and no {@code <base>} or plugin is accepted.
 *
 * <p>The class is thread-safe; it holds an immutable text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ContentSecurityPolicy {

    /**
     * The policy.
     */
    @NotNull
    private final String directives;

    /**
     * Builds the policy for the application's page.
     *
     * @param shell the application's page, whose scripts the policy admits
     * @throws NullPointerException if {@code shell} is {@code null}
     */
    public ContentSecurityPolicy(@NotNull final ClientShell shell) {
        Objects.requireNonNull(shell, "shell");
        final StringBuilder scripts = new StringBuilder("'self'");
        shell.scriptHashes().forEach(hash -> scripts.append(' ').append(hash));
        this.directives = "default-src 'self'; script-src " + scripts + "; style-src 'self' 'unsafe-inline'; "
                + "img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self'; worker-src 'self' blob:; "
                + "object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'";
    }

    /**
     * Returns the policy as the header carries it.
     *
     * @return the directives
     */
    @NotNull
    public String directives() {
        return this.directives;
    }
}
