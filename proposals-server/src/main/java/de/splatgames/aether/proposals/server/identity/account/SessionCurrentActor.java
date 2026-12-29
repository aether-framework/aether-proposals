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

package de.splatgames.aether.proposals.server.identity.account;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.ActorKind;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.person.PersonId;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Tells the proposal process who sent a request, from the signed-in browser session or the agent token of the
 * request.
 *
 * <p>The person is the account's id, so it stays the same when the account changes its username, address or way of
 * signing in. Only an account that may act counts: an active account that has nothing left to set up. A session that
 * waits for its second step, a disabled account, or one that still has to set up a sign-in method or a second factor
 * the instance requires, acts as nobody, so the proposal process refuses its writes.
 *
 * <p>Every actor from a session is the person themself. An agent acting for a person comes in through its own token,
 * whose authentication carries an {@link Actor} of kind agent for the same account as its details; then the actor is
 * that agent, {@link Actor#agent(PersonId, String)}, so every change it makes is marked as an agent's. Details naming
 * any other person are ignored.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any request thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SessionCurrentActor implements CurrentActor {

    /**
     * The signed-in account.
     */
    @NotNull
    private final CurrentAccount accounts;

    /**
     * Creates the source.
     *
     * @param accounts names the signed-in account
     * @throws NullPointerException if {@code accounts} is {@code null}
     */
    public SessionCurrentActor(@NotNull final CurrentAccount accounts) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
    }

    /**
     * Returns the person the session is signed in as.
     *
     * @param account an account
     * @return the account's person
     * @throws NullPointerException if {@code account} is {@code null}
     */
    @NotNull
    public static PersonId person(@NotNull final Account account) {
        return PersonId.of(Objects.requireNonNull(account, "account").id());
    }

    /**
     * {@inheritDoc}
     *
     * @return the signed-in person acting themself, the agent acting for them, or empty for nobody or an account
     *     that may not act yet
     */
    @NotNull
    @Override
    public Optional<Actor> current() {
        return this.accounts.find().filter(account -> this.accounts.requirements(account).isEmpty())
                .map(account -> actorFor(person(account)));
    }

    /**
     * Returns who acts for a person in the current request: the agent the authentication names, if it acts for this
     * person, otherwise the person themself.
     *
     * @param person the signed-in person
     * @return the actor
     */
    @NotNull
    private static Actor actorFor(@NotNull final PersonId person) {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getDetails() instanceof final Actor acting
                && acting.kind() == ActorKind.AGENT && acting.person().equals(person)) {
            return acting;
        }
        return Actor.person(person);
    }
}
