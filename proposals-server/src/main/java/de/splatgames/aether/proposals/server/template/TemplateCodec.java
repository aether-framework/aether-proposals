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


package de.splatgames.aether.proposals.server.template;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.aether.proposals.server.platform.data.StoredFormat;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes template versions as stored JSON and reads them back, bringing a definition stored in an older format up to
 * the current one.
 *
 * <p>The JSON has the shape of {@link TemplateDefinition} and its parts: record components become members, enum
 * constants their lower-case names ({@code "kind": "review"}). Reading refuses members it does not know, so a stored
 * definition is never silently cut short. The format number is stored beside the JSON; the fixes of {@link #FORMAT}
 * bring older definitions up to date before they are parsed.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TemplateCodec {

    /**
     * The format every definition is written in, and the fixer that brings older formats up to it.
     */
    @NotNull
    public static final StoredFormat FORMAT = new StoredFormat("template-definition", 2, new Formats());

    /**
     * Turns definitions into JSON and back, independent of the web layer's settings.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    /**
     * The type of a list of changes, for reading.
     */
    @NotNull
    private static final JavaType CHANGES = JSON.getTypeFactory().constructCollectionType(List.class,
            TemplateChange.class);

    /**
     * Not to be created: the class has only static methods.
     */
    private TemplateCodec() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns a definition as JSON in the current format.
     *
     * @param template the definition
     * @return the JSON
     * @throws NullPointerException if {@code template} is {@code null}
     */
    @NotNull
    public static String write(@NotNull final TemplateDefinition template) {
        return JSON.writeValueAsString(Objects.requireNonNull(template, "template"));
    }

    /**
     * Reads a stored definition.
     *
     * @param json   the stored JSON
     * @param format the format number stored with it
     * @return the definition
     * @throws NullPointerException     if {@code json} is {@code null}
     * @throws IllegalArgumentException if {@code format} is unknown
     * @throws tools.jackson.core.JacksonException if the JSON is no definition
     */
    @NotNull
    public static TemplateDefinition read(@NotNull final String json, final int format) {
        Objects.requireNonNull(json, "json");
        return JSON.treeToValue(FORMAT.upgrade(JSON.readTree(json), format, FORMAT.current()),
                TemplateDefinition.class);
    }

    /**
     * Returns the changes of a version as JSON.
     *
     * @param changes the changes
     * @return the JSON array
     * @throws NullPointerException if {@code changes} is {@code null}
     */
    @NotNull
    public static String writeChanges(@NotNull final List<TemplateChange> changes) {
        return JSON.writeValueAsString(Objects.requireNonNull(changes, "changes"));
    }

    /**
     * Reads the stored changes of a version.
     *
     * @param json the stored JSON array
     * @return the changes in order
     * @throws NullPointerException if {@code json} is {@code null}
     * @throws tools.jackson.core.JacksonException if the JSON is no list of changes
     */
    @NotNull
    @Unmodifiable
    public static List<TemplateChange> readChanges(@NotNull final String json) {
        final List<TemplateChange> changes = JSON.readValue(Objects.requireNonNull(json, "json"), CHANGES);
        return List.copyOf(changes);
    }

    /**
     * The versions of the stored format and the fixes between them.
     *
     * <ul>
     *   <li>Format 1: the states, transitions, fields, sections and groups.</li>
     *   <li>Format 2: adds {@code discussion}, the rules of the proposals' discussions; a format 1 definition gets
     *       {@code {"afterDecision": "open"}}, which is how discussions behaved before the rules existed.</li>
     * </ul>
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
         * {@inheritDoc}
         *
         * @param schemas where the schemas go
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
            schemas.register(new Schema(new DataVersion(2), new SimpleTypeRegistry()));
        }

        /**
         * {@inheritDoc}
         *
         * @param fixes where the fixes go
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            fixes.register(new TypeReference("template-definition"), new DiscussionRulesFix());
        }
    }

    /**
     * Brings a format 1 definition to format 2 by adding the default discussion rules.
     *
     * <p>A definition that already has a {@code discussion} member keeps it, and a value that is not an object is
     * left as it is, so nothing stored is overwritten; reading then refuses what does not fit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class DiscussionRulesFix implements DataFix<Object> {

        /**
         * Creates the fix.
         */
        DiscussionRulesFix() {
            // Stateless.
        }

        /**
         * Returns the fix's name.
         *
         * @return {@code discussion-rules}
         */
        @NotNull
        @Override
        public String name() {
            return "discussion-rules";
        }

        /**
         * Returns the version the fix starts from.
         *
         * @return version 1
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return new DataVersion(1);
        }

        /**
         * Returns the version the fix ends at.
         *
         * @return version 2
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return new DataVersion(2);
        }

        /**
         * Adds {@code "discussion": {"afterDecision": "open"}} where the member is missing.
         *
         * @param type    the type reference
         * @param input   the format 1 definition
         * @param context the context
         * @return the format 2 definition
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            if (!input.isMap() || input.has("discussion")) {
                return input;
            }
            return input.set("discussion", input.emptyMap().set("afterDecision", input.createString("open")));
        }
    }
}
