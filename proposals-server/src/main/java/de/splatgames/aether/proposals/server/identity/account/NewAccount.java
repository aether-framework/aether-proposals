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

package de.splatgames.aether.proposals.server.identity.account;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What {@link Accounts#create(NewAccount)} needs to create an account.
 *
 * @param username     the username as chosen; checked by {@link AccountRules#requireUsername(String)}
 * @param displayName  the display name as chosen
 * @param email        the confirmed address, or {@code null} for none
 * @param password     the password in plain text, or {@code null} for an account without one
 * @param passwordHash a hash made earlier, such as at registration, or {@code null}; used instead of {@code password}
 * @param role         the role on the instance
 * @param how          how the account comes about, for the security log: {@code setup}, {@code registration},
 *                     {@code invitation} or {@code provider}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record NewAccount(@NotNull String username,
                         @NotNull String displayName,
                         @Nullable String email,
                         @Nullable String password,
                         @Nullable String passwordHash,
                         @NotNull InstanceRole role,
                         @NotNull String how) {

    /**
     * Checks the required components.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NewAccount {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(how, "how");
    }

    /**
     * Returns the request without the password, so a log line never shows it.
     *
     * @return the username, the role and how
     */
    @NotNull
    @Override
    public String toString() {
        return "NewAccount[" + this.username + ", " + this.role + ", " + this.how + "]";
    }
}
