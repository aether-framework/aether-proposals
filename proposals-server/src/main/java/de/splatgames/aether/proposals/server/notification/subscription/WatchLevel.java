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
 * How much of an item a person is told about.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum WatchLevel {

    /**
     * Every new post, raised concern and decision, and mentions.
     */
    ALL,

    /**
     * Only mentions of the person and decisions.
     */
    IMPORTANT,

    /**
     * Nothing, not even a mention: the item is muted. A muted item stays muted when the person posts in it again.
     */
    NONE;

    /**
     * Returns the name of the level in the API and the database.
     *
     * @return the name in lower case, such as {@code important}
     */
    @NotNull
    public String code() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Reads a level from its name.
     *
     * @param code the name, such as {@code important}
     * @return the level
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if no level has the name
     */
    @NotNull
    public static WatchLevel fromCode(@NotNull final String code) {
        return valueOf(Objects.requireNonNull(code, "code").toUpperCase(Locale.ROOT));
    }
}
