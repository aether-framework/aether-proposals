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

package de.splatgames.aether.proposals.server.platform.markdown;

import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightedCode;
import java.util.Objects;
import org.commonmark.node.CustomBlock;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A fenced code block a highlighter took, standing in the parsed text where the block stood.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HighlightedBlockRenderer
 */
final class HighlightedBlock extends CustomBlock {

    /**
     * The block's info string as CommonMark read it, or {@code null} for none.
     */
    @Nullable
    private final String info;

    /**
     * The colored code.
     */
    @NotNull
    private final HighlightedCode code;

    /**
     * Whether the block's text ended with a line break that the colored code leaves out.
     */
    private final boolean lineBreak;

    /**
     * Creates the block.
     *
     * @param info      the block's info string as CommonMark read it, or {@code null} for none
     * @param code      the colored code
     * @param lineBreak whether the block's text ended with a line break that {@code code} leaves out
     * @throws NullPointerException if {@code code} is {@code null}
     */
    HighlightedBlock(@Nullable final String info, @NotNull final HighlightedCode code, final boolean lineBreak) {
        this.info = info;
        this.code = Objects.requireNonNull(code, "code");
        this.lineBreak = lineBreak;
    }

    /**
     * Tells whether the block's text ended with a line break that the colored code leaves out.
     *
     * @return {@code true} if a line break follows the code
     */
    boolean lineBreak() {
        return this.lineBreak;
    }

    /**
     * Returns the block's info string.
     *
     * @return the info string as CommonMark read it, or {@code null} for none
     */
    @Nullable
    String info() {
        return this.info;
    }

    /**
     * Returns the colored code.
     *
     * @return the code
     */
    @NotNull
    HighlightedCode code() {
        return this.code;
    }
}
