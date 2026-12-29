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


package de.splatgames.aether.proposals.server.proposal.diff;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A header value that differs between two versions: the title, the group or a header field.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key    {@code title}, {@code group}, or the key of a header field
 * @param name   the label: {@code Title}, {@code Group}, or the field's name in the newer template version
 * @param before the value in the older version, empty if it was not set
 * @param after  the value in the newer version, empty if it is not set
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FieldDiff(@NotNull String key, @NotNull String name, @NotNull String before, @NotNull String after) {

    /**
     * Checks the values.
     *
     * @param key    the key
     * @param name   the label
     * @param before the older value
     * @param after  the newer value
     * @throws NullPointerException if an argument is {@code null}
     */
    public FieldDiff {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
    }
}
