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

package de.splatgames.aether.proposals.server.identity.securitylog;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One entry of the security log as the API sends it.
 *
 * @param id         the entry's number; later entries have higher numbers
 * @param occurredAt when it happened
 * @param kind       what happened
 * @param actor      the username of the account that acted, or {@code null} for nobody known (a failed sign-in of an
 *                   unknown name, the server itself)
 * @param subject    the username of the account it happened to, or {@code null}
 * @param address    the address of the request, or {@code null} for work of the server itself
 * @param userAgent  the {@code User-Agent} of the request, cut to 256 characters, or {@code null}
 * @param details    further short texts by name, never a secret
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "One entry of the security log.")
public record SecurityEvent(@Schema(description = "The entry's number; later entries have higher numbers.")
                            long id,
                            @NotNull @Schema(description = "When it happened.") Instant occurredAt,
                            @NotNull @Schema(description = "What happened.") SecurityEventKind kind,
                            @Nullable @Schema(description = "The username of the account that acted; absent for "
                                    + "nobody known.", nullable = true) String actor,
                            @Nullable @Schema(description = "The username of the account it happened to.",
                                    nullable = true) String subject,
                            @Nullable @Schema(description = "The address of the request.", nullable = true)
                            String address,
                            @Nullable @Schema(description = "The User-Agent of the request, at most 256 characters.",
                                    nullable = true) String userAgent,
                            @NotNull @Unmodifiable @Schema(description = "Further short texts by name.")
                            Map<String, String> details) {

    /**
     * Checks the required components and copies the details.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SecurityEvent {
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(kind, "kind");
        details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    /**
     * Returns the entry as an account sees it in its own log: where another person acted from stays with that person.
     *
     * <p>The address and the user agent stay only on entries the account itself acted on; on entries another account
     * or nobody known acted on, such as a role change by an administrator or a failed sign-in by a stranger, they are
     * left out.
     *
     * @param username the username of the account reading its own log
     * @return this entry, or a copy without address and user agent
     * @throws NullPointerException if {@code username} is {@code null}
     */
    @NotNull
    public SecurityEvent seenBy(@NotNull final String username) {
        Objects.requireNonNull(username, "username");
        if (username.equals(this.actor) || (this.address == null && this.userAgent == null)) {
            return this;
        }
        return new SecurityEvent(this.id, this.occurredAt, this.kind, this.actor, this.subject, null, null,
                this.details);
    }
}
