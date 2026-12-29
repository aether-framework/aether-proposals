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
 * Proposals: numbered per project, written as a shared draft and published as immutable versions, moved through the
 * template's states, with positions per person and version and a decision trail.
 *
 * <p>Sub-packages by concept: {@code content} (the text and its stored form), {@code revision} (published versions),
 * {@code diff} (what changed between versions), {@code position} (support, concern, objection), {@code workflow}
 * (state changes, their rules and the trail) and {@code web} (the REST API). This package holds the proposal itself,
 * its storage and the service that creates, reads, edits and publishes it.
 */
package de.splatgames.aether.proposals.server.proposal;
