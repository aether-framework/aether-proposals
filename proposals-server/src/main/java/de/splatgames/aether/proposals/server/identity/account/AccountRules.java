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

import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The rules for usernames, display names, e-mail addresses and passwords. Each {@code require} method answers a
 * broken rule with {@code 422} and a sentence that says what to change.
 *
 * <h2>Passwords</h2>
 * A password has {@value #MIN_PASSWORD} to {@value #MAX_PASSWORD} characters (code points), is not the username, and
 * is none of the about eleven thousand most common passwords of that length (ignoring case). There are no composition
 * rules: length is what makes a password hard to guess, and rules about digits and symbols only make people write it
 * down.
 *
 * <h2>Thread safety</h2>
 * Stateless; the list of common passwords is read once when the class loads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AccountRules {

    /**
     * The fewest characters of a username.
     */
    public static final int MIN_USERNAME = 3;

    /**
     * The most characters of a username.
     */
    public static final int MAX_USERNAME = 32;

    /**
     * The most characters of a display name.
     */
    public static final int MAX_DISPLAY_NAME = 100;

    /**
     * The most characters of an e-mail address.
     */
    public static final int MAX_EMAIL = 254;

    /**
     * The fewest characters of a password.
     */
    public static final int MIN_PASSWORD = 12;

    /**
     * The most characters of a password.
     */
    public static final int MAX_PASSWORD = 256;

    /**
     * The resource next to this class with the common passwords, one per line.
     */
    @NotNull
    static final String COMMON_PASSWORDS = "common-passwords.txt";

    /**
     * What an address looks like, after it was put in lower case: a local part without spaces and brackets, and a
     * domain with at least two labels.
     */
    @NotNull
    private static final Pattern EMAIL = Pattern.compile("[^@\\s<>\"(),;:]{1,64}@[a-z0-9]([a-z0-9-]*[a-z0-9])?"
            + "(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+");

    /**
     * The common passwords in lower case.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> COMMON = readCommonPasswords();

    /**
     * Not instantiable.
     */
    private AccountRules() {
    }

    /**
     * Checks a username.
     *
     * @param username the username as sent
     * @return the username
     * @throws ApiException with status 422 if it is missing or breaks a rule
     */
    @NotNull
    @Contract("null -> fail")
    public static String requireUsername(@Nullable final String username) {
        if (username == null || username.isEmpty()) {
            throw ApiException.invalid("username", "username-missing", "The username is missing");
        }
        if (!isValidUsername(username)) {
            throw ApiException.invalid("username", "username-invalid", "The username \"" + cut(username)
                    + "\" is invalid; use " + MIN_USERNAME + " to " + MAX_USERNAME + " lower-case letters, digits, "
                    + "'.', '_' and '-', starting with a letter or digit").with("min", MIN_USERNAME)
                    .with("max", MAX_USERNAME);
        }
        return username;
    }

    /**
     * Tells whether a text is a valid username: {@value #MIN_USERNAME} to {@value #MAX_USERNAME} lower-case ASCII
     * letters, digits, {@code .}, {@code _} and {@code -}, starting with a letter or a digit.
     *
     * @param username the text
     * @return {@code true} if it is valid
     */
    public static boolean isValidUsername(@NotNull final String username) {
        if (username.length() < MIN_USERNAME || username.length() > MAX_USERNAME) {
            return false;
        }
        for (int index = 0; index < username.length(); index++) {
            final char character = username.charAt(index);
            final boolean letterOrDigit = (character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9');
            if (!letterOrDigit && (index == 0 || (character != '.' && character != '_' && character != '-'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks a display name and strips it.
     *
     * @param displayName the name as sent
     * @return the stripped name
     * @throws ApiException with status 422 if it is missing, blank, too long or holds control characters
     */
    @NotNull
    @Contract("null -> fail")
    public static String requireDisplayName(@Nullable final String displayName) {
        final String name = displayName == null ? "" : displayName.strip();
        if (name.isEmpty()) {
            throw ApiException.invalid("displayName", "display-name-missing", "The display name is missing");
        }
        if (name.codePointCount(0, name.length()) > MAX_DISPLAY_NAME) {
            throw ApiException.invalid("displayName", "display-name-too-long", "The display name has more than "
                    + MAX_DISPLAY_NAME + " characters").with("max", MAX_DISPLAY_NAME);
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid("displayName", "display-name-control",
                    "The display name holds a line break or another control character");
        }
        return name;
    }

    /**
     * Checks a new password.
     *
     * @param password the password as sent
     * @param username the account's username, which the password must not be
     * @return the password
     * @throws NullPointerException if {@code username} is {@code null}
     * @throws ApiException         with status 422 if the password is missing or breaks a rule
     */
    @NotNull
    @Contract("null, _ -> fail")
    public static String requirePassword(@Nullable final String password, @NotNull final String username) {
        Objects.requireNonNull(username, "username");
        if (password == null || password.isEmpty()) {
            throw ApiException.invalid("password", "password-missing", "The password is missing");
        }
        final int length = password.codePointCount(0, password.length());
        if (length < MIN_PASSWORD) {
            throw ApiException.invalid("password", "password-too-short", "The password needs at least "
                    + MIN_PASSWORD + " characters").with("min", MIN_PASSWORD);
        }
        if (length > MAX_PASSWORD) {
            throw ApiException.invalid("password", "password-too-long", "The password has more than "
                    + MAX_PASSWORD + " characters").with("max", MAX_PASSWORD);
        }
        final String folded = password.toLowerCase(Locale.ROOT);
        if (folded.equals(username.toLowerCase(Locale.ROOT))) {
            throw ApiException.invalid("password", "password-is-username",
                    "The password is the username; choose another one");
        }
        if (COMMON.contains(folded)) {
            throw ApiException.invalid("password", "password-common", "This password is one of the most common "
                    + "passwords, so it is guessed first; choose another one");
        }
        return password;
    }

    /**
     * Checks an e-mail address and puts it in lower case.
     *
     * @param email the address as sent
     * @return the stripped address in lower case
     * @throws ApiException with status 422 if it is missing or does not look like an address
     */
    @NotNull
    @Contract("null -> fail")
    public static String requireEmail(@Nullable final String email) {
        final String checked = email(email);
        if (checked == null) {
            throw ApiException.invalid("email", "email-missing", "The e-mail address is missing");
        }
        return checked;
    }

    /**
     * Checks an optional e-mail address and puts it in lower case.
     *
     * @param email the address as sent, or {@code null} or blank for none
     * @return the stripped address in lower case, or {@code null} for none
     * @throws ApiException with status 422 if it does not look like an address
     */
    @Nullable
    @Contract("null -> null")
    public static String email(@Nullable final String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        final String checked = email.strip().toLowerCase(Locale.ROOT);
        if (checked.length() > MAX_EMAIL || !EMAIL.matcher(checked).matches()) {
            throw ApiException.invalid("email", "email-invalid", "\"" + cut(checked)
                    + "\" is no e-mail address; it looks like name@example.com");
        }
        return checked;
    }

    /**
     * Turns any text into a candidate username: lower case, invalid characters replaced, cut to length. The result is
     * valid but may be taken.
     *
     * @param text the text, such as a provider's preferred username or a display name
     * @return a valid username, {@code person} for a text with nothing usable in it
     */
    @NotNull
    public static String usernameFrom(@Nullable final String text) {
        final StringBuilder name = new StringBuilder();
        final String source = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        for (int index = 0; index < source.length() && name.length() < MAX_USERNAME; index++) {
            final char character = source.charAt(index);
            if ((character >= 'a' && character <= 'z') || (character >= '0' && character <= '9')) {
                name.append(character);
            } else if (!name.isEmpty() && (character == '.' || character == '_' || character == '-'
                    || character == ' ')) {
                name.append(character == ' ' ? '-' : character);
            }
        }
        while (!name.isEmpty() && !Character.isLetterOrDigit(name.charAt(name.length() - 1))) {
            name.setLength(name.length() - 1);
        }
        while (name.length() < MIN_USERNAME) {
            if (name.isEmpty()) {
                name.append("person");
            } else {
                name.append('0');
            }
        }
        return name.toString();
    }

    /**
     * Cuts a text for an error message.
     *
     * @param text the text
     * @return the text, or its first 60 characters and an ellipsis
     */
    @NotNull
    private static String cut(@NotNull final String text) {
        return text.length() > 60 ? text.substring(0, 60) + "..." : text;
    }

    /**
     * Reads the list of common passwords.
     *
     * @return the passwords in lower case
     * @throws IllegalStateException if the list is missing from the class path
     * @throws UncheckedIOException  if it cannot be read
     */
    @NotNull
    @Unmodifiable
    private static Set<String> readCommonPasswords() {
        try (InputStream stream = AccountRules.class.getResourceAsStream(COMMON_PASSWORDS)) {
            if (stream == null) {
                throw new IllegalStateException("The list of common passwords " + COMMON_PASSWORDS
                        + " is missing next to " + AccountRules.class.getName());
            }
            final BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            return reader.lines().filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .map(line -> line.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        } catch (final IOException exception) {
            throw new UncheckedIOException("Cannot read the list of common passwords", exception);
        }
    }
}
