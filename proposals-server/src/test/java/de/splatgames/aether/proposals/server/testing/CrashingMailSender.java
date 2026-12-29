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

import jakarta.mail.internet.MimeMessage;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * A mail sender that hands mails to a real one and then, while a flag is set, throws a {@link SimulatedCrash}: as if
 * the server stopped right after the mail server accepted the mail and before anything was written down.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CrashingMailSender extends JavaMailSenderImpl {

    /**
     * The sender that really sends.
     */
    @NotNull
    private final JavaMailSenderImpl real;

    /**
     * Whether to throw after the send.
     */
    @NotNull
    private final AtomicBoolean crash;

    /**
     * Creates the sender; it creates messages like the real one, with the same host and port.
     *
     * @param real  the sender that really sends
     * @param crash whether to throw after the send, read at every send
     */
    public CrashingMailSender(@NotNull final JavaMailSenderImpl real, @NotNull final AtomicBoolean crash) {
        this.real = real;
        this.crash = crash;
        this.setHost(real.getHost());
        this.setPort(real.getPort());
    }

    /**
     * Sends through the real sender, then throws while the flag is set.
     *
     * @param messages the messages
     * @throws MailException   if the real sender fails
     * @throws SimulatedCrash after a successful send while the flag is set
     */
    @Override
    public void send(@NotNull final MimeMessage... messages) throws MailException {
        this.real.send(messages);
        if (this.crash.get()) {
            throw new SimulatedCrash();
        }
    }

    /**
     * Stands for a server that stops at once: an error, which the delivery does not catch, so the mail keeps its
     * lease as after a real crash.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class SimulatedCrash extends Error {

        /**
         * The version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the error.
         */
        public SimulatedCrash() {
            super("the server stopped between send and mark");
        }
    }
}
