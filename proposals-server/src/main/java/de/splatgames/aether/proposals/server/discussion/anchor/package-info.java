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
 * Quotes of the proposal text and how they follow later versions.
 *
 * <p>{@link de.splatgames.aether.proposals.server.discussion.anchor.AnchorMapper} is pure: it places a quote and
 * follows it version by version through the core's text diff, then an exact search, then a strict approximate one,
 * and marks it outdated when nothing is found. A quote never vanishes; its original words are kept forever.
 */
package de.splatgames.aether.proposals.server.discussion.anchor;
