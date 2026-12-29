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

package de.splatgames.aether.proposals.server.discussion.event;

import org.jetbrains.annotations.NotNull;

/**
 * Writes a discussion event down inside the transaction that raises it, so whatever listens can act on it later and
 * never loses it: the record commits with the change or rolls back with it.
 *
 * <p>{@link DiscussionEvents#raise} calls every recorder the application provides before it holds the event for the
 * listeners that run after the commit. A recorder that throws fails the change itself, so a recorder only writes in
 * the current transaction and does no slow work: anything that may fail or take long belongs to whoever later reads
 * what it wrote. Implementations are Spring beans and must be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface DiscussionEventRecorder {

    /**
     * Writes an event down in the current transaction, or at once if there is none.
     *
     * @param event the event
     * @throws NullPointerException if {@code event} is {@code null}
     */
    void record(@NotNull final DiscussionEvent event);
}
