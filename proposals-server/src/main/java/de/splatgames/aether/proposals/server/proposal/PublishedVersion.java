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


package de.splatgames.aether.proposals.server.proposal;

import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A published version with the proposal it belongs to and the template version it was written for.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param located  the proposal and its project
 * @param revision the version
 * @param template the template version the text was written for, which names and orders its parts
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PublishedVersion(@NotNull Located located,
                               @NotNull Revision revision,
                               @NotNull TemplateDefinition template) {

    /**
     * Checks that no reference is missing.
     *
     * @param located  the proposal
     * @param revision the version
     * @param template the template
     * @throws NullPointerException if an argument is {@code null}
     */
    public PublishedVersion {
        Objects.requireNonNull(located, "located");
        Objects.requireNonNull(revision, "revision");
        Objects.requireNonNull(template, "template");
    }
}
