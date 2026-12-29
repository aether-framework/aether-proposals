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

import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * What a person chose for mail about notifications.
 *
 * <p>Immutable and thread-safe.
 *
 * @param email                how mail comes
 * @param importantImmediately with {@link EmailMode#DAILY}, whether mentions and decisions still come at once
 * @param language             the language of the mails, such as {@code en} or {@code de}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record NotificationSettings(@NotNull EmailMode email, boolean importantImmediately, @NotNull String language) {

    /**
     * The form of a language: two or three lower-case letters.
     */
    @NotNull
    private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2,3}");

    /**
     * What a person has who never chose: a mail per notification, in English.
     */
    @NotNull
    public static final NotificationSettings DEFAULT = new NotificationSettings(EmailMode.IMMEDIATE, true, "en");

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code language} is not two or three lower-case letters
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NotificationSettings {
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(language, "language");
        if (!LANGUAGE.matcher(language).matches()) {
            throw new IllegalArgumentException("the language is two or three lower-case letters such as en");
        }
    }
}
