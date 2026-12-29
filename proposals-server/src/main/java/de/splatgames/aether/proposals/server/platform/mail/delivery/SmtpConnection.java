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

package de.splatgames.aether.proposals.server.platform.mail.delivery;

import de.splatgames.aether.proposals.server.platform.mail.MailAddress;
import de.splatgames.aether.proposals.server.platform.mail.MailSettings;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

/**
 * The mail server mails go to, and who they come from.
 *
 * <p>A server without a mail server ({@code spring.mail.host} empty) is a valid setup: it says so once in the log,
 * keeps mails in the outbox and sends none. A mail server without a valid sender address is a mistake that stops the
 * start, naming the setting.
 *
 * <h2>Thread safety</h2>
 * Immutable after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class SmtpConnection {

    /**
     * Notes a server without mail.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(SmtpConnection.class);

    /**
     * The Jakarta Mail timeouts that must fit into one try.
     */
    @NotNull
    private static final List<String> TIMEOUTS = List.of("mail.smtp.connectiontimeout", "mail.smtp.timeout",
            "mail.smtp.writetimeout");

    /**
     * Speaks SMTP, {@code null} without a mail server.
     */
    @Nullable
    private final JavaMailSender sender;

    /**
     * Who the mails come from, {@code null} without a mail server.
     */
    @Nullable
    private final InternetAddress from;

    /**
     * Reads the settings; Spring instantiates the class while scanning components.
     *
     * @param host     the mail server, empty without one
     * @param username the SMTP user name, the sender address when {@code proposals.mail.from} is empty
     * @param settings the outbox settings with the sender address
     * @param sender   Spring's mail sender, configured from {@code spring.mail.*}
     * @throws IllegalStateException if there is a mail server but no valid sender address, or its timeouts do not fit
     *                               into {@code proposals.mail.try-timeout}
     */
    @Autowired
    SmtpConnection(@Value("${spring.mail.host:}") @NotNull final String host,
                   @Value("${spring.mail.username:}") @NotNull final String username,
                   @NotNull final MailSettings settings, @NotNull final ObjectProvider<JavaMailSender> sender) {
        this(host.isBlank() ? null : sender.getIfAvailable(),
                settings.from().isBlank() ? username : settings.from());
        if (this.sender instanceof final JavaMailSenderImpl configured) {
            checkTimeouts(configured.getJavaMailProperties(), settings.tryTimeout());
        }
        if (host.isBlank()) {
            LOGGER.warn("There is no mail server (spring.mail.host), so no mail is sent. Mails wait in the outbox "
                    + "until one is set or their lifetime is over.");
        }
    }

    /**
     * Uses a given mail sender.
     *
     * @param sender the mail sender, {@code null} for none
     * @param from   who the mails come from, such as {@code Aether Proposals <proposals@example.org>}; ignored without
     *               a sender
     * @throws NullPointerException  if {@code from} is {@code null}
     * @throws IllegalStateException if there is a sender and {@code from} is not exactly one valid address
     */
    public SmtpConnection(@Nullable final JavaMailSender sender, @NotNull final String from) {
        Objects.requireNonNull(from, "from");
        this.sender = sender;
        this.from = sender == null ? null : parsed(from);
    }

    /**
     * Checks that the client timeouts of the mail server connection are set and together fit into the bound of one
     * try, so a slow server ends a try by itself instead of leaving a thread blocked past its bound.
     *
     * @param properties the Jakarta Mail properties, as from {@code spring.mail.properties.*}
     * @param tryTimeout the bound of one try
     * @throws IllegalStateException if a timeout is missing, not a positive number, or the three together exceed the
     *                               bound
     * @throws NullPointerException  if an argument is {@code null}
     */
    public static void checkTimeouts(@NotNull final Properties properties, @NotNull final Duration tryTimeout) {
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(tryTimeout, "tryTimeout");
        long total = 0;
        for (final String name : TIMEOUTS) {
            final String value = properties.getProperty(name);
            final long millis;
            try {
                millis = value == null ? -1 : Long.parseLong(value.strip());
            } catch (final NumberFormatException exception) {
                throw new IllegalStateException("spring.mail.properties." + name + " must be a number of milliseconds",
                        exception);
            }
            if (millis <= 0) {
                throw new IllegalStateException("spring.mail.properties." + name + " must be set to a positive number "
                        + "of milliseconds; without it a silent mail server blocks a sender for good");
            }
            total += millis;
        }
        if (total > tryTimeout.toMillis()) {
            throw new IllegalStateException("the mail timeouts " + String.join(", ", TIMEOUTS) + " add up to " + total
                    + " ms, more than proposals.mail.try-timeout (" + tryTimeout.toMillis()
                    + " ms); raise the bound or lower the timeouts");
        }
    }

    /**
     * Tells whether there is a mail server.
     *
     * @return {@code true} if mails are sent
     */
    public boolean available() {
        return this.sender != null;
    }

    /**
     * Returns the mail sender.
     *
     * @return the sender
     * @throws IllegalStateException without a mail server
     */
    @NotNull
    public JavaMailSender sender() {
        if (this.sender == null) {
            throw new IllegalStateException("there is no mail server; set spring.mail.host");
        }
        return this.sender;
    }

    /**
     * Returns who the mails come from.
     *
     * @return the address with its display name
     * @throws IllegalStateException without a mail server
     */
    @NotNull
    public InternetAddress from() {
        if (this.from == null) {
            throw new IllegalStateException("there is no mail server; set spring.mail.host");
        }
        return this.from;
    }

    /**
     * Returns the domain of the sender, the right-hand side of every {@code Message-ID}.
     *
     * @return what stands behind the {@code @}
     * @throws IllegalStateException without a mail server
     */
    @NotNull
    public String domain() {
        final String address = this.from().getAddress();
        return address.substring(address.lastIndexOf('@') + 1);
    }

    /**
     * Words the refusal of a start with a mail server but without a usable sender, naming both ways out, so an
     * operator whose SMTP user name is no address (such as {@code apikey}) sees what to set.
     *
     * @param from the sender setting, or the SMTP user name standing in for it
     * @return the message
     */
    @NotNull
    private static String missingSender(@NotNull final String from) {
        return "There is a mail server (SPRING_MAIL_HOST, spring.mail.host) but no sender address: \"" + from
                + "\" is not one mail address. Set PROPOSALS_MAIL_FROM (proposals.mail.from) to one, such as "
                + "\"Aether Proposals <proposals@example.org>\"; it may only stay empty when SPRING_MAIL_USERNAME is "
                + "itself a mail address. Without a mail server, leave SPRING_MAIL_HOST empty.";
    }

    /**
     * Reads the sender setting.
     *
     * @param from the setting
     * @return the address with its display name
     * @throws IllegalStateException if it is not exactly one valid address
     */
    @NotNull
    private static InternetAddress parsed(@NotNull final String from) {
        try {
            final InternetAddress[] addresses = InternetAddress.parse(from, true);
            if (addresses.length == 1) {
                final String address = MailAddress.normalized(addresses[0].getAddress()).orElse(null);
                if (address != null) {
                    return new InternetAddress(address, addresses[0].getPersonal(), StandardCharsets.UTF_8.name());
                }
            }
        } catch (final AddressException | UnsupportedEncodingException exception) {
            throw new IllegalStateException(missingSender(from), exception);
        }
        throw new IllegalStateException(missingSender(from));
    }
}
