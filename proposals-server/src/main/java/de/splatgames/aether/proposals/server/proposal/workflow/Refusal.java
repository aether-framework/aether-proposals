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


package de.splatgames.aether.proposals.server.proposal.workflow;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One reason a state change cannot happen, with what to do about it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param reason  why
 * @param detail  a sentence that says what is wrong and how to fix it
 * @param missing for {@link RefusalReason#REQUIRED_MISSING}, the keys of the empty parts ({@code title},
 *                {@code group}, field and section keys) in template order; empty otherwise
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Refusal(@NotNull RefusalReason reason,
                      @NotNull String detail,
                      @NotNull @Unmodifiable List<String> missing) {

    /**
     * Checks the values and copies the keys.
     *
     * @param reason  why
     * @param detail  the sentence
     * @param missing the keys of empty parts
     * @throws NullPointerException if an argument is {@code null} or {@code missing} holds {@code null}
     */
    public Refusal {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(detail, "detail");
        missing = List.copyOf(missing);
    }
}
