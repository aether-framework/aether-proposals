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


package de.splatgames.aether.proposals.server.proposal.diff;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What changed in one section between two versions.
 *
 * <p>The status is {@link ChangeStatus#CHANGED} whenever the source differs, also when only blank lines between blocks
 * changed; then every block is unchanged. An unchanged section lists its blocks as unchanged, so a reader can show the
 * whole section.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param key    the section key
 * @param title  the section title in the newer template version, or the key for a retired section
 * @param status what happened to the section: added and removed mean it was empty in one of the versions
 * @param blocks its blocks in order, the older and newer ones interleaved where they were replaced
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SectionDiff(@NotNull String key,
                          @NotNull String title,
                          @NotNull ChangeStatus status,
                          @NotNull @Unmodifiable List<BlockChange> blocks) {

    /**
     * Checks the values and copies the blocks.
     *
     * @param key    the key
     * @param title  the title
     * @param status the status
     * @param blocks the blocks
     * @throws NullPointerException if an argument is {@code null} or {@code blocks} holds {@code null}
     */
    public SectionDiff {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(status, "status");
        blocks = List.copyOf(blocks);
    }
}
