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


package de.splatgames.aether.proposals.server.proposal.content;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.aether.proposals.server.platform.data.StoredFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes a proposal text as stored JSON and reads it back, bringing a text stored in an older format up to the
 * current one.
 *
 * <h2>Format 1</h2>
 * {@snippet lang=json :
 * {"title": "Standard library", "group": "bonsai",
 *  "fields": {"target": "0.2.0"},
 *  "sections": {"summary": "XINI 0.2.0 gives ...", "motivation": "..."},
 *  "retired": {"fields": {}, "sections": {"risks": "..."}, "groups": []}}
 * }
 * <p>Keys are written in sorted order and empty values are left out, so equal texts become equal bytes. The format
 * number is stored beside the document (a column of its own), not inside it; reading names it, and the fixes of
 * {@link #FORMAT} bring older documents up to date before they are parsed.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateMigration
 */
public final class ContentCodec {

    /**
     * The format every text is written in, and the fixer that brings older formats up to it.
     */
    @NotNull
    public static final StoredFormat FORMAT = new StoredFormat("proposal-content", 1, new Formats());

    /**
     * Turns JSON text into trees and back; independent of the web layer's settings, so stored bytes never change
     * with them.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Not to be created: the class has only static methods.
     */
    private ContentCodec() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns a text as a JSON tree in the current format.
     *
     * @param content the text
     * @return a new tree
     * @throws NullPointerException if {@code content} is {@code null}
     */
    @NotNull
    public static ObjectNode toJson(@NotNull final ProposalContent content) {
        Objects.requireNonNull(content, "content");
        final JsonNodeFactory nodes = JsonNodeFactory.instance;
        final ObjectNode root = nodes.objectNode();
        root.put("title", content.title());
        if (content.group() == null) {
            root.putNull("group");
        } else {
            root.put("group", content.group());
        }
        root.set("fields", map(content.fields()));
        root.set("sections", map(content.sections()));
        final ObjectNode retired = nodes.objectNode();
        retired.set("fields", map(content.retired().fields()));
        retired.set("sections", map(content.retired().sections()));
        final var groups = retired.putArray("groups");
        content.retired().groups().forEach(groups::add);
        root.set("retired", retired);
        return root;
    }

    /**
     * Returns a text as JSON text in the current format.
     *
     * @param content the text
     * @return the JSON, keys in sorted order
     * @throws NullPointerException if {@code content} is {@code null}
     */
    @NotNull
    public static String write(@NotNull final ProposalContent content) {
        return JSON.writeValueAsString(toJson(content));
    }

    /**
     * Reads a stored text.
     *
     * @param json   the stored JSON
     * @param format the format number stored with it
     * @return the text in the current format
     * @throws NullPointerException     if {@code json} is {@code null}
     * @throws IllegalArgumentException if the JSON is not a text of this kind or {@code format} is unknown
     */
    @NotNull
    public static ProposalContent read(@NotNull final String json, final int format) {
        Objects.requireNonNull(json, "json");
        return fromJson(FORMAT.upgrade(JSON.readTree(json), format, FORMAT.current()));
    }

    /**
     * Parses a JSON tree in the current format.
     *
     * @param root the tree
     * @return the text
     * @throws NullPointerException     if {@code root} is {@code null}
     * @throws IllegalArgumentException if the tree is not a text of this kind
     */
    @NotNull
    public static ProposalContent fromJson(@NotNull final JsonNode root) {
        Objects.requireNonNull(root, "root");
        if (!root.isObject()) {
            throw new IllegalArgumentException("A stored proposal text is a JSON object");
        }
        final JsonNode retired = root.path("retired");
        final List<String> groups = new ArrayList<>();
        for (final JsonNode group : retired.path("groups")) {
            groups.add(group.asString());
        }
        return new ProposalContent(text(root.get("title"), "title"), nullable(root.get("group")),
                strings(root.get("fields")), strings(root.get("sections")),
                new RetiredContent(strings(retired.get("fields")), strings(retired.get("sections")), groups));
    }

    /**
     * Writes a map of strings as a JSON object.
     *
     * @param map the map, sorted
     * @return the object
     */
    @NotNull
    private static ObjectNode map(@NotNull final Map<String, String> map) {
        final ObjectNode node = JsonNodeFactory.instance.objectNode();
        map.forEach(node::put);
        return node;
    }

    /**
     * Reads a JSON object of strings.
     *
     * @param node the object, or {@code null} or a JSON null for none
     * @return the map in document order
     * @throws IllegalArgumentException if a value is not a string
     */
    @NotNull
    private static Map<String, String> strings(@Nullable final JsonNode node) {
        final Map<String, String> map = new LinkedHashMap<>();
        if (node == null || node.isNull() || node.isMissingNode()) {
            return map;
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("A part of a stored proposal text is not a JSON object");
        }
        for (final Map.Entry<String, JsonNode> entry : node.properties()) {
            map.put(entry.getKey(), text(entry.getValue(), entry.getKey()));
        }
        return map;
    }

    /**
     * Reads a string.
     *
     * @param node the node, or {@code null} for an empty string
     * @param name what the value is, for the message
     * @return the string
     * @throws IllegalArgumentException if the node is not a string
     */
    @NotNull
    private static String text(@Nullable final JsonNode node, @NotNull final String name) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (!node.isString()) {
            throw new IllegalArgumentException("The value " + name + " of a stored proposal text is not a string");
        }
        return node.asString();
    }

    /**
     * Reads a string that may be absent.
     *
     * @param node the node, or {@code null}
     * @return the string, or {@code null} for a missing node or a JSON null
     * @throws IllegalArgumentException if the node is not a string
     */
    @Nullable
    private static String nullable(@Nullable final JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        return text(node, "group");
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
         * {@inheritDoc}
         *
         * @param schemas where the schemas go
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            schemas.register(new Schema(new DataVersion(1), new SimpleTypeRegistry()));
        }

        /**
         * {@inheritDoc}
         *
         * @param fixes where the fixes go; none yet, as there is only one version
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            // Format 1 is the only one; a format 2 registers its fix from 1 to 2 here.
        }
    }
}
