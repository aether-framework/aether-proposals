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

package de.splatgames.aether.proposals.server.identity.secondfactor;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One passkey of an account, as the API shows it.
 *
 * @param id         the credential id in URL-safe Base64
 * @param label      the name the person gave it
 * @param createdAt  when it was added, or {@code null} if unknown
 * @param lastUsedAt when it was last used, or {@code null} if never
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "One passkey of an account.")
public record Passkey(@NotNull @Schema(description = "The credential id in URL-safe Base64.") String id,
                      @NotNull @Schema(description = "The name the person gave it.") String label,
                      @Nullable @Schema(description = "When it was added.", nullable = true) Instant createdAt,
                      @Nullable @Schema(description = "When it was last used.", nullable = true) Instant lastUsedAt) {

    /**
     * Checks the required components.
     *
     * @throws NullPointerException if {@code id} or {@code label} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Passkey {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
    }
}
