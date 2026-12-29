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


package de.splatgames.aether.proposals.server.person;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * The identifier of a person on this instance: an opaque UUID that says nothing about the person.
 *
 * <p>Proposals, revisions, positions and the decision trail refer to people only through this value, so the account
 * behind it can change its name, address or sign-in without touching the proposal process.
 *
 * <p>In JSON the identifier is its UUID as a string.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param value the UUID
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PersonId(@JsonValue @NotNull UUID value) {

    /**
     * Checks the value.
     *
     * @param value the UUID
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public PersonId {
        Objects.requireNonNull(value, "value");
    }

    /**
     * Returns the identifier of a UUID; the form JSON is read with.
     *
     * @param value the UUID
     * @return the identifier
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static PersonId of(@NotNull final UUID value) {
        return new PersonId(value);
    }

    /**
     * Returns the identifier written as text.
     *
     * @param text a UUID in its usual form, for example {@code 0193a8f2-6b1c-7d4e-9f00-3a5b6c7d8e9f}
     * @return the identifier
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is no UUID
     */
    @NotNull
    public static PersonId parse(@NotNull final String text) {
        return new PersonId(UUID.fromString(Objects.requireNonNull(text, "text")));
    }

    /**
     * Returns the UUID in its usual form.
     *
     * @return the UUID as text
     */
    @NotNull
    @Override
    public String toString() {
        return this.value.toString();
    }
}
