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

package de.splatgames.aether.proposals.server.platform.mail.delivery;

import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A mail a sender took from the outbox and holds the lease of.
 *
 * @param id        the id of the mail; its {@code Message-ID} is made of it
 * @param claim     the token of this lease; only a mark that names it changes the row
 * @param recipient the address it goes to
 * @param language  the tag of the language it is written in
 * @param template  the name of its template
 * @param category  whether it was transactional or a notification
 * @param values    what stands in the places of the template; {@code null} if they cannot be read with the
 *                  current secret key
 * @param thread    the thread it belongs to, {@code null} for none
 * @param listId    the list it belongs to, {@code null} for none
 * @param tries     the tries so far, this one included
 * @param expiresAt when it is no longer worth sending
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ClaimedMail(@NotNull UUID id,
                          @NotNull UUID claim,
                          @NotNull String recipient,
                          @NotNull String language,
                          @NotNull String template,
                          @NotNull MailCategory category,
                          @Nullable @Unmodifiable Map<String, String> values,
                          @Nullable String thread,
                          @Nullable String listId,
                          int tries,
                          @NotNull Instant expiresAt) {

    /**
     * Checks the components and copies the values.
     *
     * @param id        the id of the mail; its {@code Message-ID} is made of it
     * @param claim     the token of this lease; only a mark that names it changes the row
     * @param recipient the address it goes to
     * @param language  the tag of the language it is written in
     * @param template  the name of its template
     * @param category  whether it was transactional or a notification
     * @param values    what stands in the places of the template; {@code null} if they cannot be read with the
     *                  current secret key
     * @param thread    the thread it belongs to, {@code null} for none
     * @param listId    the list it belongs to, {@code null} for none
     * @param tries     the tries so far, this one included
     * @param expiresAt when it is no longer worth sending
     * @throws NullPointerException if a component other than {@code values}, {@code thread} or {@code listId} is
     *                              {@code null}
     */
    public ClaimedMail {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(claim, "claim");
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(category, "category");
        values = values == null ? null : Collections.unmodifiableMap(new TreeMap<>(values));
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    /**
     * Describes the mail without its recipient or values.
     *
     * @return the id, template and tries
     */
    @Override
    @NotNull
    public String toString() {
        return "ClaimedMail[" + this.id + ", " + this.template + ", try " + this.tries + "]";
    }
}
