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
import java.util.Locale;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The keys of the server, all derived from the one secret of the configuration, {@code proposals.secret-key}
 * ({@code PROPOSALS_SECRET_KEY}): one key for each purpose, so what is made with one is worth nothing for another.
 *
 * <h2>Format</h2>
 * At least 32 random bytes in standard Base64, made for example with {@code openssl rand -base64 32}; surrounding
 * whitespace and one pair of surrounding quotes are ignored. The server does not start without it, on any machine:
 * what is encrypted with it, such as mails waiting to be sent, must still open after a restart.
 * {@link SecretKeyCheck} makes sure the key is the one the database was set up with.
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
     * How many characters a key made with {@code openssl rand -base64 32} has.
     */
    private static final int EXPECTED = 44;

    /**
     * The most positions or characters one finding of a malformed key lists.
     */
    private static final int LISTED = 5;

    /**
     * How a message about a malformed key ends.
     */
    @NotNull
    private static final String HOW = "Make one with \"openssl rand -base64 32\".";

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
        keys.add(new SecretKeySpec(bytes(configured, "proposals.secret-key"), ALGORITHM));
        int number = 0;
        for (final String entry : old.split(",", -1)) {
            number++;
            if (!entry.isBlank()) {
                keys.add(new SecretKeySpec(bytes(entry, "entry " + number + " of proposals.old-secret-keys"),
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
     * Reads one configured key: surrounding whitespace and one matching pair of surrounding quotes are dropped, the
     * rest must be standard Base64 of at least {@value #LENGTH} bytes.
     *
     * <p>A key that does not decode is refused with a message that says what is wrong, by its length, the positions
     * and kinds of the characters that do not belong, and how to make a new key; it never quotes a character of the
     * key, since the message reaches the log.
     *
     * @param configured the key in Base64, as configured
     * @param name       what the key is called in messages
     * @return its bytes
     * @throws IllegalArgumentException if it is not Base64 or too short
     */
    private static byte @NotNull [] bytes(@NotNull final String configured, @NotNull final String name) {
        int start = 0;
        int end = configured.length();
        while (start < end && Character.isWhitespace(configured.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(configured.charAt(end - 1))) {
            end--;
        }
        if (end - start >= 2 && isQuote(configured.charAt(start)) && configured.charAt(end - 1)
                == configured.charAt(start)) {
            start++;
            end--;
        }
        final String key = configured.substring(start, end);
        final byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(key);
        } catch (final IllegalArgumentException exception) {
            // The exception quotes characters of the key, which must not reach the log.
            throw new IllegalArgumentException(name + " is not Base64: " + diagnosis(configured, start, end)
                    + ". " + HOW);
        }
        if (decoded.length < LENGTH) {
            throw new IllegalArgumentException(name + " needs at least " + LENGTH + " bytes: its "
                    + key.codePointCount(0, key.length()) + " characters give " + decoded.length + ", a key made "
                    + "with \"openssl rand -base64 32\" has " + EXPECTED + " characters. " + HOW);
        }
        return decoded;
    }

    /**
     * Tells whether a character quotes a key.
     *
     * @param character the character
     * @return {@code true} for {@code '} and {@code "}
     */
    private static boolean isQuote(final char character) {
        return character == '\'' || character == '"';
    }

    /**
     * Says why a key does not decode, without a character of it: its length if it is not the usual one, then the
     * whitespace and invisible characters by position and kind, characters of the URL-safe alphabet, other characters
     * outside Base64 by position, and a length or padding that does not fit.
     *
     * @param configured the key as configured
     * @param start      where the key starts in {@code configured}, after whitespace and a quote
     * @param end        where it ends, before whitespace and a quote
     * @return the reasons, joined by semicolons; never empty
     */
    @NotNull
    private static String diagnosis(@NotNull final String configured, final int start, final int end) {
        final List<String> reasons = new ArrayList<>();
        final String key = configured.substring(start, end);
        final int characters = key.codePointCount(0, key.length());
        if (characters != EXPECTED) {
            reasons.add("it has " + characters + " characters, a key made with \"openssl rand -base64 32\" has "
                    + EXPECTED);
        }
        final List<String> invisible = new ArrayList<>();
        final List<Integer> urlSafe = new ArrayList<>();
        final List<Integer> outside = new ArrayList<>();
        final List<Integer> innerPadding = new ArrayList<>();
        int position = configured.codePointCount(0, start);
        int padding = 0;
        for (int index = 0; index < key.length(); ) {
            final int codePoint = key.codePointAt(index);
            index += Character.charCount(codePoint);
            position++;
            if (codePoint == '=') {
                padding++;
                continue;
            }
            if (padding > 0) {
                for (int back = padding; back > 0; back--) {
                    innerPadding.add(position - back);
                }
                padding = 0;
            }
            if (isBase64(codePoint)) {
                continue;
            }
            final String kind = invisible(codePoint);
            if (kind != null) {
                invisible.add(kind + " at position " + position);
            } else if (codePoint == '-' || codePoint == '_') {
                urlSafe.add(position);
            } else {
                outside.add(position);
            }
        }
        if (!invisible.isEmpty()) {
            reasons.add("it holds " + listed(invisible));
        }
        if (!urlSafe.isEmpty()) {
            reasons.add("it is written in the URL-safe alphabet (- or _ at " + positions(urlSafe) + "), the server "
                    + "reads standard Base64 with + and /");
        }
        if (!outside.isEmpty()) {
            reasons.add("it has a character outside Base64 at " + positions(outside));
        }
        if (!innerPadding.isEmpty()) {
            reasons.add("it has the padding sign = inside, at " + positions(innerPadding) + "; = may only end it");
        }
        if (invisible.isEmpty() && urlSafe.isEmpty() && outside.isEmpty() && innerPadding.isEmpty()) {
            final int data = characters - padding;
            if (data % 4 == 1) {
                reasons.add("its " + data + " characters before any padding leave one over, so one is missing or "
                        + "one too many");
            } else if (padding > 0) {
                reasons.add("its padding of " + padding + " = does not fit its length; Base64 ends with at most "
                        + allowedPadding(data) + " of them");
            } else {
                reasons.add("its characters do not add up to Base64");
            }
        }
        return String.join("; ", reasons);
    }

    /**
     * Returns how many padding signs may end Base64 of a length.
     *
     * @param data the characters before the padding
     * @return 2, 1 or 0
     */
    private static int allowedPadding(final int data) {
        return switch (data % 4) {
            case 2 -> 2;
            case 3 -> 1;
            default -> 0;
        };
    }

    /**
     * Tells whether a character belongs to the standard Base64 alphabet, padding aside.
     *
     * @param codePoint the character
     * @return {@code true} for {@code A}-{@code Z}, {@code a}-{@code z}, {@code 0}-{@code 9}, {@code +} and {@code /}
     */
    private static boolean isBase64(final int codePoint) {
        return (codePoint >= 'A' && codePoint <= 'Z') || (codePoint >= 'a' && codePoint <= 'z')
                || (codePoint >= '0' && codePoint <= '9') || codePoint == '+' || codePoint == '/';
    }

    /**
     * Names a whitespace or invisible character, which cannot be part of a key and so may be named in a message.
     *
     * @param codePoint the character
     * @return its kind, such as {@code "a no-break space"}, or {@code null} if it is visible
     */
    @Nullable
    private static String invisible(final int codePoint) {
        return switch (codePoint) {
            case ' ' -> "a space";
            case '\t' -> "a tab";
            case '\n' -> "a line break";
            case '\r' -> "a carriage return";
            case 0x00A0 -> "a no-break space";
            case 0x200B -> "a zero-width space";
            case 0x200C -> "a zero-width non-joiner";
            case 0x200D -> "a zero-width joiner";
            case 0x2060 -> "a word joiner";
            case 0xFEFF -> "a byte order mark";
            default -> {
                if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                    yield "a space character (" + unicode(codePoint) + ")";
                }
                final int type = Character.getType(codePoint);
                if (type == Character.CONTROL || type == Character.FORMAT || type == Character.UNASSIGNED
                        || type == Character.PRIVATE_USE || type == Character.SURROGATE
                        || Character.isIdentifierIgnorable(codePoint)) {
                    yield "an invisible character (" + unicode(codePoint) + ")";
                }
                yield null;
            }
        };
    }

    /**
     * Writes a character's number the way Unicode does.
     *
     * @param codePoint the character
     * @return for example {@code U+00AD}
     */
    @NotNull
    private static String unicode(final int codePoint) {
        return String.format(Locale.ROOT, "U+%04X", codePoint);
    }

    /**
     * Lists positions for a sentence, at most {@value #LISTED} of them.
     *
     * @param positions the positions, counted from 1
     * @return for example {@code "position 3"} or {@code "positions 3, 9 and 2 more"}
     */
    @NotNull
    private static String positions(@NotNull final List<Integer> positions) {
        return (positions.size() == 1 ? "position " : "positions ")
                + listed(positions.stream().map(String::valueOf).toList());
    }

    /**
     * Joins findings for a sentence, at most {@value #LISTED} of them.
     *
     * @param findings the findings
     * @return them joined by commas, with how many more there are
     */
    @NotNull
    private static String listed(@NotNull final List<String> findings) {
        final String shown = String.join(", ", findings.subList(0, Math.min(LISTED, findings.size())));
        return findings.size() > LISTED ? shown + " and " + (findings.size() - LISTED) + " more" : shown;
    }
}
