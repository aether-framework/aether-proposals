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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Checks that the client timeouts of the mail server connection must fit into the bound of one try.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SmtpConnectionTest {

    @Test
    @DisplayName("the shipped timeouts, 5 + 10 + 10 s, fit into a 30 s try")
    void fits() {
        assertThatCode(() -> SmtpConnection.checkTimeouts(timeouts("5000", "10000", "10000"), Duration.ofSeconds(30)))
                .doesNotThrowAnyException();
        assertThatCode(() -> SmtpConnection.checkTimeouts(timeouts("10000", "10000", "10000"),
                Duration.ofSeconds(30))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("timeouts that add up to more than a try stop the start, naming both settings")
    void tooLong() {
        assertThatThrownBy(() -> SmtpConnection.checkTimeouts(timeouts("5000", "20000", "10000"),
                Duration.ofSeconds(30)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("35000 ms")
                .hasMessageContaining("proposals.mail.try-timeout");
    }

    @Test
    @DisplayName("a missing, zero or malformed timeout stops the start: without it a silent server blocks a sender")
    void missing() {
        final Properties without = timeouts("5000", "10000", "10000");
        without.remove("mail.smtp.writetimeout");

        assertThatThrownBy(() -> SmtpConnection.checkTimeouts(without, Duration.ofSeconds(30)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("mail.smtp.writetimeout");
        assertThatThrownBy(() -> SmtpConnection.checkTimeouts(timeouts("0", "1", "1"), Duration.ofSeconds(30)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("mail.smtp.connectiontimeout");
        assertThatThrownBy(() -> SmtpConnection.checkTimeouts(timeouts("1", "ten", "1"), Duration.ofSeconds(30)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("mail.smtp.timeout");
    }

    @Test
    @DisplayName("a mail server with a user name that is no address and no sender stops the start, naming the fix")
    void senderMissing() {
        assertThatThrownBy(() -> new SmtpConnection(new JavaMailSenderImpl(), "apikey"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PROPOSALS_MAIL_FROM")
                .hasMessageContaining("SPRING_MAIL_USERNAME")
                .hasMessageContaining("\"apikey\"");
        assertThatThrownBy(() -> new SmtpConnection(new JavaMailSenderImpl(), ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PROPOSALS_MAIL_FROM");
    }

    @Test
    @DisplayName("a sender that does not parse stops the start, naming the setting")
    void senderMalformed() {
        assertThatThrownBy(() -> new SmtpConnection(new JavaMailSenderImpl(), "Proposals <proposals@"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PROPOSALS_MAIL_FROM");
    }

    @Test
    @DisplayName("a user name that is a mail address serves as the sender, and no mail server needs none")
    void senderFromUserName() {
        assertThat(new SmtpConnection(new JavaMailSenderImpl(), "proposals@example.org").domain())
                .isEqualTo("example.org");
        assertThat(new SmtpConnection(null, "apikey").available()).isFalse();
    }

    /**
     * Makes Jakarta Mail properties with the three timeouts.
     *
     * @param connect the connection timeout
     * @param read    the read timeout
     * @param write   the write timeout
     * @return the properties
     */
    @NotNull
    private static Properties timeouts(@NotNull final String connect, @NotNull final String read,
                                       @NotNull final String write) {
        final Properties properties = new Properties();
        properties.setProperty("mail.smtp.connectiontimeout", connect);
        properties.setProperty("mail.smtp.timeout", read);
        properties.setProperty("mail.smtp.writetimeout", write);
        return properties;
    }
}
