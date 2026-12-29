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

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;
import java.net.SocketTimeoutException;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;

/**
 * Checks which failures are worth another try, which pause the outbox, and that the kept text holds no words of the
 * mail server. The stages of a real conversation are checked against the SMTP double in {@code OutboxPauseTest}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SmtpFailureTest {

    @Test
    @DisplayName("a refused recipient is permanent, unless the refusal is about relaying; the text keeps kind and code")
    void recipient() throws Exception {
        assertThat(SmtpFailure.of(refused("550 5.1.1 <ada@example.org> unknown")))
                .isEqualTo(new SmtpFailure(SmtpFailure.Kind.PERMANENT, "SendFailedException 550"));
        assertThat(SmtpFailure.of(refused("554 5.7.1 <ada@example.org>: Relay access denied")).kind())
                .isEqualTo(SmtpFailure.Kind.PAUSE);
        assertThat(SmtpFailure.of(refused("550 relaying not allowed")).kind()).isEqualTo(SmtpFailure.Kind.PAUSE);
    }

    @Test
    @DisplayName("4xx replies, timeouts and lost connections are worth another try of the same mail")
    void temporary() {
        assertThat(SmtpFailure.of(new MessagingException("451 later"))).isEqualTo(
                new SmtpFailure(SmtpFailure.Kind.TRANSIENT, "MessagingException 451"));
        assertThat(SmtpFailure.of(new MessagingException("Exception reading response",
                new SocketTimeoutException("Read timed out"))))
                .isEqualTo(new SmtpFailure(SmtpFailure.Kind.TRANSIENT, "MessagingException"));
    }

    @Test
    @DisplayName("a refused sign-in, a demanded one and a 5xx of no known stage pause the outbox")
    void pause() {
        assertThat(SmtpFailure.of(new MailAuthenticationException("535 5.7.8 bad credentials")))
                .isEqualTo(new SmtpFailure(SmtpFailure.Kind.PAUSE, "MailAuthenticationException"));
        assertThat(SmtpFailure.of(new MessagingException("530 5.7.0 Authentication required")).kind())
                .isEqualTo(SmtpFailure.Kind.PAUSE);
        assertThat(SmtpFailure.of(new MailSendException(Map.<Object, Exception>of("message",
                new MessagingException("554 no service"))))).isEqualTo(
                new SmtpFailure(SmtpFailure.Kind.PAUSE, "MessagingException 554"));
        assertThat(SmtpFailure.of(new MessagingException("554 no service")).permanent()).isFalse();
    }

    /**
     * Makes the exception Jakarta Mail throws for a refused recipient.
     *
     * @param reply what the server answered
     * @return the exception
     * @throws Exception if the address cannot be made
     */
    @NotNull
    private static SendFailedException refused(@NotNull final String reply) throws Exception {
        return new SendFailedException("Invalid Addresses", new MessagingException(reply), new Address[0],
                new Address[0], new Address[] {new InternetAddress("ada@example.org")});
    }
}
