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


package de.splatgames.aether.proposals.server.project;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;

/**
 * Who can read a project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Visibility {

    /**
     * Everyone, without signing in.
     */
    @JsonProperty("public")
    PUBLIC("public"),

    /**
     * Only the people the project admits.
     */
    @JsonProperty("private")
    PRIVATE("private");

    /**
     * The name in the database and in JSON.
     */
    @NotNull
    private final String code;

    /**
     * Creates a constant.
     *
     * @param code the name in the database and in JSON
     */
    Visibility(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in the database and in JSON.
     *
     * @return {@code public} or {@code private}
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the visibility with a stored name.
     *
     * @param code {@code public} or {@code private}
     * @return the visibility
     * @throws IllegalArgumentException if {@code code} is neither
     */
    @NotNull
    public static Visibility fromCode(@NotNull final String code) {
        return switch (code) {
            case "public" -> PUBLIC;
            case "private" -> PRIVATE;
            default -> throw new IllegalArgumentException("Unknown visibility " + code);
        };
    }
}
