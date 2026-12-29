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
 * The HTTP side every feature shares: problem documents for failed requests.
 *
 * <p>Services report a refused request by throwing an
 * {@link de.splatgames.aether.proposals.server.platform.web.ApiException}; the
 * {@link de.splatgames.aether.proposals.server.platform.web.ApiProblemHandler} turns it into an RFC 9457 problem
 * document with the HTTP status, a short title and a detail sentence that says what to change. A refusal a client acts
 * on carries a {@link de.splatgames.aether.proposals.server.platform.web.ProblemType}.
 *
 * <p>{@link de.splatgames.aether.proposals.server.platform.web.TrustedProxies} decides whose forwarded headers name the
 * client: only those of the reverse proxies an operator lists, never by default.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.proposals.server.platform.web.ApiException
 * @see de.splatgames.aether.proposals.server.platform.web.ApiProblemHandler
 */
package de.splatgames.aether.proposals.server.platform.web;
