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
import org.jetbrains.annotations.Nullable;

/**
 * How the discussions of a project's proposals behave.
 *
 * <p>In JSON: {@code {"afterDecision": "open"}}. A template that leaves the object or its value out gets
 * {@link #DEFAULT}. Instances are immutable and thread-safe.
 *
 * @param afterDecision what happens to a proposal's discussion once a decision is posted in it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateDefinition#discussion()
 */
public record DiscussionRules(@NotNull AfterDecision afterDecision) {

    /**
     * The rules of a template that names none: discussions stay open after a decision.
     */
    @NotNull
    public static final DiscussionRules DEFAULT = new DiscussionRules(AfterDecision.OPEN);

    /**
     * Turns a missing value into {@link AfterDecision#OPEN}.
     *
     * @param afterDecision what happens after a decision, or {@code null} for {@link AfterDecision#OPEN}
     */
    public DiscussionRules(@Nullable final AfterDecision afterDecision) {
        this.afterDecision = afterDecision == null ? AfterDecision.OPEN : afterDecision;
    }
}
