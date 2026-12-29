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

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A notification that waits for its recipient's next digest.
 *
 * @param id           the id of the item
 * @param recipientKey the recipient in lower case, which groups the items
 * @param recipient    the address as it was given
 * @param language     the tag of the language the notification was asked in
 * @param template     the name of the notification's template
 * @param values       what stands in the places of that template
 * @param createdAt    when the notification was enqueued
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DigestItem(@NotNull UUID id,
                         @NotNull String recipientKey,
                         @NotNull String recipient,
                         @NotNull String language,
                         @NotNull String template,
                         @NotNull @Unmodifiable Map<String, String> values,
                         @NotNull Instant createdAt) {

    /**
     * Checks the components and copies the values.
     *
     * @param id           the id of the item
     * @param recipientKey the recipient in lower case, which groups the items
     * @param recipient    the address as it was given
     * @param language     the tag of the language the notification was asked in
     * @param template     the name of the notification's template
     * @param values       what stands in the places of that template
     * @param createdAt    when the notification was enqueued
     * @throws NullPointerException if a component is {@code null}
     */
    public DigestItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(recipientKey, "recipientKey");
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(template, "template");
        values = Collections.unmodifiableMap(new TreeMap<>(Objects.requireNonNull(values, "values")));
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
