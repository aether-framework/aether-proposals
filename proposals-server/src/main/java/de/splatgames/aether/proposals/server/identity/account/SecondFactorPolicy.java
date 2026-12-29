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

import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The instance's rule on second factors, which an administrator sets.
 *
 * <p>An account the rule covers that has neither an authenticator app nor a passkey is signed in as usual, but may do
 * nothing except set one up (see {@link AccountRequirements}); it cannot remove its last one either.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum SecondFactorPolicy {

    /**
     * Second factors are each person's choice.
     */
    OFF,

    /**
     * Administrators of the instance need a second factor.
     */
    ADMINISTRATORS,

    /**
     * Every account needs a second factor.
     */
    EVERYONE;

    /**
     * The name of the instance setting that holds the rule.
     */
    @NotNull
    public static final String SETTING = "second-factor.required";

    /**
     * Tells whether the rule covers an account.
     *
     * @param account the account
     * @return {@code true} if the account needs a second factor
     */
    public boolean covers(@NotNull final Account account) {
        return switch (this) {
            case OFF -> false;
            case ADMINISTRATORS -> account.role() == InstanceRole.ADMINISTRATOR;
            case EVERYONE -> true;
        };
    }

    /**
     * Reads a stored rule.
     *
     * @param stored the stored text, or {@code null} if none is stored
     * @return the rule; {@link #OFF} if none or an unknown one is stored
     */
    @NotNull
    public static SecondFactorPolicy parse(@Nullable final String stored) {
        if (stored != null) {
            for (final SecondFactorPolicy policy : values()) {
                if (policy.name().equals(stored.strip().toUpperCase(Locale.ROOT))) {
                    return policy;
                }
            }
        }
        return OFF;
    }
}
