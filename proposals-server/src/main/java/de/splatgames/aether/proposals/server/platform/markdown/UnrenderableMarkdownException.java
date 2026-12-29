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

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Markdown that cannot be turned into HTML: it would become too large, or the parser fails on it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MarkdownRenderer
 */
public final class UnrenderableMarkdownException extends RuntimeException {

    /**
     * The serialization version of the exception.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what went wrong, without the text itself
     * @param cause   the failure of the parser, or {@code null}
     */
    public UnrenderableMarkdownException(@NotNull final String message, @Nullable final Throwable cause) {
        super(message, cause);
    }
}
