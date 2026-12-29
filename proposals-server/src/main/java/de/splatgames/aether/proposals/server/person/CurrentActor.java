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

import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Tells the proposal process who sent the request being handled.
 *
 * <p>The sign-in implements this interface: it reads the session, the token or the agent's credentials and names the
 * person (and the agent, if one acts). The proposal process never reads credentials itself.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #current()} is called on the thread that handles the request; it returns empty for a request nobody
 *       is signed in for, and never throws for a missing sign-in;</li>
 *   <li>the same request always yields the same actor.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Implementations are called by many request threads at once and must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface CurrentActor {

    /**
     * Returns who sent the request being handled on this thread.
     *
     * @return the actor, empty if nobody is signed in
     */
    @NotNull
    Optional<Actor> current();
}
