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
 * Versioned stored data: the bridge between Jackson trees and Aether Datafixers, and the step that brings a stored
 * document of an older format version up to the current one.
 *
 * <p>Every document the server keeps as JSON in the database (a proposal's text, a template) carries the number of
 * its format. Reading it runs the data fixes registered for that format from the stored number to the current one, so
 * a format can change without a migration that rewrites every row, and nothing written by an older release is lost.
 */
package de.splatgames.aether.proposals.server.platform.data;
