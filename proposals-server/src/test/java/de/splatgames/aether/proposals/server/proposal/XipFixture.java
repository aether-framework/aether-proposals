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


package de.splatgames.aether.proposals.server.proposal;

import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.XiniTemplate;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Reads a real XINI proposal file into a proposal text of the {@link XiniTemplate}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XipFixture {

    /**
     * Not to be created: the class has only static methods.
     */
    private XipFixture() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the source of XIP-0007.
     *
     * @return the Markdown file
     */
    @NotNull
    public static String source() {
        return source("/xip/XIP-0007.md");
    }

    /**
     * Returns the source of a proposal file among the test resources.
     *
     * @param resource the path of the file, for example {@code /xip/XIP-0004.md}
     * @return the Markdown file
     */
    @NotNull
    public static String source(@NotNull final String resource) {
        try (InputStream in = Objects.requireNonNull(XipFixture.class.getResourceAsStream(resource))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns XIP-0007 as a proposal text: the title, the project as group, the target, language level and issues as
     * fields, and the ten sections.
     *
     * @return the text
     */
    @NotNull
    public static ProposalContent xip7() {
        return parse(source());
    }

    /**
     * Returns XIP-0004 as a proposal text, read the same way as {@link #xip7()}.
     *
     * @return the text
     */
    @NotNull
    public static ProposalContent xip4() {
        return parse(source("/xip/XIP-0004.md"));
    }

    /**
     * Reads a proposal file: the title, the project as group, the target, language level and issues as fields, and
     * the ten sections.
     *
     * @param markdown the file
     * @return the text
     */
    @NotNull
    private static ProposalContent parse(@NotNull final String markdown) {
        final String source = markdown.replace("\r\n", "\n");
        String title = "";
        final Map<String, String> header = new LinkedHashMap<>();
        final Map<String, String> sections = new LinkedHashMap<>();
        String section = null;
        final StringBuilder text = new StringBuilder();
        for (final String line : source.lines().toList()) {
            if (line.startsWith("# ")) {
                title = line.substring(line.indexOf(':') + 2);
            } else if (line.startsWith("## ")) {
                if (section != null) {
                    sections.put(section, text.toString().strip());
                }
                section = XiniTemplate.SECTIONS.get(XiniTemplate.TITLES.indexOf(line.substring(3)));
                text.setLength(0);
            } else if (section == null && line.startsWith("| ") && !line.startsWith("| Field")) {
                final int middle = line.indexOf('|', 2);
                header.put(line.substring(2, middle).strip(), line.substring(middle + 1, line.lastIndexOf('|'))
                        .strip());
            } else if (section != null) {
                text.append(line).append('\n');
            }
        }
        if (section != null) {
            sections.put(section, text.toString().strip());
        }
        return new ProposalContent(title, header.get("Project").toLowerCase(Locale.ROOT),
                Map.of("target", header.get("Target"), "language-level", header.get("Language level"),
                        "issues", header.get("Issues")), sections, null);
    }
}
