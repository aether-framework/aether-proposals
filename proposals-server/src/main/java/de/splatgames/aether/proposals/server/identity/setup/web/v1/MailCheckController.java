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
package de.splatgames.aether.proposals.server.identity.setup.web.v1;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.platform.mail.Mail;
import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import de.splatgames.aether.proposals.server.platform.mail.MailOutbox;
import de.splatgames.aether.proposals.server.platform.mail.MailSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Shows administrators how the instance sends mail and lets them send themselves a test mail.
 *
 * <p>The mail server is configured in the server's environment ({@code spring.mail.*}, {@code proposals.mail.from}),
 * not here: a password typed into a browser would have to be stored in the database. This endpoint shows what is
 * configured, never the password, so an administrator can check it without access to the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Instance settings", description = "The name, the public address, the registration mode, the rule on "
        + "second factors and the security log's retention, for administrators.")
@RestController
@RequestMapping(path = "/api/v1/instance-settings/mail", produces = MediaType.APPLICATION_JSON_VALUE)
public class MailCheckController {

    /**
     * How long a test mail may wait for the mail server before it is given up.
     */
    @NotNull
    private static final Duration TEST_LIFETIME = Duration.ofHours(1);

    /**
     * The signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * The outbox, which also tells whether there is a mail server.
     */
    @NotNull
    private final MailOutbox outbox;

    /**
     * The configured mail server, as shown.
     */
    @NotNull
    private final MailServer server;

    /**
     * Creates the controller.
     *
     * @param current  the signed-in account
     * @param outbox   the outbox
     * @param settings the mail settings, for the sender
     * @param host     the mail server's host, empty when there is none
     * @param port     the mail server's port
     * @param username the user name at the mail server, empty when there is none
     * @param startTls whether the connection must be encrypted with STARTTLS
     */
    public MailCheckController(@NotNull final CurrentAccount current, @NotNull final MailOutbox outbox,
                               @NotNull final MailSettings settings,
                               @Value("${spring.mail.host:}") @NotNull final String host,
                               @Value("${spring.mail.port:587}") final int port,
                               @Value("${spring.mail.username:}") @NotNull final String username,
                               @Value("${spring.mail.properties.mail.smtp.starttls.required:false}")
                               final boolean startTls) {
        this.current = Objects.requireNonNull(current, "current");
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        final String from = settings.from().isBlank() ? username : settings.from();
        this.server = new MailServer(outbox.available(), blankToNull(host), port, blankToNull(username),
                blankToNull(from), startTls);
    }

    /**
     * Shows how the instance sends mail.
     *
     * @return the configured mail server
     */
    @NotNull
    @Operation(summary = "Shows the mail server", description = "How the instance sends mail: the server, the port, "
            + "the user name, the sender and whether the connection is encrypted. Never the password. The values come "
            + "from the server's environment and are changed there.")
    @ApiResponse(responseCode = "200", description = "The mail server.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator.")
    @GetMapping
    public MailServer read() {
        this.current.requireAdministrator();
        return this.server;
    }

    /**
     * Sends the signed-in administrator a test mail.
     *
     * @param request the request, whose language the mail is written in
     * @return where the mail goes
     */
    @NotNull
    @Operation(summary = "Sends a test mail", description = "Puts a short mail to the signed-in administrator's own "
            + "address into the outbox. It arrives within a minute when the mail server works; if it does not, the "
            + "server's log names the reason.")
    @ApiResponse(responseCode = "202", description = "The mail waits in the outbox.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The account is no administrator.")
    @ApiResponse(responseCode = "409", description = "The instance has no mail server (mail-unavailable).")
    @PostMapping(path = "/test")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    public TestMail test(@NotNull final HttpServletRequest request) {
        final Account administrator = this.current.requireAdministrator();
        if (!this.outbox.available()) {
            throw ApiException.conflict(ProblemType.MAIL_UNAVAILABLE, "The instance has no mail server; set "
                    + "SPRING_MAIL_HOST and restart it.");
        }
        this.outbox.enqueue(Mail.builder(administrator.email(), "identity.test-mail")
                .language(request.getLocale().toLanguageTag())
                .category(MailCategory.TRANSACTIONAL)
                .lifetime(TEST_LIFETIME)
                .build());
        return new TestMail(administrator.email());
    }

    /**
     * Gives {@code null} for a blank text.
     *
     * @param text the text
     * @return the text, or {@code null} when it is blank
     */
    @Nullable
    private static String blankToNull(@NotNull final String text) {
        return text.isBlank() ? null : text;
    }

    /**
     * How the instance sends mail.
     *
     * @param available whether there is a mail server at all
     * @param host      the mail server's host, or {@code null} when there is none
     * @param port      the mail server's port
     * @param username  the user name at the mail server, or {@code null} when it needs none
     * @param from      the sender of the mails, or {@code null} when none is configured
     * @param startTls  whether the connection must be encrypted with STARTTLS
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "How the instance sends mail, as configured in the server's environment.")
    public record MailServer(@Schema(description = "Whether there is a mail server; without one no mail is sent and "
                                     + "mails wait in the outbox.") boolean available,
                             @Nullable @Schema(description = "The mail server's host (SPRING_MAIL_HOST), or null.",
                                     example = "mail.example.org") String host,
                             @Schema(description = "The mail server's port (SPRING_MAIL_PORT).", example = "587")
                             int port,
                             @Nullable @Schema(description = "The user name at the mail server "
                                     + "(SPRING_MAIL_USERNAME), or null.") String username,
                             @Nullable @Schema(description = "The sender of the mails (PROPOSALS_MAIL_FROM, else the "
                                     + "user name), or null.") String from,
                             @Schema(description = "Whether the connection must be encrypted with STARTTLS.")
                             boolean startTls) {
    }

    /**
     * Where a test mail goes.
     *
     * @param recipient the administrator's own address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "Where the test mail goes.")
    public record TestMail(@NotNull @Schema(description = "The administrator's own address.") String recipient) {

        /**
         * Checks the address.
         *
         * @param recipient the address
         */
        public TestMail {
            Objects.requireNonNull(recipient, "recipient");
        }
    }
}
