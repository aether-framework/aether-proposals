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


package de.splatgames.aether.proposals.server.exchange;

import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.exchange.format.IndexFormat;
import de.splatgames.aether.proposals.server.exchange.format.IndexOrder;
import de.splatgames.aether.proposals.server.exchange.format.ValueMapping;
import de.splatgames.aether.proposals.server.exchange.format.ValueSource;
import de.splatgames.aether.proposals.server.exchange.markdown.FileLayout;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The XINI proposal folder as test data: the template with the author and created fields its files carry, the
 * exchange format of its files, and a copy of its files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniExchange {

    /**
     * The folder of the copied files among the test resources; its file {@code FILES} lists the proposal files.
     */
    public static final String FOLDER = "/exchange/xini/";

    /**
     * The number of proposal files in the copy.
     */
    public static final int PROPOSALS = 43;

    /**
     * The copied XINI proposal files, the index and the template file, by name.
     */
    @NotNull
    private static final Map<String, byte[]> FILES = load();

    /**
     * Not to be created: the class has only static methods.
     */
    private XiniExchange() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the XINI template with the fields every XINI file carries in its header.
     *
     * @return the template: the XINI test template plus {@code author} (text) and {@code created} (date)
     */
    @NotNull
    public static TemplateDefinition template() {
        final TemplateDefinition base = XiniTemplate.definition();
        final List<FieldDefinition> fields = new ArrayList<>(base.fields());
        fields.add(new FieldDefinition("author", "Author", FieldType.TEXT, List.of(), null, ""));
        fields.add(new FieldDefinition("created", "Created", FieldType.DATE, List.of(), null, ""));
        return new TemplateDefinition(base.name(), base.states(), base.transitions(), fields, base.sections(),
                base.groups());
    }

    /**
     * Returns the exchange format of the XINI files.
     *
     * @return the format
     */
    @NotNull
    public static ExchangeFormat format() {
        return new ExchangeFormat("{prefix}-{number}-{slug}.md", "# {prefix}-{number}: {title}", null,
                List.of(ValueMapping.of("XIP", ValueSource.NUMBER), ValueMapping.of("Title", ValueSource.TITLE),
                        ValueMapping.of("Project", ValueSource.GROUP), ValueMapping.field("Author", "author", ""),
                        ValueMapping.of("Status", ValueSource.STATE),
                        ValueMapping.field("Target", "target", "unscheduled"),
                        ValueMapping.field("Language level", "language-level", "none"),
                        ValueMapping.field("Created", "created", ""),
                        ValueMapping.field("Issues", "issues", "none yet")),
                null, null, null, null,
                new IndexFormat("README.md", List.of(ValueMapping.of("XIP", ValueSource.LINK),
                        ValueMapping.of("Title", ValueSource.TITLE), ValueMapping.of("Project", ValueSource.GROUP),
                        ValueMapping.of("Status", ValueSource.STATE),
                        ValueMapping.field("Target", "target", "unscheduled")), IndexOrder.GROUP_THEN_NUMBER),
                List.of("TEMPLATE.md"));
    }

    /**
     * Returns the layout of XINI files.
     *
     * @return the layout with prefix {@code XIP} and width 4
     */
    @NotNull
    public static FileLayout layout() {
        return new FileLayout(format(), template(), "XIP", 4);
    }

    /**
     * Returns the copied files.
     *
     * @return the bytes by file name, sorted by name
     */
    @NotNull
    @Unmodifiable
    public static Map<String, byte[]> files() {
        final Map<String, byte[]> copy = new TreeMap<>();
        FILES.forEach((name, bytes) -> copy.put(name, bytes.clone()));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Returns the copied proposal files.
     *
     * @return the bytes by file name, sorted by name
     */
    @NotNull
    @Unmodifiable
    public static Map<String, byte[]> proposals() {
        final Map<String, byte[]> copy = new TreeMap<>(files());
        copy.keySet().removeIf(name -> !name.startsWith("XIP-"));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Returns one copied file.
     *
     * @param name the file name
     * @return its bytes
     * @throws IllegalArgumentException if there is no such file
     */
    @NotNull
    public static byte[] file(@NotNull final String name) {
        final byte[] bytes = FILES.get(name);
        if (bytes == null) {
            throw new IllegalArgumentException("No copied XINI file " + name);
        }
        return bytes.clone();
    }

    /**
     * Reads the copied files from the test resources.
     *
     * @return the bytes by name
     */
    @NotNull
    private static Map<String, byte[]> load() {
        final Map<String, byte[]> files = new TreeMap<>();
        final List<String> names = new ArrayList<>(List.of("README.md", "TEMPLATE.md"));
        try (InputStream list = Objects.requireNonNull(XiniExchange.class.getResourceAsStream(FOLDER + "FILES"),
                "the list of copied files")) {
            for (final String line : new String(list.readAllBytes(), StandardCharsets.UTF_8)
                    .split("\n", -1)) {
                if (!line.isEmpty()) {
                    names.add(line);
                }
            }
            for (final String name : names) {
                try (InputStream in = Objects.requireNonNull(XiniExchange.class.getResourceAsStream(FOLDER + name),
                        name)) {
                    files.put(name, in.readAllBytes());
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return files;
    }
}
