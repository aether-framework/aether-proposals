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

package de.splatgames.aether.proposals.server.proposal.web;

import de.splatgames.aether.proposals.server.proposal.web.ProposalBodies.CodeBlockView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request and response bodies of the writing aids: the preview of a section text and an author's withdrawal.
 *
 * <p>The class only groups the records; every record is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WritingBodies {

    /**
     * Not to be created: the class only groups records.
     */
    private WritingBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A section text to preview.
     *
     * @param markdown the text in Markdown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "PreviewRequest", description = "A section text to render as a version would show it.")
    public record PreviewBody(
            @Schema(description = "The text in Markdown, at most 200,000 characters.", example = "Some *text*.\n\n"
                    + "```xini\n#xini 1\n[a]\nkey = 1\n```", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String markdown) {
    }

    /**
     * A rendered section text.
     *
     * @param html the text as HTML
     * @param code the colored and checked code blocks of the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Preview", description = "A section text rendered exactly as a published version shows it, with "
            + "its code blocks colored and checked.")
    public record PreviewView(
            @Schema(description = "The text as HTML. Raw HTML in the Markdown is escaped and only http, https and "
                    + "mailto links are kept.") @NotNull String html,
            @Schema(description = "The fenced code blocks of the text in a language the server colors, in the order "
                    + "of the text, with the outcome of their check: a block whose example does not parse names its "
                    + "first problem.") @NotNull List<CodeBlockView> code) {

        /**
         * Copies the blocks.
         *
         * @param html the HTML
         * @param code the blocks
         * @throws NullPointerException if an argument or a block is {@code null}
         */
        public PreviewView {
            code = List.copyOf(code);
        }
    }
}
