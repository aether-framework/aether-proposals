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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The secret tokens of confirmation and invitation links: 256 random bits in URL-safe Base64, of which only the
 * SHA-256 hash is stored.
 *
 * <p>A token has enough entropy that a fast hash suffices: guessing one is out of reach, and the stored hash is no use
 * to whoever reads the database.
 *
 * <h2>Thread safety</h2>
 * Stateless and safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LinkTokens {

    /**
     * The random bytes of a token.
     */
    public static final int BYTES = 32;

    /**
     * The source of tokens.
     */
    @NotNull
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Not instantiable.
     */
    private LinkTokens() {
        throw new AssertionError("No instances");
    }

    /**
     * Makes a new token.
     *
     * @return 43 characters of URL-safe Base64
     */
    @NotNull
    public static String newToken() {
        final byte[] bytes = new byte[BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Returns the stored form of a token.
     *
     * @param token the token as sent, or {@code null}
     * @return the SHA-256 of the stripped token in lower-case hex, 64 characters
     */
    @NotNull
    public static String hash(@Nullable final String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((token == null ? "" : token.strip()).getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", exception);
        }
    }
}
