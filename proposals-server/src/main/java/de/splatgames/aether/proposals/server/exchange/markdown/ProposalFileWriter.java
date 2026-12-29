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


package de.splatgames.aether.proposals.server.exchange.markdown;

import de.splatgames.aether.proposals.server.exchange.format.ExchangeFormat;
import de.splatgames.aether.proposals.server.exchange.format.ValueMapping;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.GroupDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes a proposal as a Markdown file in the shape {@link ExchangeFormat} describes.
 *
 * <h2>Contract</h2>
 * The output ends in exactly one line feed. Section text comes out so that {@link ProposalFileReader} reads back
 * exactly what is stored wherever a file can hold it: blank lines at the edges of a section stay, a line outside code
 * that would read as a section heading is escaped with a backslash (and a line that already starts with backslashes
 * before the heading gets one more), and when every line break in the sections is a carriage return and line feed,
 * the whole file is written with them. What a file cannot hold is written in the nearest form it can, the same way
 * every time: a carriage return in the title or a header value becomes a space, mixed or lone carriage returns become
 * line feeds, blank lines at the end of the last section are dropped, and a code block left open at the end of a
 * section is closed. An import compares such parts with this form and keeps the stored text where they agree.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProposalFileReader
 */
public final class ProposalFileWriter {

    /**
     * The project's layout.
     */
    @NotNull
    private final FileLayout layout;

    /**
     * Creates a writer.
     *
     * @param layout the project's layout
     * @throws NullPointerException if {@code layout} is {@code null}
     */
    public ProposalFileWriter(@NotNull final FileLayout layout) {
        this.layout = Objects.requireNonNull(layout, "layout");
    }

    /**
     * Returns the layout.
     *
     * @return the layout
     */
    @NotNull
    public FileLayout layout() {
        return this.layout;
    }

    /**
     * Writes a proposal.
     *
     * <p>See the class description for what comes back unchanged and what is written in the nearest form a file can
     * hold.
     *
     * @param number  the number
     * @param state   the key of its state
     * @param content its text
     * @return the file's text
     * @throws NullPointerException     if a reference is {@code null}
     * @throws IllegalArgumentException if the template has no state {@code state}
     */
    @NotNull
    public String write(final int number, @NotNull final String state, @NotNull final ProposalContent content) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(content, "content");
        final ExchangeFormat format = this.layout.format();
        final StringBuilder text = new StringBuilder();
        text.append(this.layout.titleLine(number, oneLine(content.title()))).append('\n');
        if (!format.header().isEmpty()) {
            text.append('\n').append(row(format.headerLabels().get(0), format.headerLabels().get(1)))
                    .append("|---|---|\n");
            for (final ValueMapping mapping : format.header()) {
                text.append(row(mapping.label(), this.cell(mapping, number, state, content)));
            }
        }
        final List<String> blocks = new ArrayList<>();
        final List<SectionDefinition> sections = this.layout.template().sections();
        for (int index = 0; index < sections.size(); index++) {
            final SectionDefinition section = sections.get(index);
            final String body = this.section(content.section(section.key()), index == sections.size() - 1);
            final String heading = format.sectionPrefix() + format.writtenTitle(section);
            blocks.add(body.isEmpty() ? heading : heading + "\n\n" + body);
        }
        if (!blocks.isEmpty()) {
            text.append('\n').append(String.join("\n\n", blocks)).append('\n');
        }
        return crlf(content) ? text.toString().replace("\n", "\r\n") : text.toString();
    }

    /**
     * Returns the text a header row or index column shows for a proposal.
     *
     * @param mapping the row or column
     * @param number  the number
     * @param state   the key of its state
     * @param content its text
     * @return the cell's text; the mapping's empty text when there is no value
     * @throws NullPointerException     if a reference is {@code null}
     * @throws IllegalArgumentException if the template has no state {@code state}
     */
    @NotNull
    public String cell(@NotNull final ValueMapping mapping,
                       final int number,
                       @NotNull final String state,
                       @NotNull final ProposalContent content) {
        final ExchangeFormat format = this.layout.format();
        final String value = switch (mapping.source()) {
            case NUMBER -> this.layout.number(number);
            case TITLE -> content.title();
            case STATE -> format.writtenName(this.layout.template().requireState(state));
            case GROUP -> this.group(content.group());
            case FIELD -> content.field(Objects.requireNonNull(mapping.field(), "field"));
            case LINK -> "[" + this.layout.number(number) + "](" + this.layout.fileName(number, content.title())
                    + ")";
        };
        return value.isEmpty() ? mapping.empty() : oneLine(value);
    }

    /**
     * Brings the text of a section into the file format.
     *
     * @param text the stored text
     * @param last whether the section is the file's last, whose trailing blank lines a file cannot hold
     * @return the text as the file writes it, with line feeds
     */
    @NotNull
    String section(@NotNull final String text, final boolean last) {
        String unified = text.indexOf('\r') < 0 ? text : text.replace("\r\n", "\n").replace('\r', '\n');
        if (last) {
            int end = unified.length();
            while (end > 0 && unified.charAt(end - 1) == '\n') {
                end--;
            }
            unified = unified.substring(0, end);
        }
        if (unified.isEmpty()) {
            return "";
        }
        final String prefix = this.layout.format().sectionPrefix();
        final String[] lines = unified.split("\n", -1);
        String fence = null;
        boolean changed = false;
        for (int index = 0; index < lines.length; index++) {
            final String line = lines[index];
            if (fence == null) {
                final String opening = Fences.opening(line);
                if (opening != null) {
                    fence = opening;
                } else if (escaped(line, prefix) >= 0) {
                    lines[index] = "\\" + line;
                    changed = true;
                }
            } else if (Fences.closes(line, fence)) {
                fence = null;
            }
        }
        final String joined = changed ? String.join("\n", lines) : unified;
        return fence == null ? joined : joined + "\n" + fence;
    }

    /**
     * Tells whether a line outside code would read as a section heading, alone or behind backslashes that escape it.
     *
     * @param line   the line
     * @param prefix the section prefix
     * @return the number of backslashes before the heading, or {@code -1} if the line is no heading
     */
    static int escaped(@NotNull final String line, @NotNull final String prefix) {
        int slashes = 0;
        while (slashes < line.length() && line.charAt(slashes) == '\\') {
            slashes++;
        }
        return line.startsWith(prefix, slashes) ? slashes : -1;
    }

    /**
     * Tells whether a proposal's sections break their lines with carriage return and line feed throughout, so that
     * the file is written so.
     *
     * @param content the text
     * @return whether some section breaks a line and every break is a carriage return and line feed
     */
    static boolean crlf(@NotNull final ProposalContent content) {
        boolean any = false;
        for (final String text : content.sections().values()) {
            for (int index = 0; index < text.length(); index++) {
                final char c = text.charAt(index);
                if (c == '\r') {
                    if (index + 1 >= text.length() || text.charAt(index + 1) != '\n') {
                        return false;
                    }
                    any = true;
                    index++;
                } else if (c == '\n') {
                    return false;
                }
            }
        }
        return any;
    }

    /**
     * Returns the written name of a group.
     *
     * @param key the group key, or {@code null}
     * @return the name, empty for none or a group the template no longer has
     */
    @NotNull
    private String group(@Nullable final String key) {
        if (key == null) {
            return "";
        }
        for (final GroupDefinition group : this.layout.template().groups()) {
            if (group.key().equals(key)) {
                return this.layout.format().writtenName(group);
            }
        }
        return "";
    }

    /**
     * Keeps a value that belongs on one line on one line: a carriage return, which the tool's one-line values may
     * hold but a file cannot, is written as a space.
     *
     * @param value the value
     * @return the value without carriage returns
     */
    @NotNull
    private static String oneLine(@NotNull final String value) {
        return value.indexOf('\r') < 0 ? value : value.replace("\r\n", " ").replace('\r', ' ');
    }

    /**
     * Returns a table row of two cells.
     *
     * @param label the first cell
     * @param value the second cell
     * @return the row with its line feed
     */
    @NotNull
    private static String row(@NotNull final String label, @NotNull final String value) {
        return "| " + label + " | " + value + " |\n";
    }
}
