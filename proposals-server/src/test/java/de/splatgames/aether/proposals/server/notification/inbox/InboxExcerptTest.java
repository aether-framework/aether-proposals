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

package de.splatgames.aether.proposals.server.notification.inbox;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the line an inbox entry quotes of a post.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Inbox excerpt")
final class InboxExcerptTest {

    @Test
    @DisplayName("leaves out quoted lines and joins the rest on one line")
    void dropsQuotes() {
        assertThat(Inbox.excerpt("> You asked\n>   more\n\nYes.\n  Twice.")).isEqualTo("Yes. Twice.");
    }

    @Test
    @DisplayName("quotes nothing of a hidden or empty post, nor of one that only quotes")
    void nothingToQuote() {
        assertThat(Inbox.excerpt(null)).isNull();
        assertThat(Inbox.excerpt("  \n ")).isNull();
        assertThat(Inbox.excerpt("> only a quote")).isNull();
    }

    @Test
    @DisplayName("cuts a long post at a word and marks the cut, and a word longer than the limit within it")
    void cutsAtAWord() {
        final String cut = Inbox.excerpt("word ".repeat(60));
        assertThat(cut).endsWith("word\u2026").hasSizeLessThanOrEqualTo(161);
        assertThat(Inbox.excerpt("x".repeat(200))).isEqualTo("x".repeat(160) + "\u2026");
        assertThat(Inbox.excerpt("y".repeat(160))).isEqualTo("y".repeat(160));
    }

    @Test
    @DisplayName("quotes what the reader sees, not the Markdown marks around it")
    void dropsMarkdownMarks() {
        assertThat(Inbox.excerpt("What happens to events that match **no** arm?"))
                .isEqualTo("What happens to events that match no arm?");
        assertThat(Inbox.excerpt("# Heading\n- one _thing_\n- `code` and [the spec](https://example.org/spec)"))
                .isEqualTo("Heading one thing code and the spec");
        assertThat(Inbox.excerpt("![a tile](https://example.org/t.png) 2 * 3 = 6 and snake_case stays"))
                .isEqualTo("a tile 2 * 3 = 6 and snake_case stays");
        assertThat(Inbox.excerpt("1. first\n2. ~~old~~ new")).isEqualTo("first old new");
    }
}
