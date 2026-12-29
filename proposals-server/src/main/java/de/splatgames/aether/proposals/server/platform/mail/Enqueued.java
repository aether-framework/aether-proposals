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

package de.splatgames.aether.proposals.server.platform.mail;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link MailOutbox#enqueue(Mail)} did with a mail.
 *
 * @param id   the id the mail is kept under: of the outbox row when {@code mode} is {@link DeliveryMode#IMMEDIATE},
 *             of the waiting digest item when it is {@link DeliveryMode#DIGEST}. An immediate mail carries it in its
 *             {@code Message-ID}, so every try of it has the same one.
 * @param mode whether the mail goes out on its own or waits for the recipient's digest
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Enqueued(@NotNull UUID id, @NotNull DeliveryMode mode) {

    /**
     * Checks the components.
     *
     * @param id   the id of the outbox row or of the waiting digest item
     * @param mode whether the mail goes out on its own or waits for the recipient's digest
     * @throws NullPointerException if {@code id} or {@code mode} is {@code null}
     */
    public Enqueued {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(mode, "mode");
    }
}
