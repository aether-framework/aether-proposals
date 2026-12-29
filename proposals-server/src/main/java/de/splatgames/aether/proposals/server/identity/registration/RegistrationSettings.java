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

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The registration mode of the instance and the mailer, as the registration services need them.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class RegistrationSettings {

    /**
     * The name of the setting with the registration mode.
     */
    @NotNull
    public static final String MODE = "registration.mode";

    /**
     * The instance settings.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The mailer, if the mail delivery provides one.
     */
    @NotNull
    private final ObjectProvider<ConfirmationMailer> mailer;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Creates the component.
     *
     * @param settings the instance settings
     * @param mailer   the mailer, if the mail delivery provides one
     * @param events   the security log
     * @throws NullPointerException if an argument is {@code null}
     */
    public RegistrationSettings(@NotNull final InstanceSettings settings,
                                @NotNull final ObjectProvider<ConfirmationMailer> mailer,
                                @NotNull final SecurityEvents events) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.mailer = Objects.requireNonNull(mailer, "mailer");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Returns the registration mode.
     *
     * @return the stored mode; {@link RegistrationMode#CLOSED} if none or an unknown one is stored
     */
    @NotNull
    @Transactional(readOnly = true)
    public RegistrationMode mode() {
        final String stored = this.settings.get(MODE).orElse("").toUpperCase(Locale.ROOT);
        for (final RegistrationMode mode : RegistrationMode.values()) {
            if (mode.name().equals(stored)) {
                return mode;
            }
        }
        return RegistrationMode.CLOSED;
    }

    /**
     * Changes the registration mode and logs it. Opening registration to anyone needs mail, since every registration
     * is confirmed by e-mail; a mode that is stored already stays, so saving other settings never fails because the
     * mail server went away later.
     *
     * @param actor the administrator
     * @param mode  the new mode
     * @throws NullPointerException if an argument is {@code null}
     * @throws ApiException         with status 409 and {@link ProblemType#MAIL_UNAVAILABLE} if {@code mode} opens
     *                              registration while the instance cannot send mail
     */
    @Transactional
    public void changeMode(@NotNull final Account actor, @NotNull final RegistrationMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (mode == this.mode()) {
            return;
        }
        this.requireMailFor(mode);
        this.settings.set(MODE, mode.name(), actor.id());
        this.events.event(SecurityEventKind.SETTINGS_CHANGED).actor(actor).detail("setting", MODE)
                .detail("value", mode).record();
    }

    /**
     * Refuses a registration mode that needs mail while the instance cannot send any.
     *
     * @param mode the mode to be stored
     * @throws NullPointerException if {@code mode} is {@code null}
     * @throws ApiException         with status 409 and {@link ProblemType#MAIL_UNAVAILABLE} if {@code mode} is
     *                              {@link RegistrationMode#OPEN} and the instance cannot send mail
     */
    public void requireMailFor(@NotNull final RegistrationMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (mode == RegistrationMode.OPEN) {
            this.requireMailer("registration open to anyone needs to confirm each address; set up mail first, or "
                    + "choose invitations");
        }
    }

    /**
     * Returns the mailer, if mails reach anybody.
     *
     * @return the mailer, or empty if the instance cannot send mail
     */
    @NotNull
    public Optional<ConfirmationMailer> mailer() {
        return Optional.ofNullable(this.mailer.getIfAvailable()).filter(ConfirmationMailer::available);
    }

    /**
     * Tells whether the instance can send mail.
     *
     * @return {@code true} if mails reach anybody
     */
    public boolean mailAvailable() {
        return this.mailer().isPresent();
    }

    /**
     * Returns the mailer or refuses the request that needs it.
     *
     * @return the mailer
     * @throws ApiException with status 409 and {@link ProblemType#MAIL_UNAVAILABLE} if there is none
     */
    @NotNull
    public ConfirmationMailer requireMailer() {
        return this.requireMailer("registering needs; ask an administrator for an invitation");
    }

    /**
     * Returns the mailer or refuses the request that needs it, saying what for.
     *
     * @param needs what needs mail and what to do instead, the end of a sentence after "This instance cannot send
     *              e-mail, which"
     * @return the mailer
     * @throws ApiException with status 409 and {@link ProblemType#MAIL_UNAVAILABLE} if there is none
     */
    @NotNull
    public ConfirmationMailer requireMailer(@NotNull final String needs) {
        return this.mailer().orElseThrow(() -> ApiException.conflict(ProblemType.MAIL_UNAVAILABLE, "This instance "
                + "cannot send e-mail, which " + needs));
    }
}
