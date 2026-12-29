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
 * Accounts and how people sign in.
 *
 * <ul>
 *   <li>{@code account}: accounts, their instance role (administrator or member) and the rules for names, addresses
 *       and passwords;</li>
 *   <li>{@code session}: the security rules, browser sessions, password sign-in and its throttle;</li>
 *   <li>{@code secondfactor}: authenticator apps (TOTP), recovery codes and passkeys;</li>
 *   <li>{@code provider}: sign-in through external providers (OpenID Connect and GitHub);</li>
 *   <li>{@code registration}: self-registration with e-mail confirmation, and invitations;</li>
 *   <li>{@code setup}: the first administrator and the instance's own settings;</li>
 *   <li>{@code securitylog}: the append-only log of everything that touches an account's security;</li>
 *   <li>{@code secret}: the cipher that seals stored secrets.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.identity;
