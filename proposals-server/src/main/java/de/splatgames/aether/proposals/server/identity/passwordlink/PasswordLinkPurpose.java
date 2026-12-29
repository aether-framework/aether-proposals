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

package de.splatgames.aether.proposals.server.identity.passwordlink;

import java.time.Duration;
import org.jetbrains.annotations.NotNull;

/**
 * What a password link is for, with how long it works and the page it opens.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum PasswordLinkPurpose {

    /**
     * Sets a new password for somebody who forgot theirs. Short-lived: whoever reads the mailbox later must not find a
     * working link.
     */
    RESET(Duration.ofHours(1), "/reset-password"),

    /**
     * Signs in once an account an administrator created, which has no way to sign in yet, so it can set a password or
     * add a passkey.
     */
    SET_UP(Duration.ofDays(7), "/set-up-account");

    /**
     * How long a link works.
     */
    @NotNull
    private final Duration lifetime;

    /**
     * The page of the web application the link opens; the token follows after {@code #}.
     */
    @NotNull
    private final String page;

    /**
     * Creates a constant.
     *
     * @param lifetime how long a link works
     * @param page     the page the link opens
     */
    PasswordLinkPurpose(@NotNull final Duration lifetime, @NotNull final String page) {
        this.lifetime = lifetime;
        this.page = page;
    }

    /**
     * Returns how long a link works.
     *
     * @return the lifetime
     */
    @NotNull
    public Duration lifetime() {
        return this.lifetime;
    }

    /**
     * Returns the page the link opens.
     *
     * @return the path, such as {@code /reset-password}
     */
    @NotNull
    public String page() {
        return this.page;
    }
}
