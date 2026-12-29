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

import de.splatgames.aether.proposals.server.exchange.format.IndexFormat;
import de.splatgames.aether.proposals.server.exchange.format.IndexOrder;
import de.splatgames.aether.proposals.server.exchange.format.ValueMapping;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.GroupDefinition;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes the index table of an {@link IndexFormat} and puts it into the index file.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IndexWriter {

    /**
     * Matches the rule line under a table's header, such as {@code |---|:---:|}.
     */
    @NotNull
    private static final Pattern RULE = Pattern.compile("\\|( *:?-+:? *\\|)+ *");

    /**
     * Writes the cells.
     */
    @NotNull
    private final ProposalFileWriter writer;

    /**
     * The index.
     */
    @NotNull
    private final IndexFormat index;

    /**
     * Creates a writer.
     *
     * @param writer writes the cells
     * @param index  the index; usually the format's
     * @throws NullPointerException if an argument is {@code null}
     */
    public IndexWriter(@NotNull final ProposalFileWriter writer, @NotNull final IndexFormat index) {
        this.writer = Objects.requireNonNull(writer, "writer");
        this.index = Objects.requireNonNull(index, "index");
    }

    /**
     * Returns the header line of the table, by which the table is found in the file.
     *
     * @return the line without its line feed, such as {@code | XIP | Title | Status |}
     */
    @NotNull
    public String headerLine() {
        return "| " + String.join(" | ", this.index.columns().stream().map(ValueMapping::label).toList()) + " |";
    }

    /**
     * Writes the table.
     *
     * @param entries the proposals, in any order
     * @return the table: header line, rule and one row per proposal in the index's order, each line with its line
     *         feed; a {@code |} in a cell is escaped as {@code \\|}
     * @throws NullPointerException if {@code entries} is {@code null}
     */
    @NotNull
    public String table(@NotNull final List<Entry> entries) {
        final List<Entry> sorted = new ArrayList<>(entries);
        Comparator<Entry> order = Comparator.comparingInt(Entry::number);
        if (this.index.order() == IndexOrder.GROUP_THEN_NUMBER) {
            order = Comparator.comparingInt((Entry entry) -> this.groupRank(entry.content().group())).thenComparing(
                    order);
        }
        sorted.sort(order);
        final StringBuilder table = new StringBuilder(this.headerLine()).append('\n').append('|');
        table.append("---|".repeat(this.index.columns().size())).append('\n');
        for (final Entry entry : sorted) {
            final List<String> cells = this.index.columns().stream().map(column -> this.writer.cell(column,
                    entry.number(), entry.state(), entry.content()).replace("|", "\\|")).toList();
            table.append("| ").append(String.join(" | ", cells)).append(" |\n");
        }
        return table.toString();
    }

    /**
     * Puts a table into the text of the index file.
     *
     * <p>The table replaces the first line that equals {@link #headerLine()} and is followed by a rule of as many
     * columns, the rule, and the rows after it that have as many columns; everything else stays as it was, a table of
     * the person's own right after it included. A text without such a table gets {@code ## Index}, a blank line and
     * the table at its end. Without a text, the file is a heading with the project's name and the index. The text is
     * taken and given with line feeds; the caller keeps the file's line endings and byte order mark.
     *
     * @param existing the text as last imported, or {@code null} if there is none
     * @param project  the project's name, for a new file
     * @param table    the table from {@link #table(List)}
     * @return the file's text
     * @throws NullPointerException if {@code project} or {@code table} is {@code null}
     */
    @NotNull
    public String merge(@Nullable final String existing, @NotNull final String project, @NotNull final String table) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(table, "table");
        if (existing == null) {
            return "# " + project + "\n\n## Index\n\n" + table;
        }
        final List<String> lines = new ArrayList<>(Arrays.asList(existing.split("\n", -1)));
        final int columns = this.index.columns().size();
        int start = -1;
        for (int index = 0; index + 1 < lines.size() && start < 0; index++) {
            if (lines.get(index).equals(this.headerLine()) && RULE.matcher(lines.get(index + 1)).matches()
                    && columns(lines.get(index + 1)) == columns) {
                start = index;
            }
        }
        if (start < 0) {
            final String base = existing.isEmpty() || existing.endsWith("\n") ? existing : existing + "\n";
            return base + (base.isEmpty() ? "" : "\n") + "## Index\n\n" + table;
        }
        int end = start + 2;
        while (end < lines.size() && lines.get(end).startsWith("|") && !RULE.matcher(lines.get(end)).matches()
                && columns(lines.get(end)) == columns && (end + 1 >= lines.size()
                || !RULE.matcher(lines.get(end + 1)).matches())) {
            end++;
        }
        final List<String> rows = Arrays.asList(table.substring(0, table.length() - 1).split("\n", -1));
        lines.subList(start, end).clear();
        lines.addAll(start, rows);
        return String.join("\n", lines);
    }

    /**
     * Counts the columns of a table line: the {@code |} that no backslash escapes, less one.
     *
     * @param line the line
     * @return the number of columns
     */
    private static int columns(@NotNull final String line) {
        int pipes = 0;
        for (int index = 0; index < line.length(); index++) {
            if (line.charAt(index) == '\\') {
                index++;
            } else if (line.charAt(index) == '|') {
                pipes++;
            }
        }
        return pipes - 1;
    }

    /**
     * Returns the rank of a group in the template's order; no group and unknown groups come last.
     *
     * @param key the group key, or {@code null}
     * @return the rank
     */
    private int groupRank(@Nullable final String key) {
        final List<GroupDefinition> groups = this.writer.layout().template().groups();
        for (int rank = 0; rank < groups.size(); rank++) {
            if (groups.get(rank).key().equals(key)) {
                return rank;
            }
        }
        return groups.size();
    }

    /**
     * One proposal in the index.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param number  the number
     * @param state   the key of its state
     * @param content its text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(int number, @NotNull String state, @NotNull ProposalContent content) {

        /**
         * Checks the values.
         *
         * @param number  the number
         * @param state   the key of its state
         * @param content its text
         * @throws NullPointerException if a reference is {@code null}
         */
        public Entry {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(content, "content");
        }
    }
}
