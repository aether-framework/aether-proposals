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

import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One mail to put into the {@link MailOutbox}: who gets it, which template it is written from, in which language,
 * and what stands in the places of the template.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * outbox.enqueue(Mail.builder("ada@example.org", "address-confirmation")
 *         .language(account.language())
 *         .value("name", account.displayName())
 *         .value("link", confirmationUrl)
 *         .lifetime(Duration.ofHours(24))
 *         .build());
 * }</pre>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The recipient is one plain address (see {@link MailAddress#normalized(String)}); its domain is stored in
 *       lower case.</li>
 *   <li>The template names a mail of the text files {@code mail/<language>.properties}; whether it exists is checked
 *       when the mail is enqueued, not here.</li>
 *   <li>Value names are lower camel case ASCII ({@code name}, {@code proposalTitle}), at most 64 characters; values
 *       are plain text of at most 8 000 characters each, never HTML: the renderer escapes them. The values {@code link}
 *       and {@code unsubscribe} must be absolute {@code https} or {@code http} addresses.</li>
 *   <li>The language is a tag such as {@code de} or {@code de-AT}; a language without texts, or none, means
 *       English.</li>
 *   <li>The category defaults to {@link MailCategory#TRANSACTIONAL}, the lifetime to {@code proposals.mail.lifetime}.
 *       A mail that could not be sent within its lifetime is marked failed and never sent.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and safe to share. A {@link Builder} is not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MailOutbox
 */
public final class Mail {

    /**
     * The name of a value, also the name of a place in a template.
     */
    @NotNull
    public static final Pattern VALUE_NAME = Pattern.compile("[a-z][A-Za-z0-9]{0,63}");

    /**
     * The name of a template: lower-case words joined by hyphens, optionally grouped by dots
     * ({@code identity.address-confirmation}).
     */
    @NotNull
    public static final Pattern TEMPLATE_NAME = Pattern.compile("[a-z][a-z0-9-]{0,63}(?:\\.[a-z][a-z0-9-]{0,63}){0,3}");

    /**
     * What a thread or list id may consist of: it stands in a mail header between angle brackets.
     */
    @NotNull
    private static final Pattern HEADER_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,199}");

    /**
     * The longest value, in characters.
     */
    public static final int LONGEST_VALUE = 8_000;

    /**
     * The most values one mail may have.
     */
    public static final int MOST_VALUES = 64;

    /**
     * The address the mail goes to, its domain in lower case.
     */
    @NotNull
    private final String recipient;

    /**
     * The name of the template.
     */
    @NotNull
    private final String template;

    /**
     * The language tag, {@code null} for English.
     */
    @Nullable
    private final String language;

    /**
     * The values by name, sorted by name.
     */
    @NotNull
    private final SortedMap<String, String> values;

    /**
     * Whether the mail goes out at once or follows the recipient's choice.
     */
    @NotNull
    private final MailCategory category;

    /**
     * How long the mail is worth sending, {@code null} for the configured default.
     */
    @Nullable
    private final Duration lifetime;

    /**
     * The thread the mail belongs to, {@code null} for none.
     */
    @Nullable
    private final String thread;

    /**
     * The list the mail belongs to, {@code null} for none.
     */
    @Nullable
    private final String listId;

    /**
     * Whether the sender gathers such mails into digests itself.
     */
    private final boolean ownDigest;

    /**
     * Creates the mail from a filled builder.
     *
     * @param builder the builder
     */
    private Mail(@NotNull final Builder builder) {
        this.recipient = builder.recipient;
        this.template = builder.template;
        this.language = builder.language;
        this.values = Collections.unmodifiableSortedMap(new TreeMap<>(builder.values));
        this.category = builder.category;
        this.lifetime = builder.lifetime;
        this.thread = builder.thread;
        this.listId = builder.listId;
        this.ownDigest = builder.ownDigest;
    }

    /**
     * Starts a mail.
     *
     * @param recipient the address it goes to, as somebody typed it
     * @param template  the name of its template, matching {@link #TEMPLATE_NAME}
     * @return a builder with these two set
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code recipient} is no plain mail address or {@code template} no template
     *                                  name
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Builder builder(@NotNull final String recipient, @NotNull final String template) {
        return new Builder(recipient, template);
    }

    /**
     * Returns the address the mail goes to.
     *
     * @return the address, its domain in lower case
     */
    @NotNull
    public String recipient() {
        return this.recipient;
    }

    /**
     * Returns the name of the template.
     *
     * @return the name
     */
    @NotNull
    public String template() {
        return this.template;
    }

    /**
     * Returns the language tag the sender asked for.
     *
     * @return the tag, {@code null} if none was given
     */
    @Nullable
    public String language() {
        return this.language;
    }

    /**
     * Returns the values by name.
     *
     * @return the values, sorted by name
     */
    @NotNull
    public @Unmodifiable SortedMap<String, String> values() {
        return this.values;
    }

    /**
     * Returns whether the mail goes out at once or follows the recipient's choice.
     *
     * @return the category
     */
    @NotNull
    public MailCategory category() {
        return this.category;
    }

    /**
     * Returns how long the mail is worth sending.
     *
     * @return the lifetime, {@code null} for the configured default
     */
    @Nullable
    public Duration lifetime() {
        return this.lifetime;
    }

    /**
     * Returns the thread the mail belongs to.
     *
     * @return the thread id, {@code null} for none
     */
    @Nullable
    public String thread() {
        return this.thread;
    }

    /**
     * Returns the list the mail belongs to.
     *
     * @return the list id, {@code null} for none
     */
    @Nullable
    public String listId() {
        return this.listId;
    }

    /**
     * Tells whether the sender gathers mails like this one into digests of its own, so the recipient's
     * {@link DeliveryMode#DIGEST} never diverts it into the platform's digest.
     *
     * @return {@code true} if the mail is always enqueued as it is
     */
    public boolean ownDigest() {
        return this.ownDigest;
    }

    /**
     * Describes the mail without its recipient or values, which may be personal or secret.
     *
     * @return the template, category and language
     */
    @Override
    @NotNull
    public String toString() {
        return "Mail[" + this.template + ", " + this.category + ", " + this.language + ", " + this.values.size()
                + " values]";
    }

    /**
     * Collects the parts of a {@link Mail}. Every setter checks its argument at once, so a mistake fails where it is
     * made.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The normalized recipient.
         */
        @NotNull
        private final String recipient;

        /**
         * The template name.
         */
        @NotNull
        private final String template;

        /**
         * The values so far, by name.
         */
        @NotNull
        private final Map<String, String> values = new TreeMap<>();

        /**
         * The language tag, {@code null} for English.
         */
        @Nullable
        private String language;

        /**
         * The category, transactional unless set.
         */
        @NotNull
        private MailCategory category = MailCategory.TRANSACTIONAL;

        /**
         * The lifetime, {@code null} for the default.
         */
        @Nullable
        private Duration lifetime;

        /**
         * The thread id, {@code null} for none.
         */
        @Nullable
        private String thread;

        /**
         * The list id, {@code null} for none.
         */
        @Nullable
        private String listId;

        /**
         * Whether the sender gathers such mails into digests itself.
         */
        private boolean ownDigest;

        /**
         * Starts a builder.
         *
         * @param recipient the address as typed
         * @param template  the template name
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if an argument is malformed
         */
        private Builder(@NotNull final String recipient, @NotNull final String template) {
            Objects.requireNonNull(recipient, "recipient");
            Objects.requireNonNull(template, "template");
            this.recipient = MailAddress.normalized(recipient).orElseThrow(
                    () -> new IllegalArgumentException("the recipient is no plain mail address such as "
                            + "ada@example.org"));
            if (!TEMPLATE_NAME.matcher(template).matches()) {
                throw new IllegalArgumentException("template '" + template + "' must be lower-case words joined by "
                        + "hyphens, optionally grouped by dots, such as identity.address-confirmation");
            }
            this.template = template;
        }

        /**
         * Sets the language the mail is written in.
         *
         * @param tag a language tag such as {@code de}, or {@code null} for English
         * @return this builder
         * @throws IllegalArgumentException if {@code tag} is longer than 35 characters
         */
        @NotNull
        @Contract("_ -> this")
        public Builder language(@Nullable final String tag) {
            if (tag != null && tag.length() > 35) {
                throw new IllegalArgumentException("a language tag has at most 35 characters");
            }
            this.language = tag;
            return this;
        }

        /**
         * Sets a value; setting a name again replaces its value.
         *
         * @param name  the name of the place, matching {@link #VALUE_NAME}
         * @param value the plain text that stands there
         * @return this builder
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if the name is malformed, the value longer than {@link #LONGEST_VALUE},
         *                                  or the mail would have more than {@link #MOST_VALUES} values
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder value(@NotNull final String name, @NotNull final String value) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
            if (!VALUE_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("value name '" + name + "' must be lower camel case ASCII");
            }
            if (value.length() > LONGEST_VALUE) {
                throw new IllegalArgumentException("value '" + name + "' is longer than " + LONGEST_VALUE
                        + " characters");
            }
            if (!this.values.containsKey(name) && this.values.size() >= MOST_VALUES) {
                throw new IllegalArgumentException("a mail has at most " + MOST_VALUES + " values");
            }
            this.values.put(name, value);
            return this;
        }

        /**
         * Sets several values, as {@link #value(String, String)} does for each.
         *
         * @param more the values by name
         * @return this builder
         * @throws NullPointerException     if {@code more}, a name or a value is {@code null}
         * @throws IllegalArgumentException as for {@link #value(String, String)}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder values(@NotNull final Map<String, String> more) {
            Objects.requireNonNull(more, "more");
            new TreeMap<>(more).forEach(this::value);
            return this;
        }

        /**
         * Sets whether the mail goes out at once or follows the recipient's choice.
         *
         * @param chosen the category
         * @return this builder
         * @throws NullPointerException if {@code chosen} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder category(@NotNull final MailCategory chosen) {
            this.category = Objects.requireNonNull(chosen, "chosen");
            return this;
        }

        /**
         * Sets how long the mail is worth sending, counted from the moment it is enqueued.
         *
         * @param time the lifetime, from one minute to 30 days
         * @return this builder
         * @throws NullPointerException     if {@code time} is {@code null}
         * @throws IllegalArgumentException if {@code time} is outside that range
         */
        @NotNull
        @Contract("_ -> this")
        public Builder lifetime(@NotNull final Duration time) {
            Objects.requireNonNull(time, "time");
            if (time.compareTo(Duration.ofMinutes(1)) < 0 || time.compareTo(Duration.ofDays(30)) > 0) {
                throw new IllegalArgumentException("a mail lifetime is between one minute and 30 days");
            }
            this.lifetime = time;
            return this;
        }

        /**
         * Puts the mail into a thread: mail programs show mails with the same thread id together
         * ({@code In-Reply-To} and {@code References}).
         *
         * @param id the thread id, such as {@code proposal-1f2e3d}, of ASCII letters, digits, dot, underscore and
         *           hyphen
         * @return this builder
         * @throws NullPointerException     if {@code id} is {@code null}
         * @throws IllegalArgumentException if {@code id} is malformed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder thread(@NotNull final String id) {
            this.thread = headerId(id, "thread");
            return this;
        }

        /**
         * Puts the mail into a list: mail programs filter and group by its {@code List-Id}.
         *
         * @param id the list id, such as {@code project-xini}, of ASCII letters, digits, dot, underscore and hyphen
         * @return this builder
         * @throws NullPointerException     if {@code id} is {@code null}
         * @throws IllegalArgumentException if {@code id} is malformed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder listId(@NotNull final String id) {
            this.listId = headerId(id, "list id");
            return this;
        }

        /**
         * Marks the mail as one whose sender gathers into digests itself, such as a notification that the sender
         * already mails at once or in its own daily digest: the recipient's {@link DeliveryMode#DIGEST} then leaves
         * it alone, so it is never digested twice or held back from a person who asked for it at once.
         *
         * @return this builder
         */
        @NotNull
        @Contract("-> this")
        public Builder ownDigest() {
            this.ownDigest = true;
            return this;
        }

        /**
         * Finishes the mail.
         *
         * @return the mail
         */
        @NotNull
        @Contract("-> new")
        public Mail build() {
            return new Mail(this);
        }

        /**
         * Checks an id that goes into a header.
         *
         * @param id   the id
         * @param what what it is, for the message
         * @return the id
         * @throws NullPointerException     if {@code id} is {@code null}
         * @throws IllegalArgumentException if {@code id} is malformed
         */
        @NotNull
        private static String headerId(@NotNull final String id, @NotNull final String what) {
            Objects.requireNonNull(id, what);
            if (!HEADER_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("a " + what + " is 1 to 200 ASCII letters, digits, dots, "
                        + "underscores and hyphens, starting with a letter or digit");
            }
            return id;
        }
    }
}
