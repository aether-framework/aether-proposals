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
 * The REST API through which a signed-in person manages their agent tokens.
 *
 * <p>Only a browser session reaches it: an agent token is accepted on the MCP endpoint alone, so an agent can never
 * create, see or revoke the tokens agents run on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.agent.token.web;
