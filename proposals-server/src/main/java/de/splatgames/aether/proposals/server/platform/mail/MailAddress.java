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

package de.splatgames.aether.proposals.server.platform.mail;

import java.net.IDN;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Reads mail addresses as people type them.
 *
 * <p>Nothing that could name another mailbox is changed: dots, a part behind {@code +} and the case in front of the
 * {@code @} stay. Only the domain is written alike, in lower-case ASCII, because it means the same in every form.
 * Whether two addresses are the same recipient is decided without regard to case (see {@link #key(String)}); so in
 * front of the {@code @} only ASCII is taken, since other letters may turn into ASCII ones when their case changes.
 * Quoted local parts, comments and address literals such as {@code user@[127.0.0.1]} are refused: no person types them,
 * and each is a way to smuggle a second recipient or a header past a check.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MailAddress {

    /**
     * What may stand in front of the {@code @}: words of ASCII characters that need no quotes, joined by dots.
     */
    @NotNull
    private static final Pattern LOCAL =
            Pattern.compile("[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]{1,64}(?:\\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]{1,64}){0,31}");

    /**
     * A domain with at least one dot whose last label is no number, which would make it a network address.
     */
    @NotNull
    private static final Pattern DOMAIN = Pattern.compile(
            "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.){1,126}(?![0-9]+$)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");

    /**
     * Characters of a domain besides ASCII that mean different things to different programs: invisible ones, other
     * forms of the dot, and letters that older IDNA rules replace by others.
     */
    @NotNull
    private static final Pattern AMBIGUOUS =
            Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Z}\\p{S}\\p{P}\\u00DF\\u1E9E\\u03C2&&[^\\x21-\\x7E]]");

    /**
     * The longest part in front of the {@code @}, after RFC 5321.
     */
    private static final int LONGEST_LOCAL = 64;

    /**
     * The longest address mail servers take, after RFC 5321 and its errata.
     */
    private static final int LONGEST = 254;

    /**
     * Prevents instances; the class has only static methods.
     */
    private MailAddress() {
        // Only static methods.
    }

    /**
     * Reads an address.
     *
     * <p>Leading and trailing white space is removed; anything else that is not a plain address yields an empty
     * result. The domain comes back in lower-case ASCII (an internationalized domain in its {@code xn--} form).
     *
     * @param typed what somebody typed
     * @return the address with its domain in lower case and ASCII, empty if it is none
     * @throws NullPointerException if {@code typed} is {@code null}
     */
    @NotNull
    public static Optional<String> normalized(@NotNull final String typed) {
        Objects.requireNonNull(typed, "typed");
        final String address = typed.strip();
        final int at = address.lastIndexOf('@');
        if (at < 1 || at > LONGEST_LOCAL || address.length() > LONGEST) {
            return Optional.empty();
        }
        final String local = address.substring(0, at);
        final String domain = address.substring(at + 1);
        if (!LOCAL.matcher(local).matches() || AMBIGUOUS.matcher(domain).find()) {
            return Optional.empty();
        }
        final String ascii;
        try {
            ascii = IDN.toASCII(domain, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        } catch (final IllegalArgumentException | IndexOutOfBoundsException exception) {
            return Optional.empty();
        }
        final String result = local + "@" + ascii;
        return DOMAIN.matcher(ascii).matches() && result.length() <= LONGEST ? Optional.of(result) : Optional.empty();
    }

    /**
     * Returns the key under which an address is one recipient, whatever the case of its letters.
     *
     * @param address an address as {@link #normalized(String)} returns it
     * @return the address in lower case
     * @throws NullPointerException if {@code address} is {@code null}
     */
    @NotNull
    public static String key(@NotNull final String address) {
        Objects.requireNonNull(address, "address");
        return address.toLowerCase(Locale.ROOT);
    }
}
