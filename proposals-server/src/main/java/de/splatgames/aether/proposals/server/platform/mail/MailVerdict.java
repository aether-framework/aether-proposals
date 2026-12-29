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

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What a {@link MailGuard} decided about a waiting mail: send it with these values, or cancel it for this reason.
 *
 * <p>A guard may send a mail with fewer values than it was written with, such as a digest without the entries its
 * reader may no longer see; the outbox then writes the mail from the values given here.
 *
 * @param refusal why the mail must not be sent, without addresses or names; {@code null} to send it
 * @param values  the values to write the mail from; empty when it is canceled
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record MailVerdict(@Nullable String refusal, @NotNull @Unmodifiable Map<String, String> values) {

    /**
     * Checks and copies the parts.
     *
     * @param refusal why the mail must not be sent; {@code null} to send it
     * @param values  the values to write the mail from
     * @throws NullPointerException     if {@code values} is {@code null}, or holds a {@code null} key or value
     * @throws IllegalArgumentException if {@code refusal} is blank
     */
    public MailVerdict {
        if (refusal != null && refusal.isBlank()) {
            throw new IllegalArgumentException("a refusal names its reason");
        }
        values = Map.copyOf(Objects.requireNonNull(values, "values"));
    }

    /**
     * Sends a mail.
     *
     * @param values the values to write it from
     * @return the verdict
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @NotNull
    public static MailVerdict send(@NotNull final Map<String, String> values) {
        return new MailVerdict(null, values);
    }

    /**
     * Cancels a mail for good.
     *
     * @param refusal why, without addresses or names
     * @return the verdict
     * @throws NullPointerException     if {@code refusal} is {@code null}
     * @throws IllegalArgumentException if {@code refusal} is blank
     */
    @NotNull
    public static MailVerdict cancel(@NotNull final String refusal) {
        return new MailVerdict(Objects.requireNonNull(refusal, "refusal"), Map.of());
    }

    /**
     * Tells whether the mail is canceled.
     *
     * @return {@code true} if it must not be sent
     */
    public boolean canceled() {
        return this.refusal != null;
    }
}
