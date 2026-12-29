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

import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.exchange.format.NamePattern;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Everything that decides how one project's proposal files look: its exchange format, its current template, and its
 * number prefix and width.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param format   the exchange format, already checked against the template
 * @param template the project's current template
 * @param prefix   the number prefix, such as {@code XIP}
 * @param width    the number width, such as {@code 4}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FileLayout(@NotNull ExchangeFormat format,
                         @NotNull TemplateDefinition template,
                         @NotNull String prefix,
                         int width) {

    /**
     * Checks the values.
     *
     * @param format   the exchange format, already checked against the template
     * @param template the project's current template
     * @param prefix   the number prefix, such as {@code XIP}
     * @param width    the number width, such as {@code 4}
     * @throws NullPointerException     if a reference is {@code null}
     * @throws IllegalArgumentException if {@code width} is below 1
     */
    public FileLayout {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(prefix, "prefix");
        if (width < 1) {
            throw new IllegalArgumentException("The number width must be at least 1, not " + width);
        }
    }

    /**
     * Returns a number as the files write it.
     *
     * @param number the number
     * @return the number with leading zeros up to the width, such as {@code 0007}
     */
    @NotNull
    public String number(final int number) {
        return String.format(Locale.ROOT, "%0" + this.width + "d", number);
    }

    /**
     * Returns the file name of a proposal.
     *
     * @param number the number
     * @param title  the title
     * @return the name, such as {@code XIP-0007-mutating-methods.md}
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    public String fileName(final int number, @NotNull final String title) {
        return NamePattern.parse(this.format.fileName()).render(Map.of(NamePattern.PREFIX, this.prefix,
                NamePattern.NUMBER, this.number(number), NamePattern.SLUG, NamePattern.slug(title)));
    }

    /**
     * Returns the first line of a proposal file.
     *
     * @param number the number
     * @param title  the title
     * @return the line without its line feed, such as {@code # XIP-0007: Mutating methods}
     * @throws NullPointerException if {@code title} is {@code null}
     */
    @NotNull
    public String titleLine(final int number, @NotNull final String title) {
        return NamePattern.parse(this.format.titleLine()).render(Map.of(NamePattern.PREFIX, this.prefix,
                NamePattern.NUMBER, this.number(number), NamePattern.TITLE, Objects.requireNonNull(title,
                        "title")));
    }

    /**
     * Returns the literal start of every proposal file name, by which files of an upload are told apart.
     *
     * @return the start, such as {@code XIP-}; empty if the name starts with the number
     */
    @NotNull
    public String fileNameStart() {
        return NamePattern.parse(this.format.fileName()).literalStart(this.prefix);
    }
}
