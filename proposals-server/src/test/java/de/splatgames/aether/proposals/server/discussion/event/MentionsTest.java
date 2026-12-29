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

package de.splatgames.aether.proposals.server.discussion.event;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Mentions are read from prose only, never from code, links' targets or mail addresses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MentionsTest {

    @Test
    @DisplayName("names in prose are mentions")
    void prose() {
        assertThat(Mentions.in("Thanks @erik and @anna-lena, see above.")).containsExactlyInAnyOrder("erik",
                "anna-lena");
    }

    @Test
    @DisplayName("code, mail addresses and script attributes are no mentions")
    void notMentions() {
        assertThat(Mentions.in("Write `@name` or\n\n```\n@deprecated\n```\n\nmail me at a@b.de")).isEmpty();
    }

    @Test
    @DisplayName("a single letter is no name")
    void tooShort() {
        assertThat(Mentions.in("@a")).isEmpty();
    }
}
