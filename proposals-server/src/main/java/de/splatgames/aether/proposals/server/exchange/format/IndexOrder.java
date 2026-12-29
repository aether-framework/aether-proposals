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
 * The order of the rows of a generated index.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IndexFormat
 */
public enum IndexOrder {

    /**
     * By number, lowest first.
     */
    @JsonProperty("number")
    NUMBER,

    /**
     * By group in the template's order of groups, then by number; proposals without a group come last.
     */
    @JsonProperty("group-then-number")
    GROUP_THEN_NUMBER
}
