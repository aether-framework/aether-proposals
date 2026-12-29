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
 * Discussions: the one discussion every proposal has, and general topics before or without a proposal.
 *
 * <p>Discussions of both kinds share one numbering per project. A proposal's discussion is opened by the database
 * together with the proposal, so none is ever missing. A topic can become a proposal once; the two link to each other.
 * {@link de.splatgames.aether.proposals.server.discussion.DiscussionAccess} finds discussions for a person and checks
 * permissions again under the locks a write takes. Locks are always taken in the same order: project, proposal,
 * discussion, posts.
 */
package de.splatgames.aether.proposals.server.discussion;
