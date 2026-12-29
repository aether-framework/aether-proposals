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

package de.splatgames.aether.proposals.server.identity.secret;

import de.splatgames.aether.proposals.server.platform.security.SecretKeys;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Seals and opens the secrets the accounts store (authenticator secrets, client secrets of sign-in providers), with
 * AES-256-GCM under a key derived from the server's secret key.
 *
 * <h2>The key</h2>
 * The key is derived by {@link SecretKeys} with the label {@value #DERIVATION}, so these secrets and every other use
 * of the server's secret key never share a key, and there is one key story: {@code PROPOSALS_SECRET_KEY} is required
 * at start, and values sealed with a key listed in {@code PROPOSALS_OLD_SECRET_KEYS} still open. New values are always
 * sealed with the current key.
 *
 * <h2>Format</h2>
 * A sealed value is {@code v1.} followed by the URL-safe Base64 of a 12-byte random nonce and the ciphertext with its
 * 16-byte tag. The purpose, such as {@code totp:<account id>}, is bound as additional data: a sealed value copied to
 * another row or another purpose does not open.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SecretCipher {

    /**
     * The derivation label of the key, which never changes.
     */
    @NotNull
    public static final String DERIVATION = "account secrets";

    /**
     * The prefix of every sealed value of the current format.
     */
    @NotNull
    private static final String VERSION = "v1.";

    /**
     * The transformation.
     */
    @NotNull
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    /**
     * The length of the random nonce in bytes.
     */
    private static final int NONCE_BYTES = 12;

    /**
     * The length of the authentication tag in bits.
     */
    private static final int TAG_BITS = 128;

    /**
     * The source of nonces.
     */
    @NotNull
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * The key new values are sealed with.
     */
    @NotNull
    private final SecretKeySpec current;

    /**
     * Every key a value may be sealed with, the current one first.
     */
    @NotNull
    private final List<SecretKeySpec> readable;

    /**
     * Creates the cipher.
     *
     * @param keys the server's secret keys
     * @throws NullPointerException if {@code keys} is {@code null}
     */
    public SecretCipher(@NotNull final SecretKeys keys) {
        Objects.requireNonNull(keys, "keys");
        this.current = new SecretKeySpec(keys.derive(DERIVATION), "AES");
        this.readable = keys.deriveAll(DERIVATION).stream().map(key -> new SecretKeySpec(key, "AES")).toList();
    }

    /**
     * Seals a secret for one purpose.
     *
     * @param purpose what the secret is for, bound to the sealed value; the same text opens it
     * @param secret  the secret
     * @return the sealed value, starting with {@code v1.}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public String seal(@NotNull final String purpose, @NotNull final String secret) {
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(secret, "secret");
        final byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        try {
            final Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, this.current, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            final byte[] sealed = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            final byte[] whole = new byte[NONCE_BYTES + sealed.length];
            System.arraycopy(nonce, 0, whole, 0, NONCE_BYTES);
            System.arraycopy(sealed, 0, whole, NONCE_BYTES, sealed.length);
            return VERSION + Base64.getUrlEncoder().withoutPadding().encodeToString(whole);
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("AES-GCM is required by every Java runtime", exception);
        }
    }

    /**
     * Opens a sealed secret, with the current key or an old one.
     *
     * @param purpose the purpose it was sealed for
     * @param sealed  the sealed value
     * @return the secret
     * @throws NullPointerException  if an argument is {@code null}
     * @throws IllegalStateException if the value has an unknown format, was altered, belongs to another purpose, or was
     *                               sealed with a key the server does not have
     */
    @NotNull
    public String open(@NotNull final String purpose, @NotNull final String sealed) {
        Objects.requireNonNull(purpose, "purpose");
        if (!Objects.requireNonNull(sealed, "sealed").startsWith(VERSION)) {
            throw new IllegalStateException("A stored secret has an unknown format");
        }
        final byte[] whole;
        try {
            whole = Base64.getUrlDecoder().decode(sealed.substring(VERSION.length()));
        } catch (final IllegalArgumentException exception) {
            throw new IllegalStateException("A stored secret is no Base64");
        }
        if (whole.length <= NONCE_BYTES) {
            throw new IllegalStateException("A stored secret is cut off");
        }
        for (final SecretKeySpec key : this.readable) {
            final String secret = openWith(key, purpose, whole);
            if (secret != null) {
                return secret;
            }
        }
        throw new IllegalStateException("A stored secret cannot be opened with the server's secret keys; the key "
                + "changed without PROPOSALS_OLD_SECRET_KEYS or the value was altered. Enter the secret again.");
    }

    /**
     * Opens a sealed value with one key.
     *
     * @param key     the key
     * @param purpose the purpose it was sealed for
     * @param whole   the nonce followed by the ciphertext and its tag
     * @return the secret, or {@code null} if the key, the purpose or the value does not match
     */
    @Nullable
    private static String openWith(@NotNull final SecretKeySpec key,
                                   @NotNull final String purpose,
                                   @NotNull final byte[] whole) {
        try {
            final Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, whole, 0, NONCE_BYTES));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(whole, NONCE_BYTES, whole.length - NONCE_BYTES), StandardCharsets.UTF_8);
        } catch (final AEADBadTagException mismatch) {
            return null;
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("AES-GCM is required by every Java runtime", exception);
        }
    }
}
