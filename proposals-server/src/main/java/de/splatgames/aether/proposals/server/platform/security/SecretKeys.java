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

package de.splatgames.aether.proposals.server.platform.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The keys of the server, all derived from the one secret of the configuration, {@code proposals.secret-key}
 * ({@code PROPOSALS_SECRET_KEY}): one key for each purpose, so what is made with one is worth nothing for another.
 *
 * <h2>Format</h2>
 * At least 32 random bytes in Base64, made for example with {@code openssl rand -base64 32}. The server does not start
 * without it, on any machine: what is encrypted with it, such as mails waiting to be sent, must still open after a
 * restart. {@link SecretKeyCheck} makes sure the key is the one the database was set up with.
 *
 * <h2>Changing the key</h2>
 * The keys used before go into {@code proposals.old-secret-keys} ({@code PROPOSALS_OLD_SECRET_KEYS}), separated by
 * commas. They are only read with ({@link #deriveAll(String)}); everything new is written with the current key
 * ({@link #derive(String)}).
 *
 * <h2>Thread safety</h2>
 * Immutable after construction; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class SecretKeys {

    /**
     * The algorithm that derives the keys.
     */
    @NotNull
    private static final String ALGORITHM = "HmacSHA256";

    /**
     * The fewest bytes of a key.
     */
    public static final int LENGTH = 32;

    /**
     * The current key, then the old ones; everything is derived from these.
     */
    @NotNull
    @Unmodifiable
    private final List<SecretKeySpec> masters;

    /**
     * Creates the keys from the configuration; Spring instantiates it while scanning components.
     *
     * @param configured at least {@value #LENGTH} random bytes in Base64
     * @param old        earlier keys in the same format, separated by commas; an empty text for none
     * @throws IllegalStateException    if the key is missing
     * @throws IllegalArgumentException if a key is not Base64 or shorter than {@value #LENGTH} bytes
     * @throws NullPointerException     if an argument is {@code null}
     */
    @Autowired
    public SecretKeys(@Value("${proposals.secret-key:}") @NotNull final String configured,
                      @Value("${proposals.old-secret-keys:}") @NotNull final String old) {
        Objects.requireNonNull(configured, "configured");
        Objects.requireNonNull(old, "old");
        if (configured.isBlank()) {
            throw new IllegalStateException("proposals.secret-key (PROPOSALS_SECRET_KEY) is missing. Make one with "
                    + "\"openssl rand -base64 32\", give it to the server and keep it: mails waiting to be sent are "
                    + "encrypted with it.");
        }
        final List<SecretKeySpec> keys = new ArrayList<>();
        keys.add(new SecretKeySpec(bytes(configured.strip(), "proposals.secret-key"), ALGORITHM));
        int number = 0;
        for (final String entry : old.split(",", -1)) {
            number++;
            if (!entry.isBlank()) {
                keys.add(new SecretKeySpec(bytes(entry.strip(), "entry " + number + " of proposals.old-secret-keys"),
                        ALGORITHM));
            }
        }
        this.masters = List.copyOf(keys);
    }

    /**
     * Creates the keys from one configured key without old ones, for code outside the server such as tests.
     *
     * @param configured at least {@value #LENGTH} random bytes in Base64
     * @throws IllegalStateException    if the key is empty
     * @throws IllegalArgumentException if the key is not Base64 or shorter than {@value #LENGTH} bytes
     * @throws NullPointerException     if {@code configured} is {@code null}
     */
    public SecretKeys(@NotNull final String configured) {
        this(configured, "");
    }

    /**
     * Returns the current key for one purpose; everything new is written with it.
     *
     * @param purpose what the key is for, such as {@code "mail values"}; another purpose gives an unrelated key
     * @return 32 bytes, the same for as long as the configured key is
     * @throws NullPointerException if {@code purpose} is {@code null}
     */
    public byte @NotNull [] derive(@NotNull final String purpose) {
        return derive(this.masters.getFirst(), Objects.requireNonNull(purpose, "purpose"));
    }

    /**
     * Returns the keys for one purpose that may open what was written: the current one first, then those of the old
     * keys in their configured order.
     *
     * @param purpose what the keys are for
     * @return at least one key of 32 bytes
     * @throws NullPointerException if {@code purpose} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<byte[]> deriveAll(@NotNull final String purpose) {
        Objects.requireNonNull(purpose, "purpose");
        final List<byte[]> derived = new ArrayList<>(this.masters.size());
        for (final SecretKeySpec master : this.masters) {
            derived.add(derive(master, purpose));
        }
        return List.copyOf(derived);
    }

    /**
     * Derives the key of one purpose from one master key.
     *
     * @param master  the master key
     * @param purpose the purpose
     * @return 32 bytes
     */
    private static byte @NotNull [] derive(@NotNull final SecretKeySpec master, @NotNull final String purpose) {
        try {
            final Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(master);
            return mac.doFinal(purpose.getBytes(StandardCharsets.UTF_8));
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("this JVM has no HMAC with SHA-256", exception);
        }
    }

    /**
     * Reads one configured key.
     *
     * @param configured the key in Base64
     * @param name       what the key is called in messages
     * @return its bytes
     * @throws IllegalArgumentException if it is not Base64 or too short
     */
    private static byte @NotNull [] bytes(@NotNull final String configured, @NotNull final String name) {
        final byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(configured);
        } catch (final IllegalArgumentException exception) {
            // The exception quotes characters of the key, which must not reach the log.
            throw new IllegalArgumentException(name + " is not Base64");
        }
        if (decoded.length < LENGTH) {
            throw new IllegalArgumentException(name + " needs at least " + LENGTH + " bytes");
        }
        return decoded;
    }
}
