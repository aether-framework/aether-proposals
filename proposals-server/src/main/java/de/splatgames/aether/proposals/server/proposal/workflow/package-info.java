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
 * How a proposal moves between states: the rules that decide whether a state change may happen (who makes it, which
 * guards pass), the service that makes it, and the decision trail every change leaves behind.
 *
 * <p>{@link de.splatgames.aether.proposals.server.proposal.workflow.TransitionRules} is pure: it judges an attempt
 * from the template and the facts at that moment and never touches the database, so every rule can be tested alone.
 * The trail is append-only; the database refuses to change or delete an entry.
 */
package de.splatgames.aether.proposals.server.proposal.workflow;
