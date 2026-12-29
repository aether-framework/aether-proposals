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
 * The Model Context Protocol endpoint: tools, resources and the catalog that maps every REST operation a person has to
 * a tool, or records why it has none.
 *
 * <p>A tool is a REST operation: it calls the same controller method with the same arguments, so the agent meets
 * exactly the checks, refusals and results the person meets. Refusals come back as the operation's problem document.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.agent.mcp;
