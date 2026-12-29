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

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * An uploaded archive that is not read: not a zip archive, too large once unpacked, with too many files, with a path
 * that leaves the archive, or with a file named twice.
 *
 * <p>The message says what is wrong and how to fix it; it never quotes more than one path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ArchiveReader
 */
public final class ArchiveRefusedException extends RuntimeException {

    /**
     * The serialization version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Whether the archive was refused for its size, as opposed to its shape.
     */
    private final boolean tooLarge;

    /**
     * Creates the exception.
     *
     * @param tooLarge whether the archive was refused for its size
     * @param message  what is wrong and how to fix it
     * @throws NullPointerException if {@code message} is {@code null}
     */
    public ArchiveRefusedException(final boolean tooLarge, @NotNull final String message) {
        super(Objects.requireNonNull(message, "message"), null, false, false);
        this.tooLarge = tooLarge;
    }

    /**
     * Tells whether the archive was refused for its size.
     *
     * @return {@code true} for a limit of size or count, {@code false} for a malformed archive
     */
    public boolean tooLarge() {
        return this.tooLarge;
    }
}
