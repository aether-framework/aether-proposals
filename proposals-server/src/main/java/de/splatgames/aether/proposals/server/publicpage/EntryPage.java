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

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * An address where a reader without scripts arrives before any project: the start page, the list of projects and the
 * sign-in. The server draws each as a page that names the instance and lists its public projects, so none of them is
 * blank without scripts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum EntryPage {

    /**
     * The start page, {@code /}.
     */
    START("/"),

    /**
     * The list of projects, {@code /projects}.
     */
    PROJECTS("/projects"),

    /**
     * The sign-in, {@code /sign-in}, which leads with the note that signing in needs scripts.
     */
    SIGN_IN("/sign-in");

    /**
     * The page's address.
     */
    @NotNull
    private final String path;

    /**
     * Creates a page.
     *
     * @param path the page's address
     */
    EntryPage(@NotNull final String path) {
        this.path = path;
    }

    /**
     * Returns the page's address, the one its canonical link names.
     *
     * @return the path, starting with {@code /}
     */
    @NotNull
    String path() {
        return this.path;
    }

    /**
     * Finds the page at an address.
     *
     * @param path the path of the request
     * @return the page, or empty if the address is none of them
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    static Optional<EntryPage> at(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return Arrays.stream(values()).filter(page -> page.path.equals(path)).findFirst();
    }
}
