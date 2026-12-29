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

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Turns the bytes of an uploaded file into text: strict UTF-8, line feeds as line endings.
 *
 * <p>Invalid UTF-8, a NUL character, a lone carriage return or a mix of line endings refuse the file. A file written
 * with carriage return and line feed throughout is read with line feeds, and a byte order mark at the start is dropped;
 * both are reported as notes, since the export writes line feeds and no mark.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FileText {

    /**
     * Not to be created: the class has only static methods.
     */
    private FileText() {
        throw new AssertionError("No instances");
    }

    /**
     * Decodes a file.
     *
     * @param bytes the bytes
     * @return the text and what was changed on the way
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws FileProblem          if the bytes are not UTF-8, hold a NUL character, a lone carriage return or mixed
     *                              line endings
     */
    @NotNull
    public static Decoded decode(@NotNull final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        final String raw;
        try {
            raw = decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (final CharacterCodingException exception) {
            throw new FileProblem(0, "The file is not valid UTF-8; save it as UTF-8");
        }
        final List<String> notes = new ArrayList<>();
        String text = raw;
        final boolean bom = text.startsWith("\uFEFF");
        if (bom) {
            text = text.substring(1);
            notes.add("The byte order mark at the start was dropped; the export writes none");
        }
        final int nul = text.indexOf('\0');
        if (nul >= 0) {
            throw new FileProblem(lineOf(text, nul), "The file holds a NUL character, which cannot be stored; "
                    + "remove it");
        }
        if (text.indexOf('\r') >= 0) {
            int crlf = 0;
            int lone = 0;
            int feeds = 0;
            for (int index = 0; index < text.length(); index++) {
                final char c = text.charAt(index);
                if (c == '\r') {
                    if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                        crlf++;
                        index++;
                    } else {
                        lone++;
                    }
                } else if (c == '\n') {
                    feeds++;
                }
            }
            if (lone > 0 || feeds > 0) {
                throw new FileProblem(0, "The file mixes line endings (" + crlf + " CRLF, " + feeds + " LF, " + lone
                        + " CR); save it with one kind, LF preferred");
            }
            text = text.replace("\r\n", "\n");
            return new Decoded(text, notes, bom, true);
        }
        return new Decoded(text, notes, bom, false);
    }

    /**
     * Returns a text with line feeds where it has carriage return and line feed.
     *
     * @param text the text
     * @return the text with line feeds
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String lineFeeds(@NotNull final String text) {
        return text.indexOf('\r') < 0 ? text : text.replace("\r\n", "\n");
    }

    /**
     * Returns the line of a position.
     *
     * @param text     the text
     * @param position the position
     * @return the line, counted from 1
     */
    private static int lineOf(@NotNull final String text, final int position) {
        int line = 1;
        for (int index = 0; index < position; index++) {
            if (text.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }

    /**
     * A decoded file.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param text  the text, with line feeds as line endings and without a byte order mark
     * @param notes what was changed on the way in
     * @param bom   whether the file started with a byte order mark
     * @param crlf  whether the file's line endings were carriage return and line feed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Decoded(@NotNull String text, @NotNull @Unmodifiable List<String> notes, boolean bom,
                          boolean crlf) {

        /**
         * Checks the values and copies the notes.
         *
         * @param text  the text, with line feeds as line endings and without a byte order mark
         * @param notes what was changed on the way in
         * @param bom   whether the file started with a byte order mark
         * @param crlf  whether the file's line endings were carriage return and line feed
         * @throws NullPointerException if a reference is {@code null}
         */
        public Decoded {
            Objects.requireNonNull(text, "text");
            notes = List.copyOf(notes);
        }

        /**
         * Returns a text in this file's form: with its line endings and its byte order mark.
         *
         * @param written a text with line feeds
         * @return the bytes, UTF-8
         * @throws NullPointerException if {@code written} is {@code null}
         */
        @NotNull
        public byte[] encode(@NotNull final String written) {
            final String lines = this.crlf ? written.replace("\n", "\r\n") : written;
            return ((this.bom ? "\uFEFF" : "") + lines).getBytes(StandardCharsets.UTF_8);
        }
    }
}
