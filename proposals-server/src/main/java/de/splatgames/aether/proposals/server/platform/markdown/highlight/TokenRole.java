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

import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What a piece of code is, as far as a reader's eye is concerned.
 *
 * <p>The set is small and fixed on purpose: every page draws the same eleven roles in the same colors, whatever the
 * language, so a highlighter maps its own token kinds onto these roles instead of bringing colors of its own. In HTML
 * a role other than {@link #PLAIN} becomes {@code <span class="tok-ROLE">}, where {@code ROLE} is the lower-case name
 * ({@link #cssClass()}); in the JSON of the API it is the same lower-case name ({@link #key()}).
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenSpan
 */
public enum TokenRole {

    /**
     * Text without a role: blanks, line ends and anything the highlighter does not color. It is drawn without a span.
     */
    PLAIN,

    /**
     * A word the language reserves, a directive or a modifier: {@code if}, {@code #include}, {@code read-only}.
     */
    KEYWORD,

    /**
     * A string or other literal text value.
     */
    STRING,

    /**
     * A number, duration, size or other numeric literal.
     */
    NUMBER,

    /**
     * A comment, documentation comments included.
     */
    COMMENT,

    /**
     * The name of a type, or a name that groups others, such as a section.
     */
    TYPE,

    /**
     * A name the text defines or refers to, such as a key.
     */
    NAME,

    /**
     * Brackets, separators and other punctuation.
     */
    PUNCTUATION,

    /**
     * An operator, assignment included.
     */
    OPERATOR,

    /**
     * An annotation or attribute: {@code @Override}, {@code #[deprecated]}.
     */
    ANNOTATION,

    /**
     * A token the language does not accept.
     */
    ERROR;

    /**
     * Returns the name of the role as the API and the style sheets spell it.
     *
     * @return the lower-case name, for example {@code keyword}
     */
    @NotNull
    public String key() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the class of the span that draws the role.
     *
     * @return {@code tok-} followed by {@link #key()}, or {@code null} for {@link #PLAIN}, which is drawn without a
     *         span
     */
    @Nullable
    public String cssClass() {
        return this == PLAIN ? null : "tok-" + this.key();
    }
}
