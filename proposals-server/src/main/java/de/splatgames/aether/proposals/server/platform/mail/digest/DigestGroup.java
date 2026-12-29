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

package de.splatgames.aether.proposals.server.platform.mail.digest;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The items of one digest mail: all waiting notifications of one recipient.
 *
 * @param recipientKey the recipient in lower case
 * @param recipient    the address the digest goes to: the one of the newest item
 * @param language     the language the digest is written in: the one of the newest item
 * @param items        the items, oldest first, at least one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DigestGroup(@NotNull String recipientKey,
                          @NotNull String recipient,
                          @NotNull String language,
                          @NotNull @Unmodifiable List<DigestItem> items) {

    /**
     * Checks the components and copies the items.
     *
     * @param recipientKey the recipient in lower case
     * @param recipient    the address the digest goes to: the one of the newest item
     * @param language     the language the digest is written in: the one of the newest item
     * @param items        the items, oldest first, at least one
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if there is no item, or one of another recipient
     */
    public DigestGroup {
        Objects.requireNonNull(recipientKey, "recipientKey");
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(language, "language");
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        if (items.isEmpty()) {
            throw new IllegalArgumentException("a digest has at least one item");
        }
        for (final DigestItem item : items) {
            if (!item.recipientKey().equals(recipientKey)) {
                throw new IllegalArgumentException("a digest holds the items of one recipient only");
            }
        }
    }
}
