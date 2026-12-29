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
 * Zip archives of proposal files: reading an upload safely within bounds, and writing an export the same way every
 * time.
 *
 * <p>{@link de.splatgames.aether.proposals.server.exchange.archive.ArchiveReader} refuses paths that leave the archive
 * and counts the bytes it really unpacks against
 * {@link de.splatgames.aether.proposals.server.exchange.archive.ArchiveLimits}, so neither path traversal nor a zip
 * bomb gets past it; {@link de.splatgames.aether.proposals.server.exchange.archive.ArchiveWriter} writes deterministic
 * archives.
 */
package de.splatgames.aether.proposals.server.exchange.archive;
