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

import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Publishes discussion events once the transaction that caused them has committed.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Inside a transaction, events are held and published in the order they were raised, after the commit; a
 *       rollback drops them, so nobody is told of a post that was never written.</li>
 *   <li>Outside a transaction, an event is published at once.</li>
 *   <li>A listener that fails does not undo the write, which has already committed.</li>
 *   <li>Before that, every {@link DiscussionEventRecorder} writes the event down in the same transaction, so a
 *       consumer that must never miss an event reads it from there rather than from a listener.</li>
 * </ul>
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DiscussionEvents {

    /**
     * Logs listeners that fail after a commit.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(DiscussionEvents.class);

    /**
     * Publishes to the application's listeners.
     */
    @NotNull
    private final ApplicationEventPublisher publisher;

    /**
     * Looks up mentioned people, if an account store provides it.
     */
    @NotNull
    private final ObjectProvider<PersonDirectory> directory;

    /**
     * Write events down in the raising transaction.
     */
    @NotNull
    private final ObjectProvider<DiscussionEventRecorder> recorders;

    /**
     * Creates the publisher.
     *
     * @param publisher publishes to the application's listeners
     * @param directory looks up mentioned people, if an account store provides it
     * @param recorders write events down in the raising transaction, if the application provides any
     * @throws NullPointerException if an argument is {@code null}
     */
    public DiscussionEvents(@NotNull final ApplicationEventPublisher publisher,
                            @NotNull final ObjectProvider<PersonDirectory> directory,
                            @NotNull final ObjectProvider<DiscussionEventRecorder> recorders) {
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.directory = Objects.requireNonNull(directory, "directory");
        this.recorders = Objects.requireNonNull(recorders, "recorders");
    }

    /**
     * Raises an event: has every recorder write it down at once, then publishes it after the current transaction
     * commits, or at once without one.
     *
     * @param event the event
     * @throws NullPointerException if {@code event} is {@code null}
     */
    public void raise(@NotNull final DiscussionEvent event) {
        Objects.requireNonNull(event, "event");
        this.recorders.orderedStream().forEach(recorder -> recorder.record(event));
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            this.publisher.publishEvent(event);
            return;
        }
        final Pending held = (Pending) TransactionSynchronizationManager.getResource(this);
        if (held != null) {
            held.events.add(event);
            return;
        }
        final Pending pending = new Pending(this);
        pending.events.add(event);
        TransactionSynchronizationManager.bindResource(this, pending);
        TransactionSynchronizationManager.registerSynchronization(pending);
    }

    /**
     * Finds the person a mention names.
     *
     * @param username the name in lower case
     * @return the person, empty if no account has the name or no account store is present
     */
    @NotNull
    public Optional<PersonId> person(@NotNull final String username) {
        final PersonDirectory found = this.directory.getIfAvailable();
        return found == null ? Optional.empty() : found.byUsername(username);
    }

    /**
     * The events held until one transaction commits.
     *
     * <p>Used by one transaction's thread only.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Pending implements TransactionSynchronization {

        /**
         * The publisher that registered it.
         */
        @NotNull
        private final DiscussionEvents owner;

        /**
         * The events, in the order they were raised.
         */
        @NotNull
        private final List<DiscussionEvent> events = new ArrayList<>();

        /**
         * Creates an empty holder.
         *
         * @param owner the publisher that registers it
         */
        Pending(@NotNull final DiscussionEvents owner) {
            this.owner = owner;
        }

        /**
         * Lets go of the held events when the transaction ends, committed or not.
         *
         * @param status how it ended
         */
        @Override
        public void afterCompletion(final int status) {
            TransactionSynchronizationManager.unbindResourceIfPossible(this.owner);
        }

        /**
         * Publishes the held events.
         */
        @Override
        public void afterCommit() {
            for (final DiscussionEvent event : this.events) {
                try {
                    this.owner.publisher.publishEvent(event);
                } catch (final RuntimeException failure) {
                    LOGGER.warn("A listener failed on {}; the write it reports has committed", event, failure);
                }
            }
        }
    }
}
