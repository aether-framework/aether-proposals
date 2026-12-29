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
 * The seam for permissions: who may read a project and act in it. The proposal process asks {@link
 * de.splatgames.aether.proposals.server.project.access.ProposalPermissions} before every read and write; the rules of
 * the process itself (only authors edit a draft, only the roles a transition names move a proposal) come on top and
 * are checked by the process.
 */
package de.splatgames.aether.proposals.server.project.access;
