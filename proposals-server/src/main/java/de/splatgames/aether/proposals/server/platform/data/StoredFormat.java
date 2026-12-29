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


package de.splatgames.aether.proposals.server.platform.data;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.dynamic.TaggedDynamic;
import de.splatgames.aether.datafixers.core.AetherDataFixer;
import de.splatgames.aether.datafixers.core.bootstrap.DataFixerRuntimeFactory;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * One kind of stored JSON document with numbered versions, and the Aether Datafixers fixer that brings a document of
 * an older version up to a newer one.
 *
 * <p>The versions are counted from 1. The bootstrap registers a schema for every version from 1 to the current one and
 * a fix for every step between two neighbors, all under the type this format was created with; the fixer runs the
 * fixes in order. A document already at the target version comes back unchanged.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java :
 * StoredFormat format = new StoredFormat("proposal-content", 3, bootstrap);
 * JsonNode current = format.upgrade(stored, 1, format.current());
 * }
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe; the fixers of Aether Datafixers keep no state between calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonNodeOps
 */
public final class StoredFormat {

    /**
     * Builds the fixers from their bootstraps.
     */
    @NotNull
    private static final DataFixerRuntimeFactory FACTORY = new DataFixerRuntimeFactory();

    /**
     * The type every fix of this format is registered under.
     */
    @NotNull
    private final TypeReference type;

    /**
     * The newest version.
     */
    private final int current;

    /**
     * The fixer built from the bootstrap.
     */
    @NotNull
    private final AetherDataFixer fixer;

    /**
     * Creates a format and builds its fixer.
     *
     * @param type      the name of the type the bootstrap registers its fixes under, for example
     *                  {@code proposal-content}
     * @param current   the newest version, at least 1
     * @param bootstrap registers a schema for every version from 1 to {@code current} and the fixes between them
     * @throws NullPointerException     if {@code type} or {@code bootstrap} is {@code null}
     * @throws IllegalArgumentException if {@code current} is below 1
     */
    public StoredFormat(@NotNull final String type, final int current, @NotNull final DataFixerBootstrap bootstrap) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(bootstrap, "bootstrap");
        if (current < 1) {
            throw new IllegalArgumentException("The current version of " + type + " must be at least 1, not "
                    + current);
        }
        this.type = new TypeReference(type);
        this.current = current;
        this.fixer = FACTORY.create(new DataVersion(current), bootstrap);
    }

    /**
     * Returns the type every fix of this format is registered under.
     *
     * @return the type
     */
    @NotNull
    public TypeReference type() {
        return this.type;
    }

    /**
     * Returns the newest version.
     *
     * @return the version, at least 1
     */
    public int current() {
        return this.current;
    }

    /**
     * Brings a stored document from its version to a newer one.
     *
     * @param document the document as it is stored; never modified
     * @param from     the version it was stored with
     * @param to       the version to bring it to, at least {@code from} and at most {@link #current()}
     * @return the document in version {@code to}; {@code document} itself if both versions are equal
     * @throws NullPointerException     if {@code document} is {@code null}
     * @throws IllegalArgumentException if {@code from} is below 1, {@code to} is below {@code from} or {@code to} is
     *                                  above the current version
     */
    @NotNull
    public JsonNode upgrade(@NotNull final JsonNode document, final int from, final int to) {
        Objects.requireNonNull(document, "document");
        if (from < 1 || to < from || to > this.current) {
            throw new IllegalArgumentException("A document of " + this.type.getId() + " cannot go from version "
                    + from + " to " + to + "; the current version is " + this.current);
        }
        if (from == to) {
            return document;
        }
        final TaggedDynamic updated = this.fixer.update(new TaggedDynamic(this.type,
                new Dynamic<>(JsonNodeOps.INSTANCE, document)), new DataVersion(from), new DataVersion(to));
        return (JsonNode) updated.value().value();
    }

    /**
     * Returns the type and the current version, for log lines.
     *
     * @return for example {@code StoredFormat[proposal-content, version 3]}
     */
    @NotNull
    @Override
    public String toString() {
        return "StoredFormat[" + this.type.getId() + ", version " + this.current + "]";
    }
}
