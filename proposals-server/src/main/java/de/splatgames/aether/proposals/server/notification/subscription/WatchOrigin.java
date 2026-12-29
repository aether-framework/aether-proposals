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

package de.splatgames.aether.proposals.server.notification.subscription;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Why a subscription exists. Only {@link #CHOSEN} rows are set by the person; the others are added for them, and an
 * added row never replaces an existing one, so a person's own choice, muting included, always stays.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum WatchOrigin {

    /**
     * The person chose the level.
     */
    CHOSEN,

    /**
     * The person is an author of the proposal.
     */
    AUTHORED,

    /**
     * The person posted in the discussion.
     */
    POSTED,

    /**
     * The person was mentioned in the discussion.
     */
    MENTIONED,

    /**
     * The person decided the proposal.
     */
    DECIDED,

    /**
     * The person took a position on a version of the proposal.
     */
    POSITIONED,

    /**
     * The person created the project, was named one of its deciders when it was created, or became a member who
     * writes in it; such a person watches the whole project.
     */
    MEMBER;

    /**
     * Returns the name of the origin in the API and the database.
     *
     * @return the name in lower case, such as {@code posted}
     */
    @NotNull
    public String code() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Reads an origin from its name.
     *
     * @param code the name, such as {@code posted}
     * @return the origin
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if no origin has the name
     */
    @NotNull
    public static WatchOrigin fromCode(@NotNull final String code) {
        return valueOf(Objects.requireNonNull(code, "code").toUpperCase(Locale.ROOT));
    }
}
