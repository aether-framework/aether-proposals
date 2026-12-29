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

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An open invitation, as administrators and the owner of its project see it.
 *
 * @param id            the invitation's id
 * @param email         the invited address
 * @param createdBy     the username of the administrator who sent it, or {@code null} if that account is gone
 * @param createdByName the display name of the administrator who sent it, or {@code null} if that account is gone
 * @param createdAt     when it was sent
 * @param expiresAt     until when its link works
 * @param project       the project the person joins on accepting, or {@code null} for an invitation that only
 *                      creates the account
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "An open invitation: neither used, withdrawn nor expired.")
public record Invitation(@NotNull @Schema(description = "The invitation's id.") UUID id,
                         @NotNull @Schema(description = "The invited address.") String email,
                         @Nullable @Schema(description = "The username of the administrator who sent it; null if "
                                 + "that account is gone.", nullable = true) String createdBy,
                         @Nullable @Schema(description = "The display name of the administrator who sent it; null "
                                 + "if that account is gone.", nullable = true) String createdByName,
                         @NotNull @Schema(description = "When it was sent.") Instant createdAt,
                         @NotNull @Schema(description = "Until when its link works.") Instant expiresAt,
                         @Nullable @Schema(description = "The project the person joins, with the role, when they "
                                 + "accept; null for an invitation that only creates the account.", nullable = true)
                         InvitedProject project) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component other than {@code createdBy}, {@code createdByName} or
     *                              {@code project} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Invitation {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }
}
