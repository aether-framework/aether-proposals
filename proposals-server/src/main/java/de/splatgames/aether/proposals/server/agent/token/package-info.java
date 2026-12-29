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
 * Personal agent tokens: a person creates, names, scopes and revokes them; only their hash is stored, and the token is
 * shown once.
 *
 * <p>A token is checked on every request, so revoking it or reaching its expiry refuses the next call at once. Creating
 * and revoking a token is written to the security log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.agent.token;
