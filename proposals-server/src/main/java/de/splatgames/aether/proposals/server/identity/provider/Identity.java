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

package de.splatgames.aether.proposals.server.identity.provider;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An account's identity at a sign-in provider.
 *
 * @param id          the row's id
 * @param accountId   the account
 * @param providerId  the provider
 * @param issuer      the provider's issuer when it was connected
 * @param subject     the person's id at the provider
 * @param shownName   the name or address the provider gave last, to tell identities apart, or {@code null}
 * @param connectedAt when it was connected
 * @param lastUsedAt  when it was last used to sign in, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Identity(@NotNull UUID id,
                       @NotNull UUID accountId,
                       @NotNull UUID providerId,
                       @NotNull String issuer,
                       @NotNull String subject,
                       @Nullable String shownName,
                       @NotNull Instant connectedAt,
                       @Nullable Instant lastUsedAt) {

    /**
     * Checks the required components.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Identity {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(providerId, "providerId");
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(connectedAt, "connectedAt");
    }
}
