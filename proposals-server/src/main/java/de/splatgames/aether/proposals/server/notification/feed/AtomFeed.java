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

package de.splatgames.aether.proposals.server.notification.feed;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes an Atom 1.0 feed (RFC 4287).
 *
 * <p>The feed carries the elements the standard requires (id, title, updated and an author, given once on the feed for
 * every entry that names none of its own) and a self link; every entry carries its id, title, updated, an alternate
 * link, the person who did what it tells when known, and its text as content.
 * Ids are stable URNs, so a reader shows an entry once however often the feed is fetched.
 *
 * <p>Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AtomFeed {

    /**
     * The media type of Atom feeds.
     */
    @NotNull
    public static final String MEDIA_TYPE = "application/atom+xml";

    /**
     * The namespace of Atom 1.0.
     */
    @NotNull
    public static final String NAMESPACE = "http://www.w3.org/2005/Atom";

    /**
     * Not to be created: the class only holds functions.
     */
    private AtomFeed() {
        throw new AssertionError("No instances");
    }

    /**
     * Writes a feed.
     *
     * @param head    the feed's own data
     * @param entries the entries, newest first
     * @return the document, UTF-8
     * @throws NullPointerException if an argument is {@code null}
     */
    public static byte @NotNull [] write(@NotNull final Head head, @NotNull final List<Entry> entries) {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(entries, "entries");
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            final XMLStreamWriter xml = XMLOutputFactory.newFactory().createXMLStreamWriter(bytes, "UTF-8");
            xml.writeStartDocument("UTF-8", "1.0");
            xml.writeStartElement("feed");
            xml.writeDefaultNamespace(NAMESPACE);
            text(xml, "id", head.id());
            text(xml, "title", head.title());
            text(xml, "updated", time(head.updated()));
            xml.writeStartElement("author");
            text(xml, "name", head.author());
            xml.writeEndElement();
            link(xml, "self", head.self(), MEDIA_TYPE);
            link(xml, "alternate", head.alternate(), "text/html");
            text(xml, "generator", "Aether Proposals");
            for (final Entry entry : entries) {
                xml.writeStartElement("entry");
                text(xml, "id", entry.id());
                text(xml, "title", entry.title());
                text(xml, "updated", time(entry.updated()));
                text(xml, "published", time(entry.published()));
                link(xml, "alternate", entry.link(), "text/html");
                if (entry.author() != null && !entry.author().isBlank()) {
                    xml.writeStartElement("author");
                    text(xml, "name", entry.author());
                    xml.writeEndElement();
                }
                if (entry.content() != null && !entry.content().isBlank()) {
                    xml.writeStartElement("content");
                    xml.writeAttribute("type", "text");
                    xml.writeCharacters(clean(entry.content()));
                    xml.writeEndElement();
                }
                xml.writeEndElement();
            }
            xml.writeEndElement();
            xml.writeEndDocument();
            xml.close();
        } catch (final XMLStreamException exception) {
            throw new IllegalStateException("The feed could not be written", exception);
        }
        return bytes.toByteArray();
    }

    /**
     * Writes an element with text.
     *
     * @param xml   the writer
     * @param name  the element's name
     * @param value the text
     * @throws XMLStreamException if writing fails
     */
    private static void text(@NotNull final XMLStreamWriter xml, @NotNull final String name,
                             @NotNull final String value) throws XMLStreamException {
        xml.writeStartElement(name);
        xml.writeCharacters(clean(value));
        xml.writeEndElement();
    }

    /**
     * Writes a link.
     *
     * @param xml  the writer
     * @param rel  the relation
     * @param href the address
     * @param type the media type of the target
     * @throws XMLStreamException if writing fails
     */
    private static void link(@NotNull final XMLStreamWriter xml, @NotNull final String rel, @NotNull final String href,
                             @NotNull final String type) throws XMLStreamException {
        xml.writeEmptyElement("link");
        xml.writeAttribute("rel", rel);
        xml.writeAttribute("type", type);
        xml.writeAttribute("href", href);
    }

    /**
     * Writes a time as RFC 3339, to the second.
     *
     * @param at the time
     * @return the text, such as {@code 2026-12-26T10:15:30Z}
     */
    @NotNull
    private static String time(@NotNull final Instant at) {
        return at.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    /**
     * Drops the characters XML 1.0 cannot hold.
     *
     * @param text the text
     * @return the text without them
     */
    @NotNull
    private static String clean(@NotNull final String text) {
        final StringBuilder kept = new StringBuilder(text.length());
        text.codePoints().filter(point -> point == 0x9 || point == 0xA || point == 0xD
                        || (point >= 0x20 && point <= 0xD7FF) || (point >= 0xE000 && point <= 0xFFFD)
                        || point >= 0x10000)
                .forEach(kept::appendCodePoint);
        return kept.toString();
    }

    /**
     * The feed's own data.
     *
     * @param id        the feed's stable id, a URN
     * @param title     the title
     * @param updated   when the feed last changed
     * @param author    who the feed is from, the project's name
     * @param self      the feed's own address
     * @param alternate the address of the page the feed follows
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Head(@NotNull String id, @NotNull String title, @NotNull Instant updated, @NotNull String author,
                       @NotNull String self, @NotNull String alternate) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Head {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(updated, "updated");
            Objects.requireNonNull(author, "author");
            Objects.requireNonNull(self, "self");
            Objects.requireNonNull(alternate, "alternate");
        }
    }

    /**
     * One entry.
     *
     * @param id        the entry's stable id, a URN
     * @param title     the title
     * @param updated   when the entry last changed
     * @param published when the entry first appeared
     * @param link      the address of the page the entry is about
     * @param author    the name of the person who did what the entry tells, or {@code null} to leave it to the feed's
     *                  author
     * @param content   the text, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull String id, @NotNull String title, @NotNull Instant updated,
                        @NotNull Instant published, @NotNull String link, @Nullable String author,
                        @Nullable String content) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component other than {@code author} or {@code content} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(updated, "updated");
            Objects.requireNonNull(published, "published");
            Objects.requireNonNull(link, "link");
        }
    }
}
