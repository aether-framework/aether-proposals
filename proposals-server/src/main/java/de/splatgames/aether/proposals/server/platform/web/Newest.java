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

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Bounds the lists an endpoint answers in full, oldest first, such as the versions, the decision trail or the post
 * history: a list longer than {@link #LIMIT} answers with its newest {@code LIMIT} entries, still oldest first, so a
 * response never grows without end while the entries a person looks at stay in it.
 * <pre>{@code
 * return Newest.keep(this.proposals.revisions(actor, key, number));
 * }</pre>
 *
 * <p>The bound belongs to the answer only: the stored lists, the export and the comparisons always see everything.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Newest {

    /**
     * The most entries such a list answers with; the operation descriptions name the same number.
     */
    public static final int LIMIT = 1_000;

    /**
     * Not instantiated.
     */
    private Newest() {
    }

    /**
     * Returns the newest entries of a list ordered oldest first.
     *
     * @param oldestFirst the whole list, oldest first
     * @param <T>         the entry type
     * @return an unmodifiable copy of the last {@link #LIMIT} entries, oldest first; the whole list if it is not longer
     */
    @NotNull
    public static <T> List<T> keep(@NotNull final List<T> oldestFirst) {
        final int size = oldestFirst.size();
        return List.copyOf(size <= LIMIT ? oldestFirst : oldestFirst.subList(size - LIMIT, size));
    }
}
