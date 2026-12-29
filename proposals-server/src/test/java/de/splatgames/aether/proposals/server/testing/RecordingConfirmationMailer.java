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

import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMail;
import de.splatgames.aether.proposals.server.identity.registration.ConfirmationMailer;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The mailer of the test server: keeps every mail whose transaction committed, as a real mailer delivers only those.
 *
 * <p>A test finds its mail by the recipient address, which it makes unique; the server is shared, so mails of other
 * tests are in the list too. {@link #failNext()} makes the next send throw, to check that a registration whose mail
 * cannot be stored is rolled back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RecordingConfirmationMailer implements ConfirmationMailer {

    /**
     * The mails whose transaction committed, oldest first.
     */
    @NotNull
    private final List<ConfirmationMail> sent = new CopyOnWriteArrayList<>();

    /**
     * Whether the next send throws.
     */
    @NotNull
    private final AtomicBoolean failNext = new AtomicBoolean();

    /**
     * Whether the mailer says that mails reach anybody.
     */
    @NotNull
    private final AtomicBoolean available = new AtomicBoolean(true);

    /**
     * How long each send takes, to show that an answer does not wait for it.
     */
    @NotNull
    private final AtomicReference<Duration> delay = new AtomicReference<>(Duration.ZERO);

    /**
     * Creates the mailer.
     */
    public RecordingConfirmationMailer() {
        // Starts empty.
    }

    /**
     * Records the mail when the caller's transaction commits.
     *
     * @param mail the mail
     * @throws IllegalStateException if {@link #failNext()} asked for it
     */
    @Override
    public void send(@NotNull final ConfirmationMail mail) {
        Objects.requireNonNull(mail, "mail");
        final Duration wait = this.delay.get();
        if (!wait.isZero()) {
            try {
                Thread.sleep(wait);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while the test mailer was slow", interrupted);
            }
        }
        if (this.failNext.getAndSet(false)) {
            throw new IllegalStateException("The test mailer refuses this mail");
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A confirmation mail is sent outside a transaction");
        }
        TransactionSynchronizationManager.registerSynchronization(new RecordOnCommit(mail));
    }

    /**
     * Makes the next send throw.
     */
    public void failNext() {
        this.failNext.set(true);
    }

    /**
     * Tells whether mails reach anybody.
     *
     * @return what {@link #available(boolean)} set last; {@code true} at first
     */
    @Override
    public boolean available() {
        return this.available.get();
    }

    /**
     * Sets whether the mailer says that mails reach anybody, for tests of an instance without mail.
     *
     * @param reachable the answer of {@link #available()}
     */
    public void available(final boolean reachable) {
        this.available.set(reachable);
    }

    /**
     * Makes each send take a while, or quick again.
     *
     * @param wait how long each send takes; zero for no wait
     */
    public void slow(@NotNull final Duration wait) {
        this.delay.set(Objects.requireNonNull(wait, "wait"));
    }

    /**
     * Puts the mailer back as it starts: available, quick and not failing.
     */
    public void reset() {
        this.available.set(true);
        this.delay.set(Duration.ZERO);
        this.failNext.set(false);
    }

    /**
     * Waits until a number of mails went to an address, for work the server does after its answer.
     *
     * @param to    the address
     * @param count how many mails are expected in all
     * @param limit the longest wait
     * @return the mails to the address
     * @throws AssertionError if they do not arrive in time
     */
    @NotNull
    public List<ConfirmationMail> await(@NotNull final String to, final int count, @NotNull final Duration limit) {
        final long end = System.nanoTime() + limit.toNanos();
        synchronized (this.sent) {
            while (this.to(to).size() < count) {
                final long left = end - System.nanoTime();
                if (left <= 0) {
                    throw new AssertionError(count + " mails to " + to + " did not arrive within " + limit);
                }
                try {
                    this.sent.wait(Math.max(1, left / 1_000_000));
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("Interrupted while waiting for mail", interrupted);
                }
            }
        }
        return this.to(to);
    }

    /**
     * Returns the mails to an address.
     *
     * @param to the address
     * @return its mails, oldest first
     */
    @NotNull
    public List<ConfirmationMail> to(@NotNull final String to) {
        return this.sent.stream().filter(mail -> mail.to().equals(to)).toList();
    }

    /**
     * Returns the newest mail to an address.
     *
     * @param to the address
     * @return the mail, or empty if none was sent
     */
    @NotNull
    public Optional<ConfirmationMail> last(@NotNull final String to) {
        final List<ConfirmationMail> mails = this.to(to);
        return mails.isEmpty() ? Optional.empty() : Optional.of(mails.getLast());
    }

    /**
     * Returns the token of the newest link to an address: the part after {@code #}.
     *
     * @param to the address
     * @return the token
     * @throws AssertionError if no mail with a token went there
     */
    @NotNull
    public String token(@NotNull final String to) {
        final String fragment = this.last(to).map(mail -> mail.link().getFragment())
                .orElseThrow(() -> new AssertionError("No mail went to " + to));
        if (fragment == null) {
            throw new AssertionError("The last mail to " + to + " carries no token");
        }
        return fragment;
    }

    /**
     * Returns the tokens of every link sent to an address, in the order the mails were recorded. Under concurrent
     * sends the order of recording need not be the order in which the links were stored, so a test that needs the
     * link the server holds picks it from these by its stored hash.
     *
     * @param to the address
     * @return the tokens, the part after {@code #} of each link that has one
     */
    @NotNull
    public List<String> tokens(@NotNull final String to) {
        return this.to(to).stream().map(mail -> mail.link().getFragment()).filter(Objects::nonNull).toList();
    }

    /**
     * Records a mail when its transaction commits.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class RecordOnCommit implements TransactionSynchronization {

        /**
         * The mail.
         */
        @NotNull
        private final ConfirmationMail mail;

        /**
         * Creates the synchronization.
         *
         * @param mail the mail
         */
        RecordOnCommit(@NotNull final ConfirmationMail mail) {
            this.mail = mail;
        }

        /**
         * Records the mail.
         */
        @Override
        public void afterCommit() {
            final List<ConfirmationMail> list = RecordingConfirmationMailer.this.sent;
            synchronized (list) {
                list.add(this.mail);
                list.notifyAll();
            }
        }
    }
}
