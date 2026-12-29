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

package de.splatgames.aether.proposals.server.discussion.anchor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The approximate search finds a passage with few edits and refuses one with too many.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ApproximateMatchTest {

    @Test
    @DisplayName("a passage with one changed word is found with its new words")
    void oneWord() {
        final String text = "Before. The stage of each member is stated. After.";
        final ApproximateMatch match = ApproximateMatch.find("The stage of every member is stated.", text, 0,
                text.length(), 5, 8);
        assertThat(match).isNotNull();
        assertThat(text.substring(match.start(), match.end())).isEqualTo("The stage of each member is stated.");
    }

    @Test
    @DisplayName("a passage beyond the error bound is not found")
    void tooFar() {
        final String text = "Something else entirely, nothing alike.";
        assertThat(ApproximateMatch.find("The stage of every member is stated.", text, 0, text.length(), 5, 0))
                .isNull();
    }

    @Test
    @DisplayName("likeness is one for equal texts and lower for different ones")
    void likeness() {
        assertThat(ApproximateMatch.likeness("abc", "abc")).isEqualTo(1.0);
        assertThat(ApproximateMatch.likeness("abc", "xyz")).isLessThan(0.5);
    }
}
