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

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An account as stored.
 *
 * @param id            the account's id
 * @param username      the handle: lower case, unique, never changed
 * @param displayName   the name shown to others
 * @param email         the confirmed address in lower case, or {@code null} for none
 * @param passwordHash  the password hash with its format in front, or {@code null} for an account without a password
 * @param role          the role on the instance
 * @param state         whether the account may sign in
 * @param createdAt     when the account was created
 * @param lastSignInAt  when the account last signed in, or {@code null} for never
 * @param version       the optimistic lock of the row
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Account(@NotNull UUID id,
                      @NotNull String username,
                      @NotNull String displayName,
                      @Nullable String email,
                      @Nullable String passwordHash,
                      @NotNull InstanceRole role,
                      @NotNull AccountState state,
                      @NotNull Instant createdAt,
                      @Nullable Instant lastSignInAt,
                      long version) {

    /**
     * Checks the required components.
     *
     * @throws NullPointerException if a required component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Account {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    /**
     * Tells whether the account may sign in.
     *
     * @return {@code true} for an active account
     */
    public boolean active() {
        return this.state == AccountState.ACTIVE;
    }

    /**
     * Tells whether the account is an active administrator of the instance.
     *
     * @return {@code true} for an active account with the administrator role
     */
    public boolean administrator() {
        return this.active() && this.role == InstanceRole.ADMINISTRATOR;
    }

    /**
     * Returns the account without its password hash, so a log line or a debugger never shows it.
     *
     * @return the id, the username, the role and the state
     */
    @NotNull
    @Override
    public String toString() {
        return "Account[" + this.id + ", " + this.username + ", " + this.role + ", " + this.state + "]";
    }
}
