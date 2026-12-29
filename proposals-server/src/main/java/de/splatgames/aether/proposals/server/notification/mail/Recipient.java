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

package de.splatgames.aether.proposals.server.notification.mail;

import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Who a notification mail goes to: the person, the address it is written to and what they chose.
 *
 * <p>Immutable and thread-safe.
 *
 * @param person   the person
 * @param address  the address of their active account
 * @param settings what they chose
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Recipient(@NotNull PersonId person, @NotNull String address, @NotNull NotificationSettings settings) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code address} is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Recipient {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(settings, "settings");
        if (address.isBlank()) {
            throw new IllegalArgumentException("the address is blank");
        }
    }
}
