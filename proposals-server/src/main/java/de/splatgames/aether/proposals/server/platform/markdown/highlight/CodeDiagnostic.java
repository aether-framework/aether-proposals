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

package de.splatgames.aether.proposals.server.platform.markdown.highlight;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A problem a language check found in a code block: where it is and what it says.
 *
 * @param line    the line of the block the problem is on, from 1
 * @param column  the column on that line, from 1, counted in characters (code points)
 * @param code    the language's identifier of the problem, for example {@code XINI1010}, or {@code null} if it has
 *                none
 * @param message what is wrong, in English, one line, as the language's own tools say it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Highlighting
 */
public record CodeDiagnostic(int line, int column, @Nullable String code, @NotNull String message) {

    /**
     * Checks the position and the message.
     *
     * @param line    the line of the block the problem is on, from 1
     * @param column  the column on that line, from 1, counted in characters (code points)
     * @param code    the language's identifier of the problem, for example {@code XINI1010}, or {@code null} if it has
     *                none
     * @param message what is wrong, in English, one line, as the language's own tools say it
     * @throws NullPointerException     if {@code message} is {@code null}
     * @throws IllegalArgumentException if {@code line} or {@code column} is less than 1
     */
    public CodeDiagnostic {
        Objects.requireNonNull(message, "message");
        if (line < 1 || column < 1) {
            throw new IllegalArgumentException("Lines and columns count from 1, not " + line + ":" + column);
        }
    }
}
