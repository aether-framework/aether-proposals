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

import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;

/**
 * Takes part in every state change of a proposal, inside its transaction: what a listener writes commits or rolls
 * back together with the move. A failure refuses the move.
 *
 * <p>Other features keep their own records in step with a proposal's state this way; the discussions, for example,
 * close an open review round when the proposal leaves review. Listeners are Spring beans; the
 * {@link StateService} asks for them at every move.
 *
 * <p>A listener also hears of asks for a state change and of declined asks, in the same way, through
 * {@link #asked(StateAsk)}; the notifications tell the people the ask waits for this way.
 *
 * <p>A listener may move the end of the minimum review time later, through {@link #reviewExtension(Located)}: the
 * review rounds do so when someone extends the open round, and every move that waits for a minimum review time then
 * waits that much longer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface StateMoveListener {

    /**
     * Reacts to a state change that was just written, before its transaction commits.
     *
     * @param move the move
     */
    void moved(@NotNull final StateMove move);

    /**
     * Reacts to an ask for a state change, or to the decline of one, that was just written, before its transaction
     * commits. The default does nothing.
     *
     * @param ask the ask or the decline, with the people it concerns
     */
    default void asked(@NotNull final StateAsk ask) {
        // Most listeners only follow the moves.
    }

    /**
     * Returns how much later than the template's minimum review time the moves out of the proposal's current state
     * may be made, because someone extended the review. The default extends nothing.
     *
     * @param located the proposal, read in the caller's transaction
     * @return the extension, never negative; {@link Duration#ZERO} for none
     */
    @NotNull
    default Duration reviewExtension(@NotNull final Located located) {
        return Duration.ZERO;
    }

    /**
     * Reacts to the states of a project's proposals having been set without a move, before the transaction commits:
     * by an import, or by a template version that renames states. Whatever a listener keeps in step with the states
     * it brings in step here. The default does nothing.
     *
     * @param project  the project as it stands now, locked exclusively by the caller
     * @param template the template version in force now
     */
    default void settled(@NotNull final Project project, @NotNull final TemplateDefinition template) {
        // Most listeners only follow the moves.
    }
}
