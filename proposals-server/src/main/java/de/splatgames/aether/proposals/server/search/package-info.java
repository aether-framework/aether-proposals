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
 * Search over a project's proposals: the query is parsed, resolved against the project's template and run against
 * the search index.
 *
 * <p>{@link de.splatgames.aether.proposals.server.search.ProposalSearch} runs a search and counts the default views;
 * {@link de.splatgames.aether.proposals.server.search.Snippets} cuts the short text around the first match. The
 * query language lives in {@code search.query}, the index in {@code search.index}, the views people save in
 * {@code search.view} and the REST endpoints in {@code search.web}.
 */
package de.splatgames.aether.proposals.server.search;
