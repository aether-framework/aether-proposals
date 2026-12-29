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

package de.splatgames.aether.proposals.server.notification.mail;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * How a person wants mail about notifications.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum EmailMode {

    /**
     * One mail per notification, right after it happened.
     */
    IMMEDIATE,

    /**
     * One digest mail a day with everything still unread; mentions and decisions can come at once as well.
     */
    DAILY,

    /**
     * No mail about notifications; the inbox still has them.
     */
    OFF;

    /**
     * Returns the name of the mode in the API and the database.
     *
     * @return the name in lower case, such as {@code daily}
     */
    @NotNull
    public String code() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Reads a mode from its name.
     *
     * @param code the name, such as {@code daily}
     * @return the mode
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if no mode has the name
     */
    @NotNull
    public static EmailMode fromCode(@NotNull final String code) {
        return valueOf(Objects.requireNonNull(code, "code").toUpperCase(Locale.ROOT));
    }
}
