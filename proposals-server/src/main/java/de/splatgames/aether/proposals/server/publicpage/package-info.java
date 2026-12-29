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
 * The public pages: what anybody may read of public projects, drawn by the server so it reads without scripts and
 * gives link previews.
 *
 * <p>A project's proposals, a proposal with its newest version, its decision and its discussion, a proposal's
 * history, a project's discussions and a discussion are answered on the browser application's own addresses.
 * {@link de.splatgames.aether.proposals.server.publicpage.PublicPageRoutes} decides the answer,
 * {@link de.splatgames.aether.proposals.server.publicpage.PublicPageReader} reads what a page shows as nobody signed
 * in, and {@link de.splatgames.aether.proposals.server.publicpage.PublicPageWriter} writes it, escaping every text.
 * {@link de.splatgames.aether.proposals.server.publicpage.EntryPageRoutes} does the same for the start page, the list
 * of projects and the sign-in, which name the instance and list its public projects.
 * Writing and everything else that acts stays with the browser application.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.publicpage;
