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
 * The security log: a record of everything that touches the security of an account or of the instance, such as
 * sign-ins, failed attempts, changed passwords and second factors, role changes and changed providers. Entries are
 * never changed; {@link de.splatgames.aether.proposals.server.identity.securitylog.SecurityLogRetention} prunes those
 * older than the retention an administrator sets, and the pruning itself is logged.
 *
 * <p>Services write through {@link de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents}; an
 * administrator reads the log at {@code GET /api/v1/security-events}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.identity.securitylog;
