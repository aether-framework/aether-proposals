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

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Why a state change is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Refusal
 */
public enum RefusalReason {

    /**
     * The template has no transition between the two states.
     */
    @JsonProperty("no-such-transition")
    NO_SUCH_TRANSITION,

    /**
     * The person holds none of the roles the transition names.
     */
    @JsonProperty("role")
    ROLE,

    /**
     * The transition needs filled parts, and no version has been published yet.
     */
    @JsonProperty("no-version")
    NO_VERSION,

    /**
     * Parts required in the target state are empty in the newest published version.
     */
    @JsonProperty("required-missing")
    REQUIRED_MISSING,

    /**
     * The transition needs a written reason, and none was given.
     */
    @JsonProperty("decision-note")
    DECISION_NOTE,

    /**
     * Somebody holds an objection on the newest published version, taken on it or carried over from an earlier one.
     */
    @JsonProperty("open-objections")
    OPEN_OBJECTIONS,

    /**
     * The minimum time in the current state has not passed yet.
     */
    @JsonProperty("review-period")
    REVIEW_PERIOD
}
