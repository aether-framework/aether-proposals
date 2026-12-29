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


package de.splatgames.aether.proposals.server.exchange.markdown;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Finds fenced code blocks line by line, the same way the form checkers of proposal repositories do: a line that
 * starts with optional white space and three backticks or three tildes opens a block, and the block ends at the next
 * line that holds the same three characters and nothing else but white space around them. Inside a block nothing is a
 * heading.
 *
 * <p>White space is what Python's {@code str.isspace} calls so, which covers the space separators and the control
 * characters tab, line feed, vertical tab, form feed, carriage return and {@code U+001C} to {@code U+001F}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Fences {

    /**
     * The backtick fence.
     */
    @NotNull
    public static final String BACKTICKS = "```";

    /**
     * The tilde fence.
     */
    @NotNull
    public static final String TILDES = "~~~";

    /**
     * Not to be created: the class has only static methods.
     */
    private Fences() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the fence a line opens.
     *
     * @param line the line, without its line feed
     * @return {@link #BACKTICKS} or {@link #TILDES}, or {@code null} if the line opens no block
     * @throws NullPointerException if {@code line} is {@code null}
     */
    @Nullable
    public static String opening(@NotNull final String line) {
        int index = 0;
        while (index < line.length() && isSpace(line.charAt(index))) {
            index++;
        }
        if (line.startsWith(BACKTICKS, index)) {
            return BACKTICKS;
        }
        return line.startsWith(TILDES, index) ? TILDES : null;
    }

    /**
     * Tells whether a line closes a block opened by a fence.
     *
     * @param line  the line, without its line feed
     * @param fence the fence that opened the block
     * @return whether the line is the fence and white space only
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean closes(@NotNull final String line, @NotNull final String fence) {
        Objects.requireNonNull(fence, "fence");
        return strip(line).equals(fence);
    }

    /**
     * Returns a line without white space at either end.
     *
     * @param line the line
     * @return the stripped line
     */
    @NotNull
    static String strip(@NotNull final String line) {
        int start = 0;
        int end = line.length();
        while (start < end && isSpace(line.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(line.charAt(end - 1))) {
            end--;
        }
        return line.substring(start, end);
    }

    /**
     * Tells whether a character is white space as Python's {@code str.isspace} sees it.
     *
     * @param c the character
     * @return whether it is white space
     */
    static boolean isSpace(final char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\u0085';
    }
}
