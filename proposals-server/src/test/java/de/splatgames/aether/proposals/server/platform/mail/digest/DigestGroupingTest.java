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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks how waiting notifications are sorted into digests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DigestGroupingTest {

    /**
     * A fixed moment the items are placed around.
     */
    @NotNull
    private static final Instant T0 = Instant.parse("2026-12-26T10:00:00Z");

    @Test
    @DisplayName("one digest per recipient regardless of case, oldest first, address and language of the newest item")
    void groups() {
        final DigestItem first = item(1, "Ada@example.org", "en", 10);
        final DigestItem second = item(2, "ada@example.org", "de", 30);
        final DigestItem third = item(3, "bob@example.org", "en", 20);

        final List<DigestGroup> groups = DigestGrouping.group(List.of(second, third, first));

        assertThat(groups).containsExactly(
                new DigestGroup("ada@example.org", "ada@example.org", "de", List.of(first, second)),
                new DigestGroup("bob@example.org", "bob@example.org", "en", List.of(third)));
        assertThat(DigestGrouping.group(List.of())).isEmpty();
    }

    @Test
    @DisplayName("items of the same moment are ordered by id")
    void ties() {
        final DigestItem later = item(9, "ada@example.org", "en", 5);
        final DigestItem earlier = item(4, "ada@example.org", "en", 5);

        assertThat(DigestGrouping.group(List.of(later, earlier)).getFirst().items()).containsExactly(earlier, later);
    }

    @Test
    @DisplayName("seeded: every item lands in exactly one digest of its recipient, whatever the input order")
    void seeded() {
        for (long seed = 1; seed <= 50; seed++) {
            final Random random = new Random(seed);
            final List<DigestItem> items = new ArrayList<>();
            final int count = random.nextInt(40);
            for (int index = 0; index < count; index++) {
                final String who = "p" + random.nextInt(5) + (random.nextBoolean() ? "@EXAMPLE.org" : "@example.org");
                items.add(item(index, who, random.nextBoolean() ? "de" : "en", random.nextInt(10)));
            }
            final List<DigestGroup> groups = DigestGrouping.group(items);
            final List<DigestItem> shuffled = new ArrayList<>(items);
            Collections.shuffle(shuffled, random);

            assertThat(DigestGrouping.group(shuffled)).as("seed " + seed).isEqualTo(groups);
            final Set<UUID> seen = new HashSet<>();
            String previous = "";
            for (final DigestGroup group : groups) {
                assertThat(group.recipientKey()).as("seed " + seed).isGreaterThan(previous);
                previous = group.recipientKey();
                for (int index = 0; index < group.items().size(); index++) {
                    final DigestItem item = group.items().get(index);
                    assertThat(seen.add(item.id())).as("seed " + seed + ", item in two digests").isTrue();
                    if (index > 0) {
                        assertThat(item.createdAt()).isAfterOrEqualTo(group.items().get(index - 1).createdAt());
                    }
                }
                assertThat(group.language()).isEqualTo(group.items().getLast().language());
            }
            assertThat(seen).as("seed " + seed + ", item in no digest").hasSize(items.size());
        }
    }

    @Test
    @DisplayName("a digest without items, or with an item of another recipient, is refused")
    void invalidGroups() {
        assertThatThrownBy(() -> new DigestGroup("a@example.org", "a@example.org", "en", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DigestGroup("a@example.org", "a@example.org", "en",
                List.of(item(1, "b@example.org", "en", 0)))).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Makes an item.
     *
     * @param number  makes the id
     * @param address the recipient
     * @param language the language
     * @param minute  minutes after {@link #T0}
     * @return the item
     */
    @NotNull
    private static DigestItem item(final int number, @NotNull final String address, @NotNull final String language,
                                   final int minute) {
        return new DigestItem(new UUID(0, number), address.toLowerCase(Locale.ROOT), address, language,
                "sample", Map.of("name", "n" + number), T0.plusSeconds(60L * minute));
    }
}
