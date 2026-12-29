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

package de.splatgames.aether.proposals.server.identity.passwordlink.web.v1;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The request bodies of the password link controllers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PasswordLinkBodies {

    /**
     * Not instantiable.
     */
    private PasswordLinkBodies() {
        throw new AssertionError("No instances");
    }

    /**
     * A request for a reset link.
     *
     * @param email the address of the account
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A request for a password reset link.")
    public record ResetRequest(@Nullable @Schema(description = "The e-mail address of the account.",
            example = "ada@example.org") String email) {
    }

    /**
     * A new password, set with a reset link.
     *
     * @param token    the token from the link
     * @param password the new password
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A new password, set with a reset link.")
    public record Reset(@Nullable @Schema(description = "The token: the part of the link after #.") String token,
                        @Nullable @Schema(description = "The new password, at least 12 characters, not a common "
                                + "one.") String password) {

        /**
         * Returns the body without its secrets.
         *
         * @return a text for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "Reset[***]";
        }
    }

    /**
     * The token of a set-up link.
     *
     * @param token the token from the link
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The token of a set-up link.")
    public record SetUpToken(@Nullable @Schema(description = "The token: the part of the link after #.")
                             String token) {

        /**
         * Returns the body without the token.
         *
         * @return a text for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "SetUpToken[***]";
        }
    }
}
