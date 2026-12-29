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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that a long list answers with its newest entries, oldest of them first, and that a short one stays whole.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NewestTest {

    @Test
    @DisplayName("a list up to the limit comes back whole and in its order")
    void shortListWhole() {
        final List<Integer> all = IntStream.rangeClosed(1, Newest.LIMIT).boxed().toList();

        assertThat(Newest.keep(all)).isEqualTo(all);
        assertThat(Newest.keep(List.of())).isEmpty();
    }

    @Test
    @DisplayName("a longer list keeps its newest entries, oldest of them first, and drops the oldest")
    void longListNewest() {
        final List<Integer> all = IntStream.rangeClosed(1, Newest.LIMIT + 7).boxed().toList();

        final List<Integer> kept = Newest.keep(all);

        assertThat(kept).hasSize(Newest.LIMIT);
        assertThat(kept.getFirst()).isEqualTo(8);
        assertThat(kept.getLast()).isEqualTo(Newest.LIMIT + 7);
        assertThat(kept).isSorted();
    }

    @Test
    @DisplayName("the kept list does not change when the source changes afterwards")
    void copy() {
        final ArrayList<Integer> source = new ArrayList<>(List.of(1, 2, 3));

        final List<Integer> kept = Newest.keep(source);
        source.add(4);

        assertThat(kept).containsExactly(1, 2, 3);
    }
}
