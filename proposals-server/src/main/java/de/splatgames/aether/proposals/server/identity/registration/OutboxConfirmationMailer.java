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

import de.splatgames.aether.proposals.server.platform.mail.Mail;
import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import de.splatgames.aether.proposals.server.platform.mail.MailOutbox;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Sends the mails with account links through the {@link MailOutbox}, in the caller's transaction, as
 * {@link MailCategory#TRANSACTIONAL} mails that go out at once.
 *
 * <p>Each {@link ConfirmationMail.Kind} has a template {@code identity.<kind>} in {@code mail/<language>.properties},
 * with the values {@code link} (the button) and {@code until} (when the link stops working, in UTC). A mail is worth
 * sending only while its link works, so its lifetime in the outbox ends with the link; a mail without an expiring link
 * keeps the outbox's default lifetime.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class OutboxConfirmationMailer implements ConfirmationMailer {

    /**
     * How the end of a link's validity is written: plain and the same in every language.
     */
    @NotNull
    private static final DateTimeFormatter UNTIL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT)
            .withZone(ZoneOffset.UTC);

    /**
     * The shortest lifetime the outbox takes.
     */
    @NotNull
    private static final Duration SHORTEST = Duration.ofMinutes(1);

    /**
     * The longest lifetime the outbox takes.
     */
    @NotNull
    private static final Duration LONGEST = Duration.ofDays(30);

    /**
     * The outbox.
     */
    @NotNull
    private final MailOutbox outbox;

    /**
     * Tells the time, for the mail's lifetime.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the mailer.
     *
     * @param outbox the outbox
     * @param clock  tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public OutboxConfirmationMailer(@NotNull final MailOutbox outbox, @NotNull final Clock clock) {
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the template of a kind of mail.
     *
     * @param kind the kind
     * @return the template's name, such as {@code identity.reset-password}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public static String template(@NotNull final ConfirmationMail.Kind kind) {
        return "identity." + Objects.requireNonNull(kind, "kind").name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /**
     * Puts the mail into the outbox, in the caller's transaction.
     *
     * @param mail the mail
     * @throws NullPointerException     if {@code mail} is {@code null}
     * @throws IllegalArgumentException if the outbox refuses the mail, such as for a link that is no http or https
     *                                  address
     */
    @Override
    public void send(@NotNull final ConfirmationMail mail) {
        Objects.requireNonNull(mail, "mail");
        final Mail.Builder builder = Mail.builder(mail.to(), template(mail.kind()))
                .language(mail.language().toLanguageTag())
                .category(MailCategory.TRANSACTIONAL)
                .value("link", mail.link().toString());
        final Duration left = Duration.between(this.clock.instant(), mail.expiresAt());
        if (mail.kind() != ConfirmationMail.Kind.ACCOUNT_EXISTS && left.compareTo(SHORTEST) >= 0) {
            builder.value("until", UNTIL.format(mail.expiresAt()));
            builder.lifetime(left.compareTo(LONGEST) > 0 ? LONGEST : left);
        }
        this.outbox.enqueue(builder.build());
    }

    /**
     * Tells whether the instance has a mail server.
     *
     * @return {@code true} if mails are sent
     */
    @Override
    public boolean available() {
        return this.outbox.available();
    }
}
