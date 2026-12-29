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
 * Agents acting for people: the personal tokens a person gives an agent, and the Model Context Protocol endpoint at
 * {@code /mcp} through which the agent works.
 *
 * <p>An agent never has rights of its own. Every call runs as an agent acting for the token's person, through the same
 * controllers and service checks as the person's own requests, and every change it makes is marked as an agent's in
 * the trail and in posts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.agent;
