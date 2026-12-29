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


package de.splatgames.aether.proposals.server.template;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * The conditions a transition must meet beyond who makes it. Every guard that is switched on must pass; a transition
 * with all guards off passes whenever the person holds one of its roles.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param requiredFilled    the title, the group (if the template has groups) and every header field and section
 *                          required in the target state are filled in the newest published version
 * @param decisionNote      the person must write a reason
 * @param noOpenObjections  nobody holds an objection on the newest published version, counting objections carried
 *                          over from earlier versions until their holders withdraw them
 * @param minimumReviewDays how many whole days the proposal must have been in its current state, 0 for no minimum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TransitionDefinition
 */
public record Guards(boolean requiredFilled,
                     boolean decisionNote,
                     boolean noOpenObjections,
                     @Range(from = 0, to = Guards.MAXIMUM_REVIEW_DAYS) int minimumReviewDays) {

    /**
     * The longest minimum review period a template may ask for, in days.
     */
    public static final int MAXIMUM_REVIEW_DAYS = 365;

    /**
     * Guards that are all switched off.
     */
    public static final Guards NONE = new Guards(false, false, false, 0);

    /**
     * Returns guards that ask only for a written reason.
     *
     * @return the guards
     */
    @NotNull
    public static Guards note() {
        return new Guards(false, true, false, 0);
    }
}
