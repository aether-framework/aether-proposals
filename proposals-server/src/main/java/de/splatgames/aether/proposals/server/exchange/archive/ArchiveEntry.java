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

import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A file in a zip archive: its path inside the archive and its bytes.
 *
 * <p>Instances are immutable and thread-safe: the bytes are copied in and out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ArchiveEntry {

    /**
     * The path inside the archive, folders separated by {@code /}.
     */
    @NotNull
    private final String name;

    /**
     * The bytes.
     */
    @NotNull
    private final byte[] bytes;

    /**
     * Creates an entry.
     *
     * @param name  the path inside the archive, folders separated by {@code /}
     * @param bytes the bytes; copied
     * @throws NullPointerException if an argument is {@code null}
     */
    public ArchiveEntry(@NotNull final String name, @NotNull final byte[] bytes) {
        this.name = Objects.requireNonNull(name, "name");
        this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
    }

    /**
     * Returns the path inside the archive.
     *
     * @return the path, folders separated by {@code /}
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Returns the bytes.
     *
     * @return a copy of the bytes
     */
    @NotNull
    public byte[] bytes() {
        return this.bytes.clone();
    }

    /**
     * Returns the number of bytes.
     *
     * @return the size
     */
    public int size() {
        return this.bytes.length;
    }

    /**
     * Tells whether another object is an entry with the same name and bytes.
     *
     * @param other the other object
     * @return whether both are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ArchiveEntry entry && this.name.equals(entry.name)
                && Arrays.equals(this.bytes, entry.bytes);
    }

    /**
     * Returns a hash of the name and the bytes.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return 31 * this.name.hashCode() + Arrays.hashCode(this.bytes);
    }

    /**
     * Returns the name and the size.
     *
     * @return for example {@code ArchiveEntry[README.md, 21542 bytes]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ArchiveEntry[" + this.name + ", " + this.bytes.length + " bytes]";
    }
}
