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

package de.splatgames.aether.proposals.server.identity.securitylog;

/**
 * What a security log entry records. The name is stored and sent to clients; a client translates it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum SecurityEventKind {

    /**
     * The first administrator was created.
     */
    SETUP_COMPLETED,

    /**
     * A sign-in finished; detail {@code method} says how ({@code password}, {@code password+totp}, {@code passkey},
     * {@code provider} ...).
     */
    SIGN_IN_SUCCEEDED,

    /**
     * A sign-in or a confirmation was refused; details {@code method} and, where known, {@code reason}.
     */
    SIGN_IN_FAILED,

    /**
     * A sign-in was refused because of too many failures; logged at most once a minute per account and address.
     */
    SIGN_IN_THROTTLED,

    /**
     * The first step of a sign-in succeeded and the second factor is asked for.
     */
    SIGN_IN_SECOND_STEP,

    /**
     * A person confirmed it is them again before a sensitive change.
     */
    SIGN_IN_CONFIRMED,

    /**
     * A browser signed out.
     */
    SIGNED_OUT,

    /**
     * The other sessions of an account were ended; detail {@code count}.
     */
    SESSIONS_ENDED,

    /**
     * An account was created; detail {@code how} ({@code setup}, {@code registration}, {@code invitation},
     * {@code provider}).
     */
    ACCOUNT_CREATED,

    /**
     * An account's password was changed.
     */
    PASSWORD_CHANGED,

    /**
     * An account's instance role changed; details {@code from} and {@code to}.
     */
    ROLE_CHANGED,

    /**
     * An account was disabled.
     */
    ACCOUNT_DISABLED,

    /**
     * A disabled account was enabled again.
     */
    ACCOUNT_ENABLED,

    /**
     * A second factor was added; detail {@code factor} ({@code totp}, {@code passkey}).
     */
    SECOND_FACTOR_ADDED,

    /**
     * A second factor was removed; detail {@code factor}.
     */
    SECOND_FACTOR_REMOVED,

    /**
     * New recovery codes replaced the old ones.
     */
    RECOVERY_CODES_RENEWED,

    /**
     * A recovery code was used to sign in; detail {@code left}.
     */
    RECOVERY_CODE_USED,

    /**
     * A provider identity was connected to an account; details {@code provider} and {@code how}.
     */
    IDENTITY_CONNECTED,

    /**
     * A provider identity was disconnected from an account; detail {@code provider}.
     */
    IDENTITY_DISCONNECTED,

    /**
     * A sign-in provider was set up; detail {@code provider}.
     */
    PROVIDER_CREATED,

    /**
     * A sign-in provider was changed; detail {@code provider}.
     */
    PROVIDER_CHANGED,

    /**
     * A sign-in provider was removed; detail {@code provider}.
     */
    PROVIDER_DELETED,

    /**
     * A setting of the instance changed; details {@code setting} and {@code value}.
     */
    SETTINGS_CHANGED,

    /**
     * Somebody asked to register; the confirmation mail went out. Detail {@code existing} is {@code true} when the
     * address already had an account and that account's owner was told instead.
     */
    REGISTRATION_REQUESTED,

    /**
     * An invitation was sent; detail {@code email}.
     */
    INVITATION_CREATED,

    /**
     * An invitation was withdrawn; detail {@code email}.
     */
    INVITATION_WITHDRAWN,

    /**
     * A password reset link was mailed to the subject. Requests for addresses without an account leave no entry.
     */
    PASSWORD_RESET_REQUESTED,

    /**
     * An administrator made a password reset link for the subject; details {@code mailed} and {@code replaced}.
     * Without a mail server the administrator was shown the link to pass on.
     */
    PASSWORD_RESET_LINK_CREATED,

    /**
     * The subject's password was set with a reset link; detail {@code sessionsEnded}.
     */
    PASSWORD_RESET,

    /**
     * A link to set up the subject's first way to sign in was made; details {@code mailed} and {@code replaced}.
     */
    SETUP_LINK_CREATED,

    /**
     * Old entries of this log were deleted after the retention time; details {@code deleted} and
     * {@code retentionDays}.
     */
    SECURITY_LOG_PRUNED,

    /**
     * The person created a token through which an agent acts for them; details {@code token} (its id), {@code name},
     * {@code scope} and {@code expiresAt}. The token itself is never written down.
     */
    AGENT_TOKEN_CREATED,

    /**
     * The person revoked one of their agent tokens; details {@code token} (its id) and {@code name}.
     */
    AGENT_TOKEN_REVOKED,

    /**
     * The person's feed key was deleted by a step that cleans up after a possible takeover; detail {@code reason}.
     */
    FEED_KEY_REVOKED,

    /**
     * The person asked to change their e-mail address; detail {@code domain} (the new address's domain only).
     */
    EMAIL_CHANGE_REQUESTED,

    /**
     * The person confirmed a new e-mail address from the mail sent to it; detail {@code domain} (the new domain).
     */
    EMAIL_CHANGED
}
