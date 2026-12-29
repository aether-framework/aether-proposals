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
 * What a person the owner added to a project may do there: a reader only reads, in a public project as in a private
 * one; a member also writes, posts and takes positions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum MemberRole {

    /**
     * Reads the project, and a private one too; writes, posts and takes positions nowhere in it.
     */
    @JsonProperty("reader")
    READER("reader"),

    /**
     * Reads a private project and writes, takes positions and posts there, as everyone signed in does in a public
     * one.
     */
    @JsonProperty("member")
    MEMBER("member");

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
    MemberRole(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name in the database and in JSON.
     *
     * @return {@code reader} or {@code member}
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the role with a stored name.
     *
     * @param code {@code reader} or {@code member}
     * @return the role
     * @throws IllegalArgumentException if {@code code} is neither
     */
    @NotNull
    public static MemberRole fromCode(@NotNull final String code) {
        return switch (code) {
            case "reader" -> READER;
            case "member" -> MEMBER;
            default -> throw new IllegalArgumentException("Unknown member role " + code);
        };
    }
}
