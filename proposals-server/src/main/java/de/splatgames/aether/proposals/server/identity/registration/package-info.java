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

/**
 * New accounts by self-registration with e-mail confirmation, or by invitation, as the instance's registration mode
 * allows.
 *
 * <h2>Modes</h2>
 * <ul>
 *   <li>{@link de.splatgames.aether.proposals.server.identity.registration.RegistrationMode#OPEN}: anybody registers
 *       with an e-mail address and confirms it through a link; invitations work too.</li>
 *   <li>{@link de.splatgames.aether.proposals.server.identity.registration.RegistrationMode#INVITATION}: only an
 *       invitation an administrator sent leads to an account.</li>
 *   <li>{@link de.splatgames.aether.proposals.server.identity.registration.RegistrationMode#CLOSED}: no new account by
 *       any of these routes, invitations included. The default. Administrators create accounts directly in every
 *       mode.</li>
 * </ul>
 *
 * <h2>Mail</h2>
 * The links go out through a {@link de.splatgames.aether.proposals.server.identity.registration.ConfirmationMailer},
 * which the mail delivery provides. Without one, self-registration is refused; an invitation still answers its link to
 * the administrator, who passes it on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.identity.registration;
