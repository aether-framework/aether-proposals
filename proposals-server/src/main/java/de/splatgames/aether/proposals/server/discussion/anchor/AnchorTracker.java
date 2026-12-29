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

package de.splatgames.aether.proposals.server.discussion.anchor;

import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.proposal.revision.RevisionRepository;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * Places quotes in a proposal's versions and tells where quoted passages stand in its newest version.
 *
 * <p>Every version is read in the shape of the project's current template, so section keys are those the proposal
 * shows now. Positions are worked out by {@link AnchorMapper}, a pure function of the anchor and the versions; the
 * results are kept in a small cache per post, newest version and template version, which is safe because versions
 * never change.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AnchorTracker {

    /**
     * The longest quote, in characters.
     */
    public static final int QUOTE_LENGTH = 5_000;

    /**
     * How many positions the cache keeps.
     */
    private static final int CACHED = 4_096;

    /**
     * Reads versions.
     */
    @NotNull
    private final RevisionRepository revisions;

    /**
     * Brings versions into the shape of the current template.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * The positions worked out, by post, newest version and template version; the least recently used go first.
     */
    @NotNull
    private final Map<String, AnchorPosition> cache = new Recent();

    /**
     * Creates the tracker.
     *
     * @param revisions reads versions
     * @param lookup    brings versions into the shape of the current template
     * @throws NullPointerException if an argument is {@code null}
     */
    public AnchorTracker(@NotNull final RevisionRepository revisions, @NotNull final ProposalLookup lookup) {
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
    }

    /**
     * Places a quote in a version of a proposal.
     *
     * @param located the proposal
     * @param quote   what the client quoted
     * @return the anchor
     * @throws NullPointerException if an argument is {@code null}
     * @throws ApiException         {@code 422} if the quote is blank or longer than {@value #QUOTE_LENGTH} characters,
     *                              the version does not exist, or the words are not in the section
     *                              ({@link ProblemType#QUOTE_NOT_FOUND})
     */
    @NotNull
    public Anchor place(@NotNull final Located located, @NotNull final Quote quote) {
        Objects.requireNonNull(quote, "quote");
        if (quote.text().isBlank() || quote.text().length() > QUOTE_LENGTH || quote.text().indexOf('\0') >= 0) {
            throw ApiException.invalid("A quote needs words, at most " + QUOTE_LENGTH + " characters and no NUL "
                    + "character");
        }
        final Revision revision = this.revisions.find(located.proposal().id(), quote.revision()).orElseThrow(() ->
                ApiException.invalid(ProblemType.QUOTE_NOT_FOUND, located.displayNumber() + " has no version "
                        + quote.revision() + " to quote from"));
        final String text = this.current(located, revision).sections().get(quote.section());
        if (text == null) {
            throw ApiException.invalid(ProblemType.QUOTE_NOT_FOUND, "Version " + quote.revision() + " of "
                    + located.displayNumber() + " has no text in the section " + quote.section());
        }
        return AnchorMapper.place(quote.section(), text, quote.revision(), quote).orElseThrow(() ->
                ApiException.invalid(ProblemType.QUOTE_NOT_FOUND, "The quoted words are not in the section "
                        + quote.section() + " of version " + quote.revision() + " of " + located.displayNumber()
                        + "; quote them as that version holds them"));
    }

    /**
     * Tells where quoted passages stand in the newest version of their proposal.
     *
     * @param located the proposal
     * @param anchors the anchors by the identifier of their post
     * @return the positions by the identifier of their post, in the order given; empty if the proposal has no
     *         version
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, AnchorPosition> positions(@NotNull final Located located,
                                               @NotNull final Map<UUID, Anchor> anchors) {
        Objects.requireNonNull(anchors, "anchors");
        final int head = located.proposal().headRevision();
        if (anchors.isEmpty() || head == 0) {
            return Map.of();
        }
        final int template = located.project().templateVersion();
        final Map<UUID, AnchorPosition> positions = new LinkedHashMap<>();
        NavigableMap<Integer, ProposalContent> versions = null;
        for (final Map.Entry<UUID, Anchor> entry : anchors.entrySet()) {
            final String key = entry.getKey() + "@" + head + "/" + template;
            AnchorPosition position;
            synchronized (this.cache) {
                position = this.cache.get(key);
            }
            if (position == null) {
                if (versions == null) {
                    versions = this.versions(located);
                }
                position = AnchorMapper.follow(entry.getValue(), versions.headMap(head, true));
                synchronized (this.cache) {
                    this.cache.put(key, position);
                }
            }
            positions.put(entry.getKey(), position);
        }
        return Collections.unmodifiableMap(positions);
    }

    /**
     * Reads every version of a proposal in the shape of the current template.
     *
     * @param located the proposal
     * @return the versions by number
     */
    @NotNull
    private NavigableMap<Integer, ProposalContent> versions(@NotNull final Located located) {
        final NavigableMap<Integer, ProposalContent> versions = new TreeMap<>();
        for (final Revision revision : this.revisions.list(located.proposal().id())) {
            versions.put(revision.number(), this.current(located, revision));
        }
        return versions;
    }

    /**
     * Brings a version into the shape of the current template.
     *
     * @param located  the proposal
     * @param revision the version
     * @return its text with the current section keys
     */
    @NotNull
    private ProposalContent current(@NotNull final Located located, @NotNull final Revision revision) {
        return this.lookup.current(located.project(), revision.content(), revision.templateVersion());
    }

    /**
     * A map that forgets its least recently used entries once it holds {@value #CACHED} of them.
     *
     * <p>Not thread-safe; the tracker synchronizes on it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Recent extends LinkedHashMap<String, AnchorPosition> {

        /**
         * The version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates an empty map in access order.
         */
        Recent() {
            super(256, 0.75f, true);
        }

        /**
         * Tells whether the eldest entry goes.
         *
         * @param eldest the least recently used entry
         * @return {@code true} once the map is over its bound
         */
        @Override
        protected boolean removeEldestEntry(@NotNull final Map.Entry<String, AnchorPosition> eldest) {
            return this.size() > CACHED;
        }
    }
}
