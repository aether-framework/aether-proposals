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

package de.splatgames.aether.proposals.server.platform.mail.template;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A mail written out from its template, ready to be put into a message.
 *
 * @param language the tag of the language it was written in, one that has texts
 * @param subject  the subject, a single line without control characters
 * @param plain    the text for mail programs that show no HTML, lines ending in LF
 * @param html     the same text as a whole HTML document, every value escaped
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RenderedMail(@NotNull String language, @NotNull String subject, @NotNull String plain,
                           @NotNull String html) {

    /**
     * Checks the components.
     *
     * @param language the tag of the language it was written in, one that has texts
     * @param subject  the subject, a single line without control characters
     * @param plain    the text for mail programs that show no HTML, lines ending in LF
     * @param html     the same text as a whole HTML document, every value escaped
     * @throws NullPointerException if a component is {@code null}
     */
    public RenderedMail {
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(plain, "plain");
        Objects.requireNonNull(html, "html");
    }
}
