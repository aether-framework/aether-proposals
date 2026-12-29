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

package de.splatgames.aether.proposals.server.identity.registration;

import de.splatgames.aether.proposals.server.project.MemberRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The project an invitation brings the person into, and the role they get there.
 *
 * @param key  the project key
 * @param name the project's name
 * @param role the role the person gets on accepting
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "The project an invitation brings the person into, with the role they get there.")
public record InvitedProject(@NotNull @Schema(description = "The project key.", example = "xini") String key,
                             @NotNull @Schema(description = "The project's name.", example = "XINI") String name,
                             @NotNull @Schema(description = "The role the person gets on accepting: member writes, "
                                     + "reader only reads.") MemberRole role) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public InvitedProject {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(role, "role");
    }
}
