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

package de.splatgames.aether.proposals.server.testing;

import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * A mail server in the test JVM that keeps what it gets and can behave badly on purpose. It listens on the loopback
 * interface only; nothing leaves the machine.
 *
 * <p>It speaks just enough SMTP for Jakarta Mail: greeting, {@code EHLO}, {@code MAIL}, {@code RCPT}, {@code DATA},
 * {@code QUIT}. How it answers is set by a {@link Mood} for the next connections, and per recipient by
 * {@link #refuse(String, int)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SmtpDouble implements AutoCloseable {

    /**
     * How long a test waits for a mail.
     */
    @NotNull
    private static final Duration PATIENCE = Duration.ofSeconds(10);

    /**
     * Listens for the server under test.
     */
    @NotNull
    private final ServerSocket socket;

    /**
     * The open connections, closed with the double.
     */
    @NotNull
    private final List<Socket> open = new CopyOnWriteArrayList<>();

    /**
     * What arrived and was not taken by {@link #next()} yet.
     */
    @NotNull
    private final BlockingQueue<Letter> letters = new LinkedBlockingQueue<>();

    /**
     * Everything that arrived since the last {@link #reset()}.
     */
    @NotNull
    private final List<Letter> received = new CopyOnWriteArrayList<>();

    /**
     * Reply codes to {@code RCPT} by recipient in lower case.
     */
    @NotNull
    private final Map<String, Integer> refusals = new ConcurrentHashMap<>();

    /**
     * How many connections there were.
     */
    @NotNull
    private final AtomicInteger connections = new AtomicInteger();

    /**
     * How the double answers new connections.
     */
    @NotNull
    private volatile Mood mood = Mood.FRIENDLY;

    /**
     * Starts the double on a free loopback port.
     *
     * @throws IllegalStateException if no port can be opened
     */
    public SmtpDouble() {
        try {
            this.socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        } catch (final IOException exception) {
            throw new IllegalStateException("the SMTP double could not start", exception);
        }
        Thread.ofVirtual().name("smtp-double").start(this::listen);
    }

    /**
     * How the double behaves.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Mood {

        /**
         * Takes every mail.
         */
        FRIENDLY,

        /**
         * Asks to come back later: {@code 451} to {@code RCPT}.
         */
        BUSY,

        /**
         * Knows no recipient: {@code 550} to {@code RCPT}.
         */
        KNOWS_NOBODY,

        /**
         * Refuses the content for good: {@code 554} after {@code DATA}.
         */
        REJECTS_CONTENT,

        /**
         * Accepts connections and never says a word.
         */
        SILENT,

        /**
         * Takes the mail, then breaks the connection before it says so.
         */
        BREAKING,

        /**
         * Refuses the sender, as with a wrong {@code proposals.mail.from}: {@code 550 5.7.1} to {@code MAIL}.
         */
        REFUSES_SENDER,

        /**
         * Wants a sign-in first, as with missing credentials: {@code 530 5.7.0} to {@code MAIL}.
         */
        WANTS_SIGN_IN,

        /**
         * Does not relay for this sender, as with a wrong mail server: {@code 554 5.7.1} to {@code RCPT}.
         */
        DENIES_RELAY
    }

    /**
     * A mail that arrived.
     *
     * @param from    the envelope sender
     * @param to      the envelope recipient
     * @param message  the mail
     * @param answered whether the double confirmed it with {@code 250}; {@code false} when it broke the connection
     *                 instead, so the sender cannot know the mail arrived
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Letter(@NotNull String from, @NotNull String to, @NotNull MimeMessage message, boolean answered) {

        /**
         * Returns a header.
         *
         * @param name its name
         * @return its values joined by commas, empty without one
         */
        @NotNull
        public String header(@NotNull final String name) {
            try {
                final String value = this.message.getHeader(name, ",");
                return value == null ? "" : value;
            } catch (final MessagingException exception) {
                throw new IllegalStateException(exception);
            }
        }

        /**
         * Returns the decoded subject.
         *
         * @return the subject
         */
        @NotNull
        public String subject() {
            try {
                return this.message.getSubject();
            } catch (final MessagingException exception) {
                throw new IllegalStateException(exception);
            }
        }

        /**
         * Returns the plain text part.
         *
         * @return the text with LF line ends
         */
        @NotNull
        public String plain() {
            return this.part(0);
        }

        /**
         * Returns the HTML part.
         *
         * @return the HTML with LF line ends
         */
        @NotNull
        public String html() {
            return this.part(1);
        }

        /**
         * Returns one part of the multipart body.
         *
         * @param index which one
         * @return its text with LF line ends
         */
        @NotNull
        private String part(final int index) {
            try {
                return ((Multipart) this.message.getContent()).getBodyPart(index).getContent().toString()
                        .replace("\r\n", "\n");
            } catch (final IOException | MessagingException exception) {
                throw new IllegalStateException(exception);
            }
        }
    }

    /**
     * Returns the port.
     *
     * @return the port on the loopback interface
     */
    public int port() {
        return this.socket.getLocalPort();
    }

    /**
     * Makes a mail sender for this double with Jakarta Mail's own bounds.
     *
     * @param timeoutMillis the connect, read and write timeout of the client, 0 for none
     * @return the sender
     */
    @NotNull
    public JavaMailSenderImpl sender(final int timeoutMillis) {
        final JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("127.0.0.1");
        sender.setPort(this.port());
        final Properties properties = new Properties();
        if (timeoutMillis > 0) {
            properties.setProperty("mail.smtp.connectiontimeout", Integer.toString(timeoutMillis));
            properties.setProperty("mail.smtp.timeout", Integer.toString(timeoutMillis));
            properties.setProperty("mail.smtp.writetimeout", Integer.toString(timeoutMillis));
        }
        sender.setJavaMailProperties(properties);
        return sender;
    }

    /**
     * Changes how the double answers from the next connection on.
     *
     * @param next the new behavior
     */
    public void mood(@NotNull final Mood next) {
        this.mood = next;
    }

    /**
     * Answers {@code RCPT} for one recipient with a reply code, whatever the mood.
     *
     * @param recipient the address
     * @param code      the reply code, such as {@code 550} or {@code 451}
     */
    public void refuse(@NotNull final String recipient, final int code) {
        this.refusals.put(recipient.toLowerCase(Locale.ROOT), code);
    }

    /**
     * Returns how many connections there were.
     *
     * @return the number since the double started
     */
    public int connections() {
        return this.connections.get();
    }

    /**
     * Forgets what arrived and the refusals, and is friendly again.
     */
    public void reset() {
        this.mood = Mood.FRIENDLY;
        this.refusals.clear();
        this.letters.clear();
        this.received.clear();
    }

    /**
     * Waits a bounded time for the next mail.
     *
     * @return the mail
     * @throws AssertionError if none arrives within ten seconds
     */
    @NotNull
    public Letter next() {
        try {
            final Letter letter = this.letters.poll(PATIENCE.toMillis(), TimeUnit.MILLISECONDS);
            if (letter == null) {
                throw new AssertionError("no mail arrived within " + PATIENCE);
            }
            return letter;
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Returns every mail that arrived since the last reset, in the order of arrival.
     *
     * @return a snapshot of the mails
     */
    @NotNull
    public List<Letter> received() {
        return List.copyOf(this.received);
    }

    /**
     * Stops the double and breaks its connections. Calling it again does nothing.
     */
    @Override
    public void close() {
        try {
            this.socket.close();
            for (final Socket connection : this.open) {
                connection.close();
            }
        } catch (final IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Takes connections until the double stops.
     */
    private void listen() {
        while (!this.socket.isClosed()) {
            try {
                final Socket connection = this.socket.accept();
                this.connections.incrementAndGet();
                this.open.add(connection);
                Thread.ofVirtual().start(() -> this.talk(connection));
            } catch (final IOException exception) {
                return;
            }
        }
    }

    /**
     * Speaks SMTP on one connection.
     *
     * @param connection the connection
     */
    private void talk(@NotNull final Socket connection) {
        final Mood now = this.mood;
        if (now == Mood.SILENT) {
            return;
        }
        try (connection;
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(connection.getInputStream(), StandardCharsets.ISO_8859_1));
                PrintStream out = new PrintStream(connection.getOutputStream(), true, StandardCharsets.ISO_8859_1)) {
            String from = "";
            String to = "";
            out.print("220 smtp-double\r\n");
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                final String command = line.length() < 4 ? line : line.substring(0, 4).toUpperCase(Locale.ROOT);
                switch (command) {
                    case "MAIL" -> {
                        from = line.replaceFirst(".*<(.*)>.*", "$1");
                        out.print(switch (now) {
                            case REFUSES_SENDER -> "550 5.7.1 <" + from + ">: Sender address rejected\r\n";
                            case WANTS_SIGN_IN -> "530 5.7.0 Authentication required\r\n";
                            default -> "250 ok\r\n";
                        });
                    }
                    case "RCPT" -> {
                        to = line.replaceFirst(".*<(.*)>.*", "$1");
                        out.print(this.rcptReply(now, to));
                    }
                    case "DATA" -> {
                        out.print("354 go on\r\n");
                        final MimeMessage message = read(in);
                        if (now == Mood.BREAKING) {
                            this.arrived(new Letter(from, to, message, false));
                            return;
                        }
                        if (now == Mood.REJECTS_CONTENT) {
                            out.print("554 content refused\r\n");
                            continue;
                        }
                        this.arrived(new Letter(from, to, message, true));
                        out.print("250 ok\r\n");
                    }
                    case "QUIT" -> {
                        out.print("221 bye\r\n");
                        return;
                    }
                    default -> out.print("250 ok\r\n");
                }
            }
        } catch (final IOException | MessagingException exception) {
            // The other side hung up, or the test closed the double.
        } finally {
            this.open.remove(connection);
        }
    }

    /**
     * Notes a mail that arrived.
     *
     * @param letter the mail
     */
    private void arrived(@NotNull final Letter letter) {
        this.received.add(letter);
        this.letters.add(letter);
    }

    /**
     * Chooses the reply to {@code RCPT}.
     *
     * @param now the mood of the connection
     * @param to  the recipient
     * @return the reply line
     */
    @NotNull
    private String rcptReply(@NotNull final Mood now, @NotNull final String to) {
        final @Nullable Integer code = this.refusals.get(to.toLowerCase(Locale.ROOT));
        if (code != null) {
            return code + " <" + to + "> refused\r\n";
        }
        return switch (now) {
            case BUSY -> "451 later\r\n";
            case KNOWS_NOBODY -> "550 5.1.1 <" + to + "> unknown\r\n";
            case DENIES_RELAY -> "554 5.7.1 <" + to + ">: Relay access denied\r\n";
            default -> "250 ok\r\n";
        };
    }

    /**
     * Reads a mail after {@code DATA}, undoing the dot-stuffing.
     *
     * @param in what the other side sends
     * @return the mail
     * @throws IOException        if the connection breaks
     * @throws MessagingException if it is no mail
     */
    @NotNull
    private static MimeMessage read(@NotNull final BufferedReader in) throws IOException, MessagingException {
        final StringBuilder source = new StringBuilder();
        for (String line = in.readLine(); line != null && !".".equals(line); line = in.readLine()) {
            source.append(line.startsWith(".") ? line.substring(1) : line).append("\r\n");
        }
        return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(source.toString().getBytes(StandardCharsets.ISO_8859_1)));
    }
}
