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
 * What a subscription is about. The most specific one decides: a discussion over its proposal over its project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum WatchTarget {

    /**
     * A whole project: every proposal and discussion in it. Its number is always 0.
     */
    PROJECT,

    /**
     * One proposal, by its number, and with it the proposal's discussion.
     */
    PROPOSAL,

    /**
     * One discussion, by its number: a general topic or the discussion of a proposal.
     */
    DISCUSSION;

    /**
     * Returns the name of the target in the API and the database.
     *
     * @return the name in lower case, such as {@code proposal}
     */
    @NotNull
    public String code() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Reads a target from its name.
     *
     * @param code the name, such as {@code proposal}
     * @return the target
     * @throws NullPointerException     if {@code code} is {@code null}
     * @throws IllegalArgumentException if no target has the name
     */
    @NotNull
    public static WatchTarget fromCode(@NotNull final String code) {
        return valueOf(Objects.requireNonNull(code, "code").toUpperCase(Locale.ROOT));
    }

    /**
     * Returns how specific a watch on this target is; the most specific watch that covers a post decides.
     *
     * @return 0 for a project, 1 for a proposal, 2 for a single topic
     */
    public int specificity() {
        return switch (this) {
            case PROJECT -> 0;
            case PROPOSAL -> 1;
            case DISCUSSION -> 2;
        };
    }
}
