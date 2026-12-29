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
 * Browser sessions and signing in: the security filter chain, password hashing, the steps of a sign-in with a second
 * factor, and the recent confirmation sensitive changes need.
 *
 * <h2>Sessions</h2>
 * A signed-in browser holds a server session, stored in PostgreSQL, behind an HTTP-only {@code SameSite=Lax} cookie
 * that is {@code Secure} whenever the public address is {@code https}. Changing requests need the CSRF token: the
 * value of the {@code XSRF-TOKEN} cookie in the {@code X-XSRF-TOKEN} header. A session ends after a period without
 * use and, however busy, after an absolute lifetime.
 *
 * <h2>Access</h2>
 * Every address below {@code /api} needs a signed-in account, except the sign-in, setup and registration addresses,
 * the API description and the health check. An address no controller serves answers {@code 404} whoever asks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.identity.session;
