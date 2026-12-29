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

package de.splatgames.aether.proposals.server.platform.mail.digest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Sorts waiting notifications into digests: one per recipient, the items oldest first.
 *
 * <p>Recipients are told apart by their key (the address in lower case), so {@code Ada@Example.org} and
 * {@code ada@example.org} get one digest. Its address and language are those of the newest item: the latest the rest
 * of the server knew. Items of the same time are ordered by id, so the result does not depend on the order of the
 * input.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DigestGrouping {

    /**
     * The order of items within a digest.
     */
    @NotNull
    private static final Comparator<DigestItem> OLDEST_FIRST =
            Comparator.comparing(DigestItem::createdAt).thenComparing(DigestItem::id);

    /**
     * Prevents instances; the class has only static methods.
     */
    private DigestGrouping() {
        // Only static methods.
    }

    /**
     * Groups items into digests.
     *
     * @param items the waiting items, in any order
     * @return one group per recipient, sorted by recipient key; empty for no items
     * @throws NullPointerException if {@code items} or one of them is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<DigestGroup> group(@NotNull final List<DigestItem> items) {
        Objects.requireNonNull(items, "items");
        final Map<String, List<DigestItem>> byRecipient = new TreeMap<>();
        for (final DigestItem item : items) {
            Objects.requireNonNull(item, "item");
            byRecipient.computeIfAbsent(item.recipientKey(), key -> new ArrayList<>()).add(item);
        }
        final List<DigestGroup> groups = new ArrayList<>();
        byRecipient.forEach((key, members) -> {
            members.sort(OLDEST_FIRST);
            final DigestItem newest = members.getLast();
            groups.add(new DigestGroup(key, newest.recipient(), newest.language(), members));
        });
        return List.copyOf(groups);
    }
}
