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
 * What changed between two versions of a proposal.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param from     the number of the older version
 * @param to       the number of the newer version
 * @param header   the title, group and header fields whose values differ, in template order (title and group first)
 * @param sections every section of the newer template version in template order, changed or not
 * @param retired  the retired texts that differ, by their retired key
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProposalDiffer
 */
public record ProposalDiff(int from,
                           int to,
                           @NotNull @Unmodifiable List<FieldDiff> header,
                           @NotNull @Unmodifiable List<SectionDiff> sections,
                           @NotNull @Unmodifiable List<SectionDiff> retired) {

    /**
     * Copies the lists.
     *
     * @param from     the older version
     * @param to       the newer version
     * @param header   the changed header values
     * @param sections the sections
     * @param retired  the changed retired texts
     * @throws NullPointerException if a list is {@code null} or holds {@code null}
     */
    public ProposalDiff {
        header = List.copyOf(Objects.requireNonNull(header, "header"));
        sections = List.copyOf(Objects.requireNonNull(sections, "sections"));
        retired = List.copyOf(Objects.requireNonNull(retired, "retired"));
    }
}
