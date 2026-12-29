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


package de.splatgames.aether.proposals.server.exchange.format;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Where the value of a header row or an index column comes from.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ValueMapping
 */
public enum ValueSource {

    /**
     * The proposal number, written with the project's number width, such as {@code 0007}.
     */
    @JsonProperty("number")
    NUMBER,

    /**
     * The title.
     */
    @JsonProperty("title")
    TITLE,

    /**
     * The group, written under its name (or the name the format gives it).
     */
    @JsonProperty("group")
    GROUP,

    /**
     * The state, written under its name (or the name the format gives it).
     */
    @JsonProperty("state")
    STATE,

    /**
     * A header field of the template, named by {@link ValueMapping#field()}.
     */
    @JsonProperty("field")
    FIELD,

    /**
     * In an index only: the number as a link to the proposal's file, such as {@code [0007](XIP-0007-macros.md)}.
     */
    @JsonProperty("link")
    LINK
}
