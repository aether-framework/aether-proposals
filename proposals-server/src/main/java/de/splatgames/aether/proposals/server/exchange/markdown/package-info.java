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
 * Proposal files in Markdown: reading one into the text of a proposal, writing one back, and the generated index.
 *
 * <p>{@link de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileReader} accepts a file only if
 * {@link de.splatgames.aether.proposals.server.exchange.markdown.ProposalFileWriter} writes exactly its bytes again,
 * so an import never reformats a file and an export of imported proposals gives the files back unchanged. Section
 * headings are found outside fenced code only, as
 * {@link de.splatgames.aether.proposals.server.exchange.markdown.Fences} describes. Everything here is pure: no
 * database, no clock, no state.
 */
package de.splatgames.aether.proposals.server.exchange.markdown;
