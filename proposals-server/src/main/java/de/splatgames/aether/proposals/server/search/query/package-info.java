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
 * The search query language of a project's proposals and its parser.
 *
 * <p>{@link de.splatgames.aether.proposals.server.search.query.QueryParser} turns the text a person types into a
 * {@link de.splatgames.aether.proposals.server.search.query.SearchQuery}: words and quoted phrases, filters such as
 * {@code is:review}, number ranges and a sort. It knows nothing of projects or the database; resolving the filters
 * against a template happens in the search itself.
 */
package de.splatgames.aether.proposals.server.search.query;
