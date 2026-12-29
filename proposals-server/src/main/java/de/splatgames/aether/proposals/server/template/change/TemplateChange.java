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


package de.splatgames.aether.proposals.server.template.change;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One change from the previous template version to the next, as the owner states it.
 *
 * <p>Instances are immutable and thread-safe. Whether a change fits the two versions is checked by
 * {@link TemplateEvolution}.
 *
 * @param kind what the change does
 * @param from the key in the previous version
 * @param to   the key in the next version for a rename; {@code null} for a retirement
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TemplateChange(@NotNull ChangeKind kind, @NotNull String from, @Nullable String to) {

    /**
     * Checks that the kind and the key are given.
     *
     * @param kind what the change does
     * @param from the key in the previous version
     * @param to   the key in the next version, or {@code null}
     * @throws NullPointerException if {@code kind} or {@code from} is {@code null}
     */
    public TemplateChange {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(from, "from");
    }

    /**
     * Returns a rename.
     *
     * @param kind one of the rename kinds
     * @param from the old key
     * @param to   the new key
     * @return the change
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code kind} is no rename
     */
    @NotNull
    public static TemplateChange rename(@NotNull final ChangeKind kind,
                                        @NotNull final String from,
                                        @NotNull final String to) {
        if (!kind.renames()) {
            throw new IllegalArgumentException(kind + " is no rename");
        }
        return new TemplateChange(kind, from, Objects.requireNonNull(to, "to"));
    }

    /**
     * Returns a retirement.
     *
     * @param kind one of the retire kinds
     * @param from the key that is retired
     * @return the change
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code kind} is a rename
     */
    @NotNull
    public static TemplateChange retire(@NotNull final ChangeKind kind, @NotNull final String from) {
        if (kind.renames()) {
            throw new IllegalArgumentException(kind + " is a rename, not a retirement");
        }
        return new TemplateChange(kind, from, null);
    }
}
