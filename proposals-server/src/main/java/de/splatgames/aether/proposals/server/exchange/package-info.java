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
 * Proposals as files: importing a folder of Markdown proposal files into a project and exporting the project back.
 *
 * <p>{@link de.splatgames.aether.proposals.server.exchange.ExchangeService} runs both. How files look is the project's
 * exchange format ({@code format}), how they are read and written is in {@code markdown}, archives are handled in
 * {@code archive}, the tables in {@code store}, and the REST endpoints in {@code web}. An import never invents history
 * and never overwrites a proposal changed since the file was last imported; an export of an unchanged project gives
 * the same bytes every time.
 */
package de.splatgames.aether.proposals.server.exchange;
