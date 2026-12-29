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
 * The search index of the proposals: one row per proposal beside it, kept in step in the changing transaction.
 *
 * <p>{@link de.splatgames.aether.proposals.server.search.index.SearchIndex} listens to every change of a proposal and
 * to new posts in its discussion, and writes the row again; {@link
 * de.splatgames.aether.proposals.server.search.index.IndexText} turns stored text into the plain text the index holds.
 */
package de.splatgames.aether.proposals.server.search.index;
