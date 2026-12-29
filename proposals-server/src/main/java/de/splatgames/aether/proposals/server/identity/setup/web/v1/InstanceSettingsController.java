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
import de.splatgames.aether.proposals.server.identity.account.AccountRequirements;
import de.splatgames.aether.proposals.server.identity.account.CurrentAccount;
import de.splatgames.aether.proposals.server.identity.account.SecondFactorPolicy;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationMode;
import de.splatgames.aether.proposals.server.identity.registration.RegistrationSettings;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityLogRetention;
import de.splatgames.aether.proposals.server.identity.session.BrowserSession;
import de.splatgames.aether.proposals.server.identity.setup.AgentTokenLifetime;
import de.splatgames.aether.proposals.server.identity.setup.DemoShowcase;
import de.splatgames.aether.proposals.server.identity.setup.InstanceName;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The instance's settings that concern accounts, for its administrators, at {@code /api/v1/instance-settings}.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Instance settings", description = "The name, the public address, the registration mode, the rule on "
        + "second factors and the security log's retention, for administrators.")
@RestController
@RequestMapping(path = "/api/v1/instance-settings", produces = MediaType.APPLICATION_JSON_VALUE)
public class InstanceSettingsController {

    /**
     * The settings.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The registration mode and the mailer.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * The signed-in account.
     */
    @NotNull
    private final CurrentAccount current;

    /**
     * Checks that the sign-in is recent.
     */
    @NotNull
    private final BrowserSession browser;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The rule on second factors and what accounts still have to set up.
     */
    @NotNull
    private final AccountRequirements requirements;

    /**
     * The security log's retention.
     */
    @NotNull
    private final SecurityLogRetention retention;

    /**
     * Bounds the lifetime of agent tokens.
     */
    @NotNull
    private final AgentTokenLifetime tokenLifetime;

    /**
     * The instance's name.
     */
    @NotNull
    private final InstanceName name;

    /**
     * Whether the demo proposal is offered.
     */
    @NotNull
    private final DemoShowcase demo;

    /**
     * Creates the controller.
     *
     * @param settings     the settings
     * @param registration the registration mode and the mailer
     * @param current      the signed-in account
     * @param browser      checks that the sign-in is recent
     * @param events       the security log
     * @param requirements the rule on second factors and what accounts still have to set up
     * @param retention    the security log's retention
     * @param tokenLifetime bounds the lifetime of agent tokens
     * @param name         the instance's name
     * @param demo         whether the demo proposal is offered
     * @throws NullPointerException if an argument is {@code null}
     */
    public InstanceSettingsController(@NotNull final InstanceSettings settings,
                                      @NotNull final RegistrationSettings registration,
                                      @NotNull final CurrentAccount current,
                                      @NotNull final BrowserSession browser,
                                      @NotNull final SecurityEvents events,
                                      @NotNull final AccountRequirements requirements,
                                      @NotNull final SecurityLogRetention retention,
                                      @NotNull final AgentTokenLifetime tokenLifetime,
                                      @NotNull final InstanceName name,
                                      @NotNull final DemoShowcase demo) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.current = Objects.requireNonNull(current, "current");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.events = Objects.requireNonNull(events, "events");
        this.requirements = Objects.requireNonNull(requirements, "requirements");
        this.retention = Objects.requireNonNull(retention, "retention");
        this.tokenLifetime = Objects.requireNonNull(tokenLifetime, "tokenLifetime");
        this.name = Objects.requireNonNull(name, "name");
        this.demo = Objects.requireNonNull(demo, "demo");
    }

    /**
     * Returns the settings.
     *
     * @return the settings
     */
    @NotNull
    @Operation(summary = "Returns the instance settings", description = "The name, the public address, the "
            + "registration mode, whether the instance can send e-mail, the rule on second factors, the security "
            + "log's retention and the longest lifetime of agent tokens.")
    @ApiResponse(responseCode = "200", description = "The settings.")
    @ApiResponse(responseCode = "401", description = "Not signed in.")
    @ApiResponse(responseCode = "403", description = "Not an administrator. The account must first set a sign-in "
            + "method (sign-in-method-required) or a second factor (second-factor-required) while it has none.")
    @GetMapping
    @Transactional(readOnly = true)
    public Settings get() {
        this.current.requireAdministrator();
        return this.view();
    }

    /**
     * Changes the settings.
     *
     * @param body    the settings to change; absent values stay
     * @param request the request, for the recent sign-in
     * @return the settings after the change
     */
    @NotNull
    @Operation(summary = "Changes the instance settings", description = "Changes the values the body carries; absent "
            + "values stay. Changing the public address changes the passkeys' relying party when its host changes: "
            + "passkeys registered under the old host stop working there. Needs a sign-in or a confirmation within "
            + "the last 15 minutes.")
    @ApiResponse(responseCode = "200", description = "The settings after the change.")
    @ApiResponse(responseCode = "401", description = "Not signed in.")
    @ApiResponse(responseCode = "403", description = "Not an administrator, or the sign-in is not recent "
            + "(confirmation-required). The account must first set a sign-in method (sign-in-method-required) or a "
            + "second factor (second-factor-required) while it has none.")
    @ApiResponse(responseCode = "409", description = "The rule on second factors would cover the administrator, who "
            + "has none yet (second-factor-required), or the registration mode OPEN was chosen while the instance "
            + "cannot send mail (mail-unavailable); nothing of the change is stored then.")
    @ApiResponse(responseCode = "422", description = "The name is longer than " + InstanceName.MAX_LENGTH
            + " characters or holds a control character, the public address is not valid, the retention is outside 30 "
            + "to 3650 days, or the longest token lifetime is outside 1 to 3650 days or given together with no bound.")
    @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Transactional
    public Settings change(@NotNull @RequestBody final Change body, @NotNull final HttpServletRequest request) {
        final Account administrator = this.current.requireAdministrator();
        this.browser.requireRecent(request);
        if (body.name() != null && !body.name().strip().equals(this.name.value().orElse(""))) {
            final String stored = this.name.set(body.name(), administrator.id());
            this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(administrator)
                    .detail("setting", InstanceName.SETTING).detail("value", stored.isEmpty() ? "-" : stored)
                    .record();
        }
        if (body.publicAddress() != null) {
            final String address = InstanceSettings.normalizeAddress(body.publicAddress());
            if (!this.settings.publicAddress().map(URI::toString).orElse("").equals(address)) {
                this.settings.set(InstanceSettings.PUBLIC_ADDRESS, address, administrator.id());
                this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(administrator)
                        .detail("setting", InstanceSettings.PUBLIC_ADDRESS).detail("value", address).record();
            }
        }
        if (body.registrationMode() != null) {
            this.registration.changeMode(administrator, body.registrationMode());
        }
        if (body.secondFactorRequired() != null && body.secondFactorRequired() != this.requirements.policy()) {
            if (body.secondFactorRequired().covers(administrator)
                    && !this.requirements.hasSecondFactor(administrator)) {
                throw ApiException.conflict(ProblemType.SECOND_FACTOR_REQUIRED, "Set up your own second factor "
                        + "first; the rule would cover you");
            }
            this.settings.set(SecondFactorPolicy.SETTING, body.secondFactorRequired().name(), administrator.id());
            this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(administrator)
                    .detail("setting", SecondFactorPolicy.SETTING).detail("value", body.secondFactorRequired())
                    .record();
        }
        if (body.securityLogRetentionDays() != null) {
            final int days;
            try {
                days = SecurityLogRetention.requireDays(body.securityLogRetentionDays());
            } catch (final IllegalArgumentException exception) {
                throw ApiException.invalid(exception.getMessage());
            }
            if (days != this.retention.days()) {
                this.settings.set(SecurityLogRetention.SETTING, Integer.toString(days), administrator.id());
                this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(administrator)
                        .detail("setting", SecurityLogRetention.SETTING).detail("value", days).record();
            }
        }
        this.changeTokenLifetime(administrator, body);
        if (body.showDemo() != null && body.showDemo() != this.demo.shown()) {
            this.demo.set(body.showDemo(), administrator.id());
            this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(administrator)
                    .detail("setting", DemoShowcase.SETTING).detail("value", body.showDemo()).record();
        }
        return this.view();
    }

    /**
     * Changes the longest lifetime of agent tokens if the body asks for it.
     *
     * @param administrator the administrator
     * @param body          the change
     * @throws ApiException with status 422 if the body names both a number of days and no bound, or days outside the
     *                      allowed range
     */
    private void changeTokenLifetime(@NotNull final Account administrator, @NotNull final Change body) {
        final boolean unbounded = Boolean.TRUE.equals(body.agentTokenLifetimeUnbounded());
        if (body.agentTokenMaxLifetimeDays() == null && !unbounded) {
            return;
        }
        if (body.agentTokenMaxLifetimeDays() != null && unbounded) {
            throw ApiException.invalid("Give either a longest token lifetime in days or no bound, not both");
        }
        final Integer days = unbounded ? null : body.agentTokenMaxLifetimeDays();
        if (Objects.equals(this.tokenLifetime.maxDays().orElse(null), days)) {
            return;
        }
        final String value;
        try {
            value = this.tokenLifetime.set(days, administrator.id());
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid(exception.getMessage());
        }
        this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(administrator)
                .detail("setting", AgentTokenLifetime.SETTING).detail("value", value).record();
    }

    /**
     * Returns the settings as answered.
     *
     * @return the settings
     */
    @NotNull
    private Settings view() {
        return new Settings(this.name.value().orElse(null),
                this.settings.publicAddress().map(URI::toString).orElse(null), this.registration.mode(),
                this.registration.mailAvailable(), this.requirements.policy(), this.retention.days(),
                this.tokenLifetime.maxDays().orElse(null), this.demo.shown());
    }

    /**
     * The instance settings.
     *
     * @param name             the instance's name, or {@code null} while none is set
     * @param publicAddress    the address people open the instance at, or {@code null} if none is set
     * @param registrationMode who may get a new account
     * @param mailAvailable    whether the instance can send e-mail
     * @param secondFactorRequired     who needs a second factor
     * @param securityLogRetentionDays how many days the security log keeps its entries
     * @param agentTokenMaxLifetimeDays the longest lifetime of an agent token in days, or {@code null} if tokens may
     *                                  also never expire
     * @param showDemo                  whether the start page and the sign-in offer the demo proposal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "The instance settings.")
    public record Settings(@Nullable @Schema(description = "The instance's name, shown on the start page; null while "
                                   + "none is set.", nullable = true, example = "XINI Proposals") String name,
                           @Nullable @Schema(description = "The address people open the instance at; null while none "
                                   + "is set, which links in mails and passkeys need.", nullable = true)
                           String publicAddress,
                           @NotNull @Schema(description = "OPEN: anybody registers; INVITATION: only invited "
                                   + "addresses register; CLOSED: nobody registers on their own. In every mode "
                                   + "administrators create accounts and their invitations work.")
                           RegistrationMode registrationMode,
                           @Schema(description = "Whether the instance can send e-mail.") boolean mailAvailable,
                           @NotNull @Schema(description = "Who needs a second factor: OFF (nobody), ADMINISTRATORS "
                                   + "or EVERYONE. An account the rule covers that has neither an authenticator app "
                                   + "nor a passkey can only set one up after signing in.")
                           SecondFactorPolicy secondFactorRequired,
                           @Schema(description = "How many days the security log keeps its entries.")
                           int securityLogRetentionDays,
                           @Nullable @Schema(description = "The longest lifetime of an agent token, in days; null "
                                   + "when tokens may also never expire. A token created without an expiry ends "
                                   + "after 90 days, or sooner if this is shorter.", nullable = true, example = "365")
                           Integer agentTokenMaxLifetimeDays,
                           @Schema(description = "Whether the start page and the sign-in offer the demo proposal; "
                                   + "false on a fresh instance.") boolean showDemo) {
    }

    /**
     * A change of the settings.
     *
     * @param name             the new name, empty to clear it, or {@code null} to keep it
     * @param publicAddress    the new public address, or {@code null} to keep it
     * @param registrationMode the new registration mode, or {@code null} to keep it
     * @param secondFactorRequired     the new rule on second factors, or {@code null} to keep it
     * @param securityLogRetentionDays the new retention in days, or {@code null} to keep it
     * @param agentTokenMaxLifetimeDays   the new longest lifetime of agent tokens in days, or {@code null} to keep it
     * @param agentTokenLifetimeUnbounded {@code true} to let agent tokens also never expire, else {@code null} or
     *                                    {@code false}
     * @param showDemo                    whether to offer the demo proposal, or {@code null} to keep it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(description = "A change of the instance settings; absent values stay.")
    public record Change(@Nullable @Schema(description = "The new name of the instance, at most "
                                 + InstanceName.MAX_LENGTH + " characters; empty clears it.", nullable = true,
                                 example = "XINI Proposals") String name,
                         @Nullable @Schema(description = "The new public address.", nullable = true,
                                 example = "https://proposals.example.org") String publicAddress,
                         @Nullable @Schema(description = "The new registration mode.", nullable = true)
                         RegistrationMode registrationMode,
                         @Nullable @Schema(description = "The new rule on second factors. The administrator who "
                                 + "sets a rule that covers them needs a second factor first.", nullable = true)
                         SecondFactorPolicy secondFactorRequired,
                         @Nullable @Schema(description = "The new retention of the security log, 30 to 3650 days.",
                                 nullable = true, example = "365") Integer securityLogRetentionDays,
                         @Nullable @Schema(description = "The new longest lifetime of an agent token, 1 to 3650 "
                                 + "days. Not together with agentTokenLifetimeUnbounded.", nullable = true,
                                 example = "365") Integer agentTokenMaxLifetimeDays,
                         @Nullable @Schema(description = "true lets agent tokens also never expire; only an "
                                 + "administrator can allow this. Not together with agentTokenMaxLifetimeDays.",
                                 nullable = true) Boolean agentTokenLifetimeUnbounded,
                         @Nullable @Schema(description = "true offers the demo proposal on the start page and the "
                                 + "sign-in, false hides it.", nullable = true) Boolean showDemo) {
    }
}
