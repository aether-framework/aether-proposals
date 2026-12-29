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

package de.splatgames.aether.proposals.server.publicpage;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Feeds the reading of public page addresses arbitrary paths: it must never throw, and every page it finds must write
 * an address that reads back as the same page.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PublicRouteFuzzTest {

    /**
     * The most input one run uses.
     */
    private static final int MAX_BYTES = 1_024;

    /**
     * Reads a fuzzed path and checks the round trip.
     *
     * @param data the fuzzed bytes
     */
    @FuzzTest(maxDuration = "2m")
    void pagesReadBack(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String path = new String(bounded, StandardCharsets.UTF_8);
        for (final String candidate : new String[] {path, "/p/" + path}) {
            final Optional<PublicRoute> route = PublicRoute.parse(candidate);
            if (route.isPresent()) {
                assertThat(route.get().project()).isNotEmpty();
                assertThat(PublicRoute.parse(route.get().path())).contains(route.get());
            }
        }
    }
}
