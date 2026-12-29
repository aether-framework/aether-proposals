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

package de.splatgames.aether.proposals.server.platform.markdown.highlight;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The time budgets of code highlighting, the settings {@code proposals.highlight.*}. They bound how long one text can
 * keep the server busy; a block that runs out of its budget is shown plain.
 *
 * <p>Coloring decorates a page, so its budgets are tight. The check of a draft or a version tells an author which
 * example does not parse, so its budgets are wider and a busy machine does not silently drop the answer.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @param blockBudget      the longest coloring one block may take where no check is shown
 * @param textBudget       the longest coloring all blocks of one such text may take together
 * @param checkBlockBudget the longest the check of one block may take
 * @param checkTextBudget  the longest the checks of all blocks of one text may take together
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ConfigurationProperties("proposals.highlight")
public record HighlightSettings(@DefaultValue("250ms") @NotNull Duration blockBudget,
                                @DefaultValue("2s") @NotNull Duration textBudget,
                                @DefaultValue("5s") @NotNull Duration checkBlockBudget,
                                @DefaultValue("10s") @NotNull Duration checkTextBudget) {

    /**
     * Checks the budgets, so a wrong one stops the start.
     *
     * @param blockBudget      the longest coloring one block may take where no check is shown
     * @param textBudget       the longest coloring all blocks of one such text may take together
     * @param checkBlockBudget the longest the check of one block may take
     * @param checkTextBudget  the longest the checks of all blocks of one text may take together
     * @throws NullPointerException     if a budget is {@code null}
     * @throws IllegalArgumentException if a budget is zero or negative
     */
    public HighlightSettings {
        positive(blockBudget, "block-budget");
        positive(textBudget, "text-budget");
        positive(checkBlockBudget, "check-block-budget");
        positive(checkTextBudget, "check-text-budget");
    }

    /**
     * Checks that a budget is positive.
     *
     * @param value the budget
     * @param name  its setting, for the message
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if it is zero or negative
     */
    private static void positive(@NotNull final Duration value, @NotNull final String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("proposals.highlight." + name + " must be positive");
        }
    }
}
