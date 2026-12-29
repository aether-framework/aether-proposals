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


package de.splatgames.aether.proposals.server.exchange.archive;

/**
 * The bounds an uploaded archive is read within. They are checked against the bytes actually unpacked, never against
 * the sizes the archive claims, so an archive that unpacks to far more than it says (a zip bomb) is stopped at the
 * bound.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param entries    the most entries, folders included
 * @param entryBytes the most bytes one file unpacks to
 * @param totalBytes the most bytes all files together unpack to
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ArchiveLimits(int entries, int entryBytes, long totalBytes) {

    /**
     * The bounds of an import: 2,000 entries, 4 MiB per file, 32 MiB in all.
     */
    public static final ArchiveLimits IMPORT = new ArchiveLimits(2_000, 4 * 1024 * 1024, 32L * 1024 * 1024);

    /**
     * Checks the bounds.
     *
     * @param entries    the most entries, folders included
     * @param entryBytes the most bytes one file unpacks to
     * @param totalBytes the most bytes all files together unpack to
     * @throws IllegalArgumentException if a bound is below 1 or one file may be larger than all together
     */
    public ArchiveLimits {
        if (entries < 1 || entryBytes < 1 || totalBytes < entryBytes) {
            throw new IllegalArgumentException("Archive limits must be positive and one file no larger than all");
        }
    }
}
