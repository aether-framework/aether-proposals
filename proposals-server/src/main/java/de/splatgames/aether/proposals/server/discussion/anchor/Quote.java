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

package de.splatgames.aether.proposals.server.discussion.anchor;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A passage a person quotes when writing a post: what the client sends, before the server places it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param section  the key of the section, as the proposal shows it now
 * @param revision the number of the version quoted from
 * @param text     the quoted words as that version holds them; white space may differ
 * @param start    where the client saw the passage start in the section text, or {@code null}; used to choose among
 *                 several places with the same words
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnchorMapper#place(String, String, int, Quote)
 */
public record Quote(@NotNull String section, int revision, @NotNull String text, @Nullable Integer start) {

    /**
     * Checks the values.
     *
     * @param section  the key of the section, as the proposal shows it now
     * @param revision the number of the version quoted from
     * @param text     the quoted words as that version holds them; white space may differ
     * @param start    where the client saw the passage start in the section text, or {@code null}; used to choose among
     *                 several places with the same words
     * @throws NullPointerException if a required argument is {@code null}
     */
    public Quote {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(text, "text");
    }
}
