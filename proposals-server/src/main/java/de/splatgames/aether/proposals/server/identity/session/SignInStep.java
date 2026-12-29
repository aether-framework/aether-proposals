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

package de.splatgames.aether.proposals.server.identity.session;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A sign-in that waits for its second factor, as the API shows it.
 *
 * @param methods     the second factors the account can use: {@code totp}, {@code recovery-code}, {@code passkey}
 * @param username    the account's username
 * @param displayName the account's display name
 * @param expiresAt   until when the second factor is accepted
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(description = "A sign-in that waits for its second factor.")
public record SignInStep(@NotNull @Unmodifiable @Schema(description = "The second factors the account can use: "
                                 + "totp, recovery-code, passkey.") List<String> methods,
                         @NotNull @Schema(description = "The account's username.") String username,
                         @NotNull @Schema(description = "The account's display name.") String displayName,
                         @NotNull @Schema(description = "Until when the second factor is accepted.")
                         Instant expiresAt) {

    /**
     * Checks and copies the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SignInStep {
        methods = List.copyOf(methods);
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }
}
