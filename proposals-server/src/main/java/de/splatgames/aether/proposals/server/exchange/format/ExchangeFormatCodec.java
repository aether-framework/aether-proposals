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


package de.splatgames.aether.proposals.server.exchange.format;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.aether.proposals.server.platform.data.StoredFormat;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an {@link ExchangeFormat} as JSON and reads stored ones, bringing those of older versions up to date with
 * Aether Datafixers.
 *
 * <p>The JSON is the record's components by name; enums are written in lower case ({@code group-then-number}). Unknown
 * members are refused, so a misspelled name never passes silently.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExchangeFormatCodec {

    /**
     * The stored format of exchange formats and its fixer.
     */
    @NotNull
    public static final StoredFormat FORMAT = new StoredFormat("exchange-format", 1, new Formats());

    /**
     * Reads and writes the JSON; unknown members are refused.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    /**
     * Not to be created: the class has only static methods.
     */
    private ExchangeFormatCodec() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns a format as JSON in the current version.
     *
     * @param format the format
     * @return the JSON
     * @throws NullPointerException if {@code format} is {@code null}
     */
    @NotNull
    public static String write(@NotNull final ExchangeFormat format) {
        return JSON.writeValueAsString(Objects.requireNonNull(format, "format"));
    }

    /**
     * Reads a stored format.
     *
     * @param json    the stored JSON
     * @param version the version stored with it
     * @return the format
     * @throws NullPointerException                if {@code json} is {@code null}
     * @throws IllegalArgumentException            if {@code version} is unknown
     * @throws tools.jackson.core.JacksonException if the JSON is no format
     */
    @NotNull
    public static ExchangeFormat read(@NotNull final String json, final int version) {
        Objects.requireNonNull(json, "json");
        return JSON.treeToValue(FORMAT.upgrade(JSON.readTree(json), version, FORMAT.current()),
                ExchangeFormat.class);
    }

    /**
     * The versions of the stored format and the fixes between them; there is one version so far.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Formats implements DataFixerBootstrap {

        /**
         * Creates the bootstrap.
         */
        Formats() {
            // Nothing to set up.
        }

        /**
         * Registers the schema of version 1.
         *
         * @param schemas the registry
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * Registers no fix: version 1 is the only one; a version 2 registers its fix from 1 to 2 here.
         *
         * @param fixes the registrar
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // Version 1 is the only one.
        }
    }
}
