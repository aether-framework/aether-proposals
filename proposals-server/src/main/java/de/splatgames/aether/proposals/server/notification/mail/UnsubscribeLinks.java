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

package de.splatgames.aether.proposals.server.notification.mail;

import de.splatgames.aether.proposals.server.notification.NotificationLinks;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.security.SecretKeys;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Makes and checks the links that turn a person's notification mails off with one click.
 *
 * <p>A link carries the person's id, the month it was made in and a signature over both, made with a key derived
 * from the instance's secret key, so nothing is stored. Only the signature makes a link valid: it cannot be guessed,
 * and the link of one person turns off nobody else's mail, since the signature covers the id. A link only ever turns
 * mail off, so a link that leaks costs nothing but mail.
 *
 * <h2>Lifetime and keys</h2>
 * A link is accepted for {@value #MONTHS} months: the month it was made in and the eleven after. A link made with a
 * key that was replaced keeps working while that key is listed among the old secret keys
 * ({@code PROPOSALS_OLD_SECRET_KEYS}), so a planned rotation breaks no link in a mail already sent. A key that leaked
 * must be dropped, never moved to the old keys: whoever holds it could make links for anybody, and only dropping it
 * makes them worthless.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class UnsubscribeLinks {

    /**
     * The path of the endpoint the links point to.
     */
    @NotNull
    public static final String PATH = "/api/v1/unsubscribe";

    /**
     * What the key is derived for.
     */
    @NotNull
    private static final String PURPOSE = "notification.unsubscribe";

    /**
     * For how many months a link is accepted, counting the month it was made in.
     */
    static final int MONTHS = 12;

    /**
     * How the month stands in a token.
     */
    @NotNull
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("uuuuMM", Locale.ROOT);

    /**
     * The algorithm of the signature.
     */
    @NotNull
    private static final String ALGORITHM = "HmacSHA256";

    /**
     * The instance's secret keys.
     */
    @NotNull
    private final SecretKeys keys;

    /**
     * Tells the month.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the links.
     *
     * @param keys  the instance's secret keys
     * @param clock tells the month
     * @throws NullPointerException if an argument is {@code null}
     */
    public UnsubscribeLinks(@NotNull final SecretKeys keys, @NotNull final Clock clock) {
        this.keys = Objects.requireNonNull(keys, "keys");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the link that turns a person's notification mails off.
     *
     * @param base   the instance's public address
     * @param person the person
     * @return the absolute link
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public String link(@NotNull final URI base, @NotNull final PersonId person) {
        return NotificationLinks.absolute(base, PATH + "?person=" + person.value() + "&token="
                + this.token(person));
    }

    /**
     * Returns the token for a person, as it stands in the link: the month and the signature.
     *
     * @param person the person
     * @return the token, the month as {@code yyyyMM}, a dot and the signature in URL-safe Base64
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @NotNull
    public String token(@NotNull final PersonId person) {
        final String month = YearMonth.now(this.clock.withZone(ZoneOffset.UTC)).format(MONTH);
        return month + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(
                sign(this.keys.derive(PURPOSE), person, month));
    }

    /**
     * Tells whether a token is one of a person from the last {@value #MONTHS} months, signed with the current secret
     * key or one it replaced.
     *
     * @param person the person the link names
     * @param token  the token the link carries, or {@code null}
     * @return {@code true} if the link is valid for exactly this person
     * @throws NullPointerException if {@code person} is {@code null}
     */
    public boolean valid(@NotNull final PersonId person, @Nullable final String token) {
        Objects.requireNonNull(person, "person");
        if (token == null) {
            return false;
        }
        final int dot = token.indexOf('.');
        if (dot < 0) {
            return false;
        }
        final String month = token.substring(0, dot);
        final YearMonth made;
        final byte[] given;
        try {
            made = YearMonth.parse(month, MONTH);
            given = Base64.getUrlDecoder().decode(token.substring(dot + 1));
        } catch (final DateTimeParseException | IllegalArgumentException exception) {
            return false;
        }
        final YearMonth now = YearMonth.now(this.clock.withZone(ZoneOffset.UTC));
        if (made.isAfter(now) || !made.isAfter(now.minusMonths(MONTHS))) {
            return false;
        }
        boolean valid = false;
        for (final byte[] key : this.keys.deriveAll(PURPOSE)) {
            valid |= MessageDigest.isEqual(sign(key, person, month), given);
        }
        return valid;
    }

    /**
     * Signs a person's id and a month.
     *
     * @param key    the key
     * @param person the person
     * @param month  the month, as {@code yyyyMM}
     * @return the signature
     */
    private static byte @NotNull [] sign(@NotNull final byte[] key, @NotNull final PersonId person,
                                         @NotNull final String month) {
        try {
            final Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal(("unsubscribe:" + person.value() + ":" + month).getBytes(StandardCharsets.UTF_8));
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is missing from the Java runtime", exception);
        }
    }
}
