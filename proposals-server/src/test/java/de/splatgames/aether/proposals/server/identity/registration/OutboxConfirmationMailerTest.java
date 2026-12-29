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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.platform.mail.template.RenderedMail;
import de.splatgames.aether.proposals.server.testing.MailRig;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks that the mails about accounts go through the mail outbox: as transactional mails in the person's language,
 * with texts in every language, and living no longer than their link.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class OutboxConfirmationMailerTest {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionOperations transactions;

    private MailRig rig;

    private OutboxConfirmationMailer mailer;

    @BeforeEach
    void build() {
        this.rig = new MailRig(this.jdbc, this.transactions);
        this.rig.clear();
        this.mailer = new OutboxConfirmationMailer(this.rig.outbox, this.rig.clock);
    }

    @AfterEach
    void close() {
        this.rig.clear();
        this.rig.close();
    }

    @Test
    @DisplayName("every kind of mail is stored as a transactional mail in the asked language, until its link expires")
    void enqueuesEveryKind() {
        final Instant expires = this.rig.clock.instant().plus(Duration.ofHours(1));
        for (final ConfirmationMail.Kind kind : ConfirmationMail.Kind.values()) {
            for (final Locale language : new Locale[] {Locale.ENGLISH, Locale.GERMAN}) {
                final String to = kind.name().toLowerCase(Locale.ROOT) + "-" + language + "@example.org";
                this.transactions.executeWithoutResult(status -> this.mailer.send(new ConfirmationMail(kind, to,
                        URI.create("https://proposals.example.org/page#token"), expires, language)));

                final Map<String, Object> row = this.jdbc.sql("SELECT template, language, category, expires_at "
                        + "FROM mail_outbox WHERE recipient = ?").param(to).query().singleRow();
                assertThat(row.get("template")).isEqualTo(OutboxConfirmationMailer.template(kind));
                assertThat(row.get("language")).isEqualTo(language.getLanguage());
                assertThat(row.get("category")).isEqualTo("TRANSACTIONAL");
                if (kind != ConfirmationMail.Kind.ACCOUNT_EXISTS) {
                    assertThat(((Timestamp) row.get("expires_at")).toInstant()).as("%s", kind)
                            .isEqualTo(expires);
                }
            }
        }
    }

    @Test
    @DisplayName("every template renders in English and German with the link as a button and the expiry")
    void rendersEveryKind() {
        for (final ConfirmationMail.Kind kind : ConfirmationMail.Kind.values()) {
            final RenderedMail english = this.render(kind, "en");
            final RenderedMail german = this.render(kind, "de");

            assertThat(english.language()).isEqualTo("en");
            assertThat(german.language()).isEqualTo("de");
            assertThat(german.subject()).as("%s", kind).isNotEqualTo(english.subject());
            assertThat(english.plain()).as("%s", kind).contains("https://proposals.example.org/page#token");
            assertThat(german.plain()).as("%s", kind).contains("https://proposals.example.org/page#token");
            if (kind != ConfirmationMail.Kind.ACCOUNT_EXISTS) {
                assertThat(english.plain()).as("%s", kind).contains("2026-12-27 10:00 UTC");
            }
        }
    }

    @Test
    @DisplayName("the mailer is available exactly when the outbox has a mail server")
    void availability() {
        assertThat(this.mailer.available()).isEqualTo(this.rig.outbox.available());
    }

    /**
     * Renders the mail of a kind.
     *
     * @param kind     the kind
     * @param language the language
     * @return the mail
     */
    @NotNull
    private RenderedMail render(@NotNull final ConfirmationMail.Kind kind, @NotNull final String language) {
        return this.rig.texts.render(OutboxConfirmationMailer.template(kind), language, Map.of("link",
                "https://proposals.example.org/page#token", "until", "2026-12-27 10:00 UTC"));
    }
}
