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

package de.splatgames.aether.proposals.server.discussion.post;

import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The wording of the post a reply answers that stood when the reply was written, and how that post stands now.
 *
 * <p>A reply keeps the number of that wording, and every wording of a post is kept, so the words that were answered
 * can always be shown above the reply, however often the answered post is edited later. {@link #changed()} tells the
 * reader that the answered post reads differently now. Posts are never deleted, so the answered post always exists;
 * a moderator may hide it, which {@link #sourceHidden()} tells.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param author        who wrote the answered post
 * @param version       the wording of the answered post the reply answers
 * @param words         that wording, whole, as Markdown
 * @param sourceVersion the newest wording of the answered post
 * @param sourceHidden  whether a moderator hid the answered post
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RepliedWording(@NotNull PersonId author,
                             int version,
                             @NotNull String words,
                             int sourceVersion,
                             boolean sourceHidden) {

    /**
     * The most characters {@link #excerpt()} returns; longer words are cut at a word before it.
     */
    public static final int MAX_EXCERPT = 300;

    /**
     * Checks the values.
     *
     * @param author        who wrote the answered post
     * @param version       the wording the reply answers
     * @param words         that wording
     * @param sourceVersion the newest wording of the answered post
     * @param sourceHidden  whether a moderator hid the answered post
     * @throws NullPointerException     if {@code author} or {@code words} is {@code null}
     * @throws IllegalArgumentException if a wording number is below 1 or the answered wording is newer than the
     *                                  newest
     */
    public RepliedWording {
        Objects.requireNonNull(author, "author");
        Objects.requireNonNull(words, "words");
        if (version < 1 || sourceVersion < version) {
            throw new IllegalArgumentException("Wordings are numbered from 1, and the answered one is not newer "
                    + "than the newest");
        }
    }

    /**
     * Tells whether the answered post was edited after the reply was written.
     *
     * @return {@code true} if its newest wording is not the one answered
     */
    public boolean changed() {
        return this.sourceVersion != this.version;
    }

    /**
     * Returns the start of the answered words, enough to recognize them: at most {@link #MAX_EXCERPT} characters,
     * cut at the last white space before the limit and marked with an ellipsis.
     *
     * @return the start of the answered words, whole if they fit
     */
    @NotNull
    public String excerpt() {
        final String text = this.words.strip();
        if (text.length() <= MAX_EXCERPT) {
            return text;
        }
        int end = MAX_EXCERPT - 1;
        while (end > 0 && !Character.isWhitespace(text.charAt(end))) {
            end--;
        }
        if (end == 0) {
            end = MAX_EXCERPT - 1;
        }
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end).stripTrailing() + "…";
    }
}
