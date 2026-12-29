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
import de.splatgames.aether.proposals.server.identity.account.AccountView;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.identity.setup.Setup;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The first run of an instance at {@code /api/v1/setup}: while the instance has no account, it creates the first
 * administrator, names the instance, chooses how new accounts come about, and signs the browser in.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Setup", description = "The first run of a fresh instance.")
@RestController
@RequestMapping(path = "/api/v1/setup", produces = MediaType.APPLICATION_JSON_VALUE)
public class SetupController {

    /**
     * Runs the setup.
     */
    @NotNull
    private final Setup setup;

    /**
     * Signs the browser in.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * Knows whether the server's configuration names the public address already.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Creates the controller.
     *
     * @param setup    runs the setup
     * @param browser  signs the browser in
     * @param settings knows the public address the configuration names
     * @throws NullPointerException if an argument is {@code null}
     */
    public SetupController(@NotNull final Setup setup,
                           @NotNull final BrowserSession browser,
                           @NotNull final InstanceSettings settings) {
        this.setup = Objects.requireNonNull(setup, "setup");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Tells whether the instance needs its setup.
     *
     * @param csrf the CSRF token, loaded so its cookie is set
     * @return the status
     */
    @NotNull
    @Operation(summary = "Tells whether the setup is needed", description = "True while the instance has no "
            + "account. While it waits for its setup, it also tells the public address the server's configuration "
            + "names, so the setup page asks for one only when there is none. Also sets the XSRF-TOKEN cookie.")
    @ApiResponse(responseCode = "200", description = "The setup status.")
    @GetMapping
    public Status status(@NotNull final CsrfToken csrf) {
        csrf.getToken();
        final boolean required = this.setup.required();
        return new Status(required, this.setup.tokenRequired(), required && this.setup.tokenDrawn(), required
                ? this.settings.publicAddress().map(URI::toString).orElse(null) : null);
    }

    /**
     * Creates the first administrator and signs the browser in.
     *
     * @param body     the administrator, the public address, the instance's name and the registration mode
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so its new cookie is set
     * @return the administrator
     */
    @NotNull
    @Operation(summary = "Creates the first administrator", description = "Works only while the instance has no "
            + "account; two setups at the same time cannot both succeed, and afterwards it answers setup-done. Stores "
            + "the public address, the instance's name and the registration mode if given, all in one transaction, "
            + "and signs the browser in as the new administrator. The body must carry the setup token: the value of "
            + "PROPOSALS_SETUP_TOKEN, or, when that is not set, the token the server wrote to its log at start.")
    @ApiResponse(responseCode = "201", description = "The administrator; the browser is signed in.")
    @ApiResponse(responseCode = "403", description = "The setup token is missing or wrong.")
    @ApiResponse(responseCode = "409", description = "The instance is set up already (setup-done); said before any "
            + "token is looked at. Or the registration mode OPEN was chosen while the instance cannot send mail "
            + "(mail-unavailable).")
    @ApiResponse(responseCode = "422", description = "A value is missing or breaks a rule.")
    @ApiResponse(responseCode = "429", description = "Too many setups from this address; the Retry-After header says "
            + "how long to wait.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountView run(@NotNull @RequestBody final SetupRequest body,
                           @NotNull final HttpServletRequest request,
                           @NotNull final HttpServletResponse response,
                           @NotNull final CsrfToken csrf) {
        final Account administrator = this.setup.run(new Setup.Request(body.username(), body.displayName(),
                body.email(), body.password(), body.publicAddress(), body.token(), body.instanceName(),
                body.registrationMode()), request.getRemoteAddr());
        this.browser.signIn(administrator, request, response);
        csrf.getToken();
        return AccountView.of(administrator);
    }

    /**
     * Whether the instance needs its setup.
     *
     * @param required      {@code true} while the instance has no account
     * @param tokenRequired {@code true} if the setup needs the server's setup token; always, kept for clients
     * @param tokenInLog    {@code true} while the setup is needed and the token is one the server drew at start and
     *                      wrote to its log, because {@code PROPOSALS_SETUP_TOKEN} is not set
     * @param publicAddress the public address the instance knows already, from its configuration, while it waits for
     *                      its setup; {@code null} if it knows none or is set up
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "Whether the instance needs its setup.")
    public record Status(@Schema(description = "True while the instance has no account.") boolean required,
                         @Schema(description = "True if the setup needs the server's setup token; always true.")
                         boolean tokenRequired,
                         @Schema(description = "True while the setup is needed and the token is one the server "
                                 + "drew at start and wrote to its log, because PROPOSALS_SETUP_TOKEN is not set; "
                                 + "false when the token is the value of PROPOSALS_SETUP_TOKEN.")
                         boolean tokenInLog,
                         @Nullable @Schema(description = "While the setup is needed: the public address the server "
                                 + "already knows from its configuration (PROPOSALS_PUBLIC_ADDRESS); null if it knows "
                                 + "none, and always null once the instance is set up.", nullable = true)
                         String publicAddress) {
    }

    /**
     * What the setup sends.
     *
     * @param username         the administrator's username
     * @param displayName      the administrator's display name; the username if absent
     * @param email            the administrator's e-mail address, or {@code null}
     * @param password         the administrator's password
     * @param publicAddress    the address people open the instance at, or {@code null} to set it later
     * @param token            the setup token, if the server asks for one
     * @param instanceName     the instance's name, or {@code null} to leave it unnamed
     * @param registrationMode how new accounts come about, or {@code null} for the default, closed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The first administrator, the instance's public address and name, and the registration "
            + "mode.")
    public record SetupRequest(@Nullable @Schema(description = "The administrator's username: 3 to 32 lower-case "
                                       + "letters, digits, dots, dashes or underscores.", example = "ada")
                               String username,
                               @Nullable @Schema(description = "The administrator's display name; the username if "
                                       + "absent.", example = "Ada Lovelace") String displayName,
                               @Nullable @Schema(description = "The administrator's e-mail address.",
                                       nullable = true) String email,
                               @Nullable @Schema(description = "The administrator's password, at least 12 "
                                       + "characters.") String password,
                               @Nullable @Schema(description = "The address people open the instance at.",
                                       example = "https://proposals.example.org", nullable = true)
                               String publicAddress,
                               @Nullable @Schema(description = "The setup token: the value of "
                                       + "PROPOSALS_SETUP_TOKEN, or the one the server wrote to its log at start.",
                                       nullable = true) String token,
                               @Nullable @Schema(description = "The instance's name, shown on the start page; at "
                                       + "most 80 characters. Absent or blank leaves the instance unnamed.",
                                       example = "Aether Proposals", nullable = true) String instanceName,
                               @Nullable @Schema(description = "How new accounts come about. OPEN: anybody "
                                       + "registers with a confirmed address; INVITATION: only invited addresses; "
                                       + "CLOSED: only administrators create accounts. Absent keeps CLOSED.",
                                       nullable = true) RegistrationMode registrationMode) {

        /**
         * Returns the request without the password and the token.
         *
         * @return the username and the address
         */
        @NotNull
        @Override
        public String toString() {
            return "SetupRequest[" + this.username + ", " + this.publicAddress + "]";
        }
    }
}
