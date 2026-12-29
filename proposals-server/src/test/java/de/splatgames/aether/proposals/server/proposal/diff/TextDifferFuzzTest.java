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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

/**
 * Feeds arbitrary pairs of texts to the differ and checks its contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextDifferFuzzTest {

    /**
     * The longest text one invocation compares.
     */
    private static final int MAX_CHARS = 4_000;

    @FuzzTest(maxDuration = "2m")
    void segmentsAlwaysRebuildBothTexts(@NotNull final FuzzedDataProvider data) {
        final String before = data.consumeString(MAX_CHARS);
        final String after = data.consumeRemainingAsString();
        final String bounded = after.length() <= MAX_CHARS ? after : after.substring(0, MAX_CHARS);

        TextDifferTest.assertContract(before, bounded, TextDiffer.diff(before, bounded));
    }
}
