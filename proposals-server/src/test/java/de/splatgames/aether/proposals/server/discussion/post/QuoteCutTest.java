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


package de.splatgames.aether.proposals.server.discussion.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * How a whole post is cut to the length of a quote.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuoteCutTest {

    @Test
    @DisplayName("a post that fits is quoted whole, without the white space around it")
    void fits() {
        assertThat(PostService.cut("  Short.\n")).isEqualTo("Short.");
        final String full = "x".repeat(QuotedPost.MAX_EXCERPT);
        assertThat(PostService.cut(full)).isEqualTo(full);
    }

    @Test
    @DisplayName("a long post is cut at a word, marked with an ellipsis, and always fits the stored limit")
    void cutAtWord() {
        final String cut = PostService.cut("word ".repeat(3_000));
        assertThat(cut).endsWith("word…").hasSizeLessThanOrEqualTo(QuotedPost.MAX_EXCERPT);
        final String solid = PostService.cut("y".repeat(9_000));
        assertThat(solid).hasSize(QuotedPost.MAX_EXCERPT).endsWith("…");
    }

    @Test
    @DisplayName("for random long posts, the cut is a prefix of the post, fits the limit and never splits a "
            + "character in two")
    void seeded() {
        final long seed = 2026L;
        final Random random = new Random(seed);
        final String[] pieces = {"a", " ", "\n", "😀", "ß", "word", "\t"};
        for (int run = 0; run < 200; run++) {
            final StringBuilder body = new StringBuilder("start");
            final int length = QuotedPost.MAX_EXCERPT - 50 + random.nextInt(400);
            while (body.length() < length) {
                body.append(pieces[random.nextInt(pieces.length)]);
            }
            final String cut = PostService.cut(body.toString());
            assertThat(cut.length()).as("seed %d run %d", seed, run).isLessThanOrEqualTo(QuotedPost.MAX_EXCERPT);
            final String kept = cut.endsWith("…") && cut.length() < body.toString().strip().length()
                    ? cut.substring(0, cut.length() - 1) : cut;
            assertThat(body.toString().strip()).as("seed %d run %d", seed, run).startsWith(kept);
            assertThat(Character.isHighSurrogate(kept.charAt(kept.length() - 1))).as("seed %d run %d", seed, run)
                    .isFalse();
        }
    }
}
