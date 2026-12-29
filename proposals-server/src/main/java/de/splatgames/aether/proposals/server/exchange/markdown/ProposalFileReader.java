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
import de.splatgames.aether.proposals.server.exchange.format.NamePattern;
import de.splatgames.aether.proposals.server.exchange.format.ValueMapping;
import de.splatgames.aether.proposals.server.proposal.content.ContentRules;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.GroupDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads a proposal file of an {@link ExchangeFormat} into the text of a proposal.
 *
 * <h2>Contract</h2>
 * A file is read only when nothing of it is lost: after it is split into title, header values and sections, the
 * {@link ProposalFileWriter} must write exactly the file's text again. A file that does not read back byte for byte
 * is refused, with the first line that differs; so is a file whose name does not fit its title and number, whose header
 * names an unknown state or group, whose sections are unknown, repeated, out of order or missing, whose code fence is
 * never closed, whose number is above {@value #MAX_NUMBER}, or whose text the template refuses. Sections are split
 * only on headings outside fenced code (see {@link Fences}), so a heading inside a code block stays text; outside code,
 * a backslash before a heading line escapes it, and the reader takes one backslash off. A file written with carriage
 * return and line feed gives its sections those line endings, as the writer writes sections that have them; a byte
 * order mark is handled by {@link FileText}.
 *
 * <p>Reading never throws for bad input: every refusal is a {@link ReadResult.Refused} with a reason that says how to
 * fix the file.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProposalFileReader {

    /**
     * The longest part of a line quoted in a refusal.
     */
    private static final int QUOTE = 80;

    /**
     * The highest proposal number a file may carry.
     */
    public static final int MAX_NUMBER = 999_999;

    /**
     * The project's layout.
     */
    @NotNull
    private final FileLayout layout;

    /**
     * Writes a proposal back, to check that nothing was lost.
     */
    @NotNull
    private final ProposalFileWriter writer;

    /**
     * Matches the title line.
     */
    @NotNull
    private final Pattern titleLine;

    /**
     * Matches the file name.
     */
    @NotNull
    private final Pattern fileName;

    /**
     * Whether the title line carries the number too.
     */
    private final boolean titleHasNumber;

    /**
     * Creates a reader.
     *
     * @param layout the project's layout
     * @throws NullPointerException     if {@code layout} is {@code null}
     * @throws IllegalArgumentException if a pattern of the format cannot be parsed
     */
    public ProposalFileReader(@NotNull final FileLayout layout) {
        this.layout = Objects.requireNonNull(layout, "layout");
        this.writer = new ProposalFileWriter(layout);
        this.titleLine = NamePattern.parse(layout.format().titleLine()).regex(layout.prefix(), layout.width());
        this.fileName = NamePattern.parse(layout.format().fileName()).regex(layout.prefix(), layout.width());
        this.titleHasNumber = NamePattern.parse(layout.format().titleLine()).placeholders()
                .contains(NamePattern.NUMBER);
    }

    /**
     * Tells the number a file name carries.
     *
     * @param name the file name
     * @return the number, or {@code null} if the name does not fit the format's pattern
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public Integer numberOf(@NotNull final String name) {
        final Matcher matcher = this.fileName.matcher(Objects.requireNonNull(name, "name"));
        return matcher.matches() ? parseNumber(matcher.group("number")) : null;
    }

    /**
     * Reads a file.
     *
     * @param name  the file name, without a folder
     * @param bytes the file's bytes
     * @return the proposal, or why the file was refused
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ReadResult read(@NotNull final String name, @NotNull final byte[] bytes) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bytes, "bytes");
        try {
            return this.parse(name, bytes);
        } catch (final FileProblem problem) {
            return new ReadResult.Refused(name, problem.line(), problem.getMessage());
        }
    }

    /**
     * Reads a file, throwing at the first problem.
     *
     * @param name  the file name
     * @param bytes the bytes
     * @return the proposal
     * @throws FileProblem if the file cannot be imported
     */
    @NotNull
    private ReadResult.Read parse(@NotNull final String name, @NotNull final byte[] bytes) {
        final ExchangeFormat format = this.layout.format();
        final TemplateDefinition template = this.layout.template();
        final FileText.Decoded decoded = FileText.decode(bytes);
        final String text = decoded.text();
        if (!text.endsWith("\n")) {
            throw new FileProblem(0, "The file must end with a line feed");
        }
        final String[] lines = text.substring(0, text.length() - 1).split("\n", -1);
        if (text.endsWith("\n\n")) {
            throw new FileProblem(lines.length, "The file ends with blank lines; end it with exactly one line feed");
        }
        final Matcher title = this.titleLine.matcher(lines[0]);
        if (!title.matches()) {
            throw new FileProblem(1, "Line 1 must read " + format.titleLine() + ", such as "
                    + this.layout.titleLine(7, "Example") + "; it reads " + quote(lines[0]));
        }
        final Matcher file = this.fileName.matcher(name);
        if (!file.matches()) {
            throw new FileProblem(0, "The file name must fit " + format.fileName() + ", such as "
                    + this.layout.fileName(7, "Example"));
        }
        final int number = parseNumber(file.group("number"));
        final String titleText = title.group("title");
        if (this.titleHasNumber && parseNumber(title.group("number")) != number) {
            throw new FileProblem(1, "Line 1 names number " + title.group("number") + " but the file name "
                    + file.group("number"));
        }
        if (number < 1 || number > MAX_NUMBER) {
            throw new FileProblem(1, "The proposal number must be between 1 and " + MAX_NUMBER);
        }
        final String expected = this.layout.fileName(number, titleText);
        if (!expected.equals(name)) {
            throw new FileProblem(1, "For the title " + quote(titleText) + " the file must be named " + expected);
        }
        int line = 1;
        String state = null;
        String group = null;
        final Map<String, String> fields = new HashMap<>();
        if (!format.header().isEmpty()) {
            expectLine(lines, line++, "");
            expectLine(lines, line++, "| " + format.headerLabels().get(0) + " | " + format.headerLabels().get(1)
                    + " |");
            expectLine(lines, line++, "|---|---|");
            for (final ValueMapping mapping : format.header()) {
                final String value = this.headerValue(lines, line++, mapping);
                switch (mapping.source()) {
                    case NUMBER -> {
                        if (!value.equals(this.layout.number(number))) {
                            throw new FileProblem(line, mapping.label() + " must be " + this.layout.number(number)
                                    + ", the number of the file name; it is " + quote(value));
                        }
                    }
                    case TITLE -> {
                        if (!value.equals(titleText)) {
                            throw new FileProblem(line, mapping.label() + " must equal the title of line 1, "
                                    + quote(titleText) + "; it is " + quote(value));
                        }
                    }
                    case STATE -> state = this.state(value, mapping, line);
                    case GROUP -> group = this.group(value, mapping, line);
                    case FIELD -> fields.put(Objects.requireNonNull(mapping.field()),
                            value.equals(mapping.empty()) ? "" : value);
                    case LINK -> throw new IllegalStateException("A header row cannot be a link");
                }
            }
        }
        if (state == null) {
            throw new IllegalStateException("The format has no state row");
        }
        final Map<String, String> sections = template.sections().isEmpty() ? new HashMap<>()
                : this.sections(lines, line);
        if (decoded.crlf()) {
            sections.replaceAll((key, body) -> body.replace("\n", "\r\n"));
        }
        final ProposalContent content = new ProposalContent(titleText, group, fields, sections, null);
        final List<String> tooLong = ContentRules.tooLong(content);
        if (!tooLong.isEmpty()) {
            throw new FileProblem(0, "A section holds at most " + ContentRules.SECTION_LENGTH + " characters; "
                    + "shorten " + String.join(", ", tooLong));
        }
        final List<String> problems = ContentRules.check(template, content);
        if (!problems.isEmpty()) {
            throw new FileProblem(0, String.join("; ", problems));
        }
        final String written = this.writer.write(number, state, content);
        final String unified = FileText.lineFeeds(written);
        if (!unified.equals(text)) {
            throw difference(text, unified);
        }
        final List<String> notes = new ArrayList<>(decoded.notes());
        if (decoded.crlf() && unified.equals(written)) {
            notes.add("The line endings were CRLF and were read as LF, since no section breaks a line; the export "
                    + "writes LF");
        }
        return new ReadResult.Read(name, number, state, content, text, notes);
    }

    /**
     * Splits the sections, starting with the blank line before the first heading.
     *
     * @param lines the lines of the file
     * @param first the index of the blank line
     * @return the section texts by key
     * @throws FileProblem if a heading is unknown, repeated, out of order or missing, or a fence is not closed
     */
    @NotNull
    private Map<String, String> sections(@NotNull final String[] lines, final int first) {
        final ExchangeFormat format = this.layout.format();
        final List<SectionDefinition> all = this.layout.template().sections();
        expectLine(lines, first, "");
        final String prefix = format.sectionPrefix();
        final List<Integer> headings = new ArrayList<>();
        String fence = null;
        int fenceLine = 0;
        for (int index = first + 1; index < lines.length; index++) {
            final String line = lines[index];
            if (fence != null) {
                if (Fences.closes(line, fence)) {
                    fence = null;
                }
                continue;
            }
            final String opening = Fences.opening(line);
            if (opening != null) {
                fence = opening;
                fenceLine = index + 1;
            } else if (line.startsWith(prefix)) {
                headings.add(index);
            }
        }
        if (fence != null) {
            throw new FileProblem(fenceLine, "The code fence opened on line " + fenceLine + " is never closed; "
                    + "close it with " + fence + " on a line of its own");
        }
        if (headings.isEmpty() || headings.getFirst() != first + 1) {
            throw new FileProblem(first + 2, "Line " + (first + 2) + " must be the heading " + prefix
                    + format.writtenTitle(all.getFirst()));
        }
        final Map<String, String> texts = new HashMap<>();
        int previous = -1;
        for (int position = 0; position < headings.size(); position++) {
            final int heading = headings.get(position);
            final String title = lines[heading].substring(prefix.length());
            int found = -1;
            for (int index = 0; index < all.size(); index++) {
                if (format.writtenTitle(all.get(index)).equals(title)) {
                    found = index;
                }
            }
            if (found < 0) {
                throw new FileProblem(heading + 1, quote(prefix + title) + " is not a section of the template; the "
                        + "sections are " + String.join(", ", all.stream().map(format::writtenTitle).toList())
                        + ". A heading inside a section needs one more #");
            }
            if (found <= previous) {
                throw new FileProblem(heading + 1, "The section " + title + " is repeated or out of order; the "
                        + "order is " + String.join(", ", all.stream().map(format::writtenTitle).toList()));
            }
            if (found != previous + 1) {
                throw new FileProblem(heading + 1, "The section " + format.writtenTitle(all.get(previous + 1))
                        + " is missing before " + title + "; an empty section stays as its heading alone");
            }
            previous = found;
            final int end = position + 1 < headings.size() ? headings.get(position + 1) : lines.length;
            int from = heading + 1;
            int to = end;
            if (from < to && lines[from].isEmpty()) {
                from++;
            }
            if (to > from && lines[to - 1].isEmpty()) {
                to--;
            }
            final StringBuilder body = new StringBuilder();
            String open = null;
            for (int index = from; index < to; index++) {
                if (index > from) {
                    body.append('\n');
                }
                final String text = lines[index];
                if (open == null) {
                    open = Fences.opening(text);
                    body.append(open == null && ProposalFileWriter.escaped(text, prefix) > 0 ? text.substring(1)
                            : text);
                } else {
                    open = Fences.closes(text, open) ? null : open;
                    body.append(text);
                }
            }
            texts.put(all.get(found).key(), body.toString());
        }
        if (previous != all.size() - 1) {
            throw new FileProblem(lines.length, "The section " + format.writtenTitle(all.get(previous + 1))
                    + " is missing at the end; an empty section stays as its heading alone");
        }
        return texts;
    }

    /**
     * Reads the value of a header row.
     *
     * @param lines   the lines of the file
     * @param index   the index of the row's line
     * @param mapping the row
     * @return the value, as written
     * @throws FileProblem if the line is not the row
     */
    @NotNull
    private String headerValue(@NotNull final String[] lines,
                               final int index,
                               @NotNull final ValueMapping mapping) {
        final String start = "| " + mapping.label() + " | ";
        final String line = index < lines.length ? lines[index] : "";
        if (!line.startsWith(start) || !line.endsWith(" |") || line.length() < start.length() + 2) {
            throw new FileProblem(index + 1, "Line " + (index + 1) + " must be the header row " + quote(start
                    + "... |") + "; it reads " + quote(line));
        }
        return line.substring(start.length(), line.length() - 2);
    }

    /**
     * Finds the state a header value names.
     *
     * @param value   the value
     * @param mapping the row
     * @param line    the line, counted from 1
     * @return the state key
     * @throws FileProblem if no state is written so
     */
    @NotNull
    private String state(@NotNull final String value, @NotNull final ValueMapping mapping, final int line) {
        final TemplateDefinition template = this.layout.template();
        return this.layout.format().findState(template, value).map(StateDefinition::key).orElseThrow(() ->
                new FileProblem(line, mapping.label() + " " + quote(value) + " is not a state of the template; "
                        + "the states are " + String.join(", ", template.states().stream()
                        .map(this.layout.format()::writtenName).toList())));
    }

    /**
     * Finds the group a header value names.
     *
     * @param value   the value
     * @param mapping the row
     * @param line    the line, counted from 1
     * @return the group key, or {@code null} for the empty text
     * @throws FileProblem if no group is written so
     */
    @Nullable
    private String group(@NotNull final String value, @NotNull final ValueMapping mapping, final int line) {
        if (value.equals(mapping.empty())) {
            return null;
        }
        final TemplateDefinition template = this.layout.template();
        return this.layout.format().findGroup(template, value).map(GroupDefinition::key).orElseThrow(() ->
                new FileProblem(line, mapping.label() + " " + quote(value) + " is not a group of the template; "
                        + "the groups are " + String.join(", ", template.groups().stream()
                        .map(this.layout.format()::writtenName).toList())));
    }

    /**
     * Requires a line to read a text.
     *
     * @param lines    the lines of the file
     * @param index    the index of the line
     * @param expected the text
     * @throws FileProblem otherwise
     */
    private static void expectLine(@NotNull final String[] lines, final int index, @NotNull final String expected) {
        final String line = index < lines.length ? lines[index] : null;
        if (!expected.equals(line)) {
            throw new FileProblem(index + 1, "Line " + (index + 1) + " must " + (expected.isEmpty() ? "be blank"
                    : "read " + quote(expected)) + "; it " + (line == null ? "is missing" : "reads " + quote(line)));
        }
    }

    /**
     * Describes where a file and its written form part.
     *
     * @param text    the file's text
     * @param written what the writer makes of it
     * @return the problem, with the first line that differs
     */
    @NotNull
    private static FileProblem difference(@NotNull final String text, @NotNull final String written) {
        final String[] have = text.split("\n", -1);
        final String[] want = written.split("\n", -1);
        int index = 0;
        while (index < have.length && index < want.length && have[index].equals(want[index])) {
            index++;
        }
        final String haveLine = index < have.length ? quote(have[index]) : "nothing";
        final String wantLine = index < want.length ? quote(want[index]) : "nothing";
        return new FileProblem(index + 1, "The file does not read back byte for byte: line " + (index + 1)
                + " reads " + haveLine + " where the format writes " + wantLine + ". Blank lines between header, "
                + "headings and text are exactly one, and nothing follows the last line feed");
    }

    /**
     * Parses a number of digits.
     *
     * @param digits the digits
     * @return the number, or {@link Integer#MAX_VALUE} if it is too large
     */
    private static int parseNumber(@NotNull final String digits) {
        try {
            return Integer.parseInt(digits);
        } catch (final NumberFormatException exception) {
            return Integer.MAX_VALUE;
        }
    }

    /**
     * Quotes a line for a message, shortened if long.
     *
     * @param line the line
     * @return the quoted line
     */
    @NotNull
    private static String quote(@NotNull final String line) {
        return "\"" + (line.length() <= QUOTE ? line : line.substring(0, QUOTE) + "...") + "\"";
    }
}
