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

/**
 * Who may get a new account on the instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum RegistrationMode {

    /**
     * Anybody registers with an e-mail address and confirms it; invitations work too.
     */
    OPEN,

    /**
     * Nobody registers on their own; the registration page points to an invitation, which an administrator sends.
     */
    INVITATION,

    /**
     * Nobody registers on their own, and the registration page says it is closed. Administrators still bring people
     * in: they create accounts, and their invitations work too.
     */
    CLOSED
}
