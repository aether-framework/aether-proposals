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

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import java.lang.reflect.InvocationTargetException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;

/**
 * What a failed try means for the mail, and for the outbox.
 *
 * <h2>Classification</h2>
 * <ul>
 *   <li>{@link Kind#PERMANENT} only where the recipient or this one mail is the cause: a {@code 5xx} refusal of the
 *       recipient ({@code RCPT}), an address that is no address, or a {@code 5xx} after the content was sent
 *       ({@code DATA}).</li>
 *   <li>{@link Kind#PAUSE} where this server's own setup is the cause, which no recipient can change: a refused
 *       sender ({@code MAIL FROM}), a demanded or failed sign-in ({@code 530}, authentication), a refusal to relay
 *       (an enhanced status {@code 5.7.x} or the word "relay" at {@code RCPT}), and any other {@code 5xx} outside
 *       those stages. Every mail waits, untried, until an administrator fixes the setup.</li>
 *   <li>{@link Kind#TRANSIENT} for everything else: {@code 4xx} replies, timeouts, lost or refused connections.</li>
 * </ul>
 * The stage is read from the command that Jakarta Mail's SMTP implementation records with its exceptions; this class
 * reads it through that implementation's public {@code getCommand()} method, as the implementation is a runtime
 * library only.
 *
 * <p>The kept text names the kind of exception and the reply code, never what the server said, which may quote the
 * address.
 *
 * @param kind what the failure means
 * @param text the kind of failure and the reply code, such as {@code SendFailedException 550}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SmtpFailure(@NotNull Kind kind, @NotNull String text) {

    /**
     * The reply code a mail server's answer begins with, and the enhanced status after it, if any.
     */
    @NotNull
    private static final Pattern REPLY = Pattern.compile("^([245][0-9]{2})(?:[ -]([245]\\.[0-9]{1,3}\\.[0-9]{1,3}))?");

    /**
     * Checks the components.
     *
     * @param kind what the failure means
     * @param text the kind of failure and the reply code, such as {@code SendFailedException 550}
     * @throws NullPointerException if an argument is {@code null}
     */
    public SmtpFailure {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
    }

    /**
     * Tells whether another try of this mail is useless.
     *
     * @return {@code true} for {@link Kind#PERMANENT}
     */
    public boolean permanent() {
        return this.kind == Kind.PERMANENT;
    }

    /**
     * Classifies what a try threw.
     *
     * @param failure what went wrong
     * @return the failure
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    public static SmtpFailure of(@NotNull final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        Throwable first = failure;
        if (failure instanceof final MailSendException many && many.getMessageExceptions().length > 0) {
            first = many.getMessageExceptions()[0];
        }
        boolean invalid = false;
        boolean senderStage = false;
        boolean recipientStage = false;
        String reply = null;
        String status = null;
        String command = null;
        String words = "";
        final Set<Throwable> seen = new HashSet<>();
        for (Throwable cause = first; cause != null && seen.add(cause); cause = next(cause)) {
            if (cause instanceof MailAuthenticationException || cause instanceof AuthenticationFailedException) {
                return new SmtpFailure(Kind.PAUSE, failure.getClass().getSimpleName());
            }
            final String name = cause.getClass().getSimpleName();
            senderStage |= "SMTPSenderFailedException".equals(name);
            recipientStage |= "SMTPAddressFailedException".equals(name);
            if (cause instanceof final SendFailedException refused && refused.getInvalidAddresses() != null
                    && refused.getInvalidAddresses().length > 0) {
                invalid = true;
            }
            final String message = Objects.toString(cause.getMessage(), "");
            final Matcher matcher = REPLY.matcher(message);
            if (reply == null && matcher.find()) {
                reply = matcher.group(1);
                status = matcher.group(2);
                command = command(cause);
                words = message.toLowerCase(Locale.ROOT);
            }
        }
        final String text = first.getClass().getSimpleName() + (reply == null ? "" : " " + reply);
        return new SmtpFailure(kind(reply, status, command, words, invalid, senderStage, recipientStage), text);
    }

    /**
     * Decides the kind from what the chain of exceptions told.
     *
     * @param reply          the reply code, {@code null} if the server gave none
     * @param status         the enhanced status, {@code null} if none
     * @param command        the command the reply answered, {@code null} if unknown
     * @param words          the reply in lower case
     * @param invalid        whether an address was invalid
     * @param senderStage    whether the sender was refused
     * @param recipientStage whether a recipient was refused
     * @return the kind
     */
    @NotNull
    private static Kind kind(@Nullable final String reply, @Nullable final String status,
                             @Nullable final String command, @NotNull final String words, final boolean invalid,
                             final boolean senderStage, final boolean recipientStage) {
        final String stage = command == null ? "" : command.toUpperCase(Locale.ROOT);
        if (senderStage || "530".equals(reply)) {
            return Kind.PAUSE;
        }
        if (reply == null) {
            return invalid ? Kind.PERMANENT : Kind.TRANSIENT;
        }
        if (!reply.startsWith("5")) {
            return Kind.TRANSIENT;
        }
        if (recipientStage || invalid || stage.startsWith("RCPT")) {
            final boolean relay = (status != null && status.startsWith("5.7.")) || words.contains("relay");
            return relay ? Kind.PAUSE : Kind.PERMANENT;
        }
        if (".".equals(stage)) {
            return Kind.PERMANENT;
        }
        return Kind.PAUSE;
    }

    /**
     * Reads the SMTP command a failure answered, where Jakarta Mail's SMTP implementation recorded one.
     *
     * @param failure the failure
     * @return the command, such as {@code MAIL FROM:<a@b.example>} or {@code .} for the end of the content;
     *         {@code null} if none is recorded
     */
    @Nullable
    private static String command(@NotNull final Throwable failure) {
        try {
            final Object command = failure.getClass().getMethod("getCommand").invoke(failure);
            return command instanceof final String text ? text : null;
        } catch (final NoSuchMethodException | IllegalAccessException | InvocationTargetException exception) {
            return null;
        }
    }

    /**
     * Returns the next cause, following the chain of mail exceptions too.
     *
     * @param failure the current one
     * @return the next one, {@code null} at the end
     */
    @Nullable
    private static Throwable next(@NotNull final Throwable failure) {
        if (failure instanceof final MessagingException messaging && messaging.getNextException() != null) {
            return messaging.getNextException();
        }
        return failure.getCause();
    }

    /**
     * What a failure means.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * Another try of this mail is useless; it fails for good.
         */
        PERMANENT,

        /**
         * This mail may go through later; it is tried again after a wait.
         */
        TRANSIENT,

        /**
         * This server's setup is the cause; all sending pauses and every mail waits, untried.
         */
        PAUSE
    }
}
