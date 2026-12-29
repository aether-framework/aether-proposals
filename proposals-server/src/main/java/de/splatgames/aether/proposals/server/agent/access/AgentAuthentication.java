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


package de.splatgames.aether.proposals.server.agent.access;

import de.splatgames.aether.proposals.server.agent.token.AgentCredential;
import de.splatgames.aether.proposals.server.agent.token.AgentTokenScope;
import de.splatgames.aether.proposals.server.identity.account.SessionCurrentActor;
import de.splatgames.aether.proposals.server.person.Actor;
import java.io.Serial;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * An agent, accepted by its token, acting for the token's person.
 *
 * <p>The principal is the person's username, so everything that looks up the signed-in account finds the person;
 * the details are the {@link Actor} of kind agent, named after the token, so the proposal process marks every change as
 * the agent's. The credentials are always empty: the token is never kept in the authentication, so it cannot reach a
 * log through it.
 *
 * <p>Thread safety: immutable after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentAuthentication extends AbstractAuthenticationToken {

    /**
     * The serialization version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The person's username.
     */
    @NotNull
    private final String username;

    /**
     * The token's id.
     */
    @NotNull
    private final UUID token;

    /**
     * What the token may do.
     */
    @NotNull
    private final AgentTokenScope scope;

    /**
     * Creates the authentication of an accepted token.
     *
     * @param credential the token and its person
     * @throws NullPointerException if {@code credential} is {@code null}
     */
    public AgentAuthentication(@NotNull final AgentCredential credential) {
        super(List.of(new SimpleGrantedAuthority("ROLE_AGENT")));
        Objects.requireNonNull(credential, "credential");
        this.username = credential.account().username();
        this.token = credential.token().id();
        this.scope = credential.token().scope();
        super.setDetails(Actor.agent(SessionCurrentActor.person(credential.account()), credential.token().name(),
                credential.token().id()));
        super.setAuthenticated(true);
    }

    /**
     * Returns the agent and the person it acts for.
     *
     * @return the actor, of kind agent
     */
    @NotNull
    public Actor actor() {
        return (Actor) Objects.requireNonNull(this.getDetails());
    }

    /**
     * Returns the token's id.
     *
     * @return the id
     */
    @NotNull
    public UUID token() {
        return this.token;
    }

    /**
     * Returns what the token may do.
     *
     * @return the scope
     */
    @NotNull
    public AgentTokenScope scope() {
        return this.scope;
    }

    /**
     * Returns nothing: the token is not kept.
     *
     * @return an empty string
     */
    @NotNull
    @Override
    public Object getCredentials() {
        return "";
    }

    /**
     * Returns the person's username.
     *
     * @return the username
     */
    @NotNull
    @Override
    public Object getPrincipal() {
        return this.username;
    }

    /**
     * Refuses to change the details: they are the agent the token names.
     *
     * @param details ignored
     * @throws UnsupportedOperationException always
     */
    @Override
    public void setDetails(@Nullable final Object details) {
        throw new UnsupportedOperationException("The details of an agent authentication are its agent");
    }

    /**
     * Describes the authentication without any secret.
     *
     * @return the description
     */
    @NotNull
    @Override
    public String toString() {
        return "AgentAuthentication[person=" + this.username + ", token=" + this.token + ", scope=" + this.scope + "]";
    }

    /**
     * Compares by person, token and scope.
     *
     * @param other the other object
     * @return whether both name the same token for the same person
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final AgentAuthentication that && this.username.equals(that.username)
                && this.token.equals(that.token) && this.scope == that.scope;
    }

    /**
     * Returns a hash of the token's id.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return this.token.hashCode();
    }
}
