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


package de.splatgames.aether.proposals.server.testing;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.CurrentActor;
import de.splatgames.aether.proposals.server.person.PersonId;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Tells the server under test who sends a request, from the test headers {@value #PERSON} (the person's UUID) and
 * {@value #AGENT} (the name of an agent acting for that person). A request without them is answered by the other
 * {@link CurrentActor} beans of the server, so the real sign-in keeps working in tests.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Primary
@Component
public class TestActors implements CurrentActor {

    /**
     * The header that names the person.
     */
    public static final String PERSON = "X-Test-Person";

    /**
     * The header that names the agent acting for the person.
     */
    public static final String AGENT = "X-Test-Agent";

    /**
     * The server's other ways to tell who asks.
     */
    @NotNull
    private final ObjectProvider<CurrentActor> others;

    /**
     * Creates the bean.
     *
     * @param others every {@link CurrentActor} bean, this one included
     */
    public TestActors(@NotNull final ObjectProvider<CurrentActor> others) {
        this.others = Objects.requireNonNull(others, "others");
    }

    /**
     * Returns the actor the test headers name, or else the one the server's other beans find.
     *
     * @return the actor, empty if nobody is signed in
     */
    @NotNull
    @Override
    public Optional<Actor> current() {
        if (RequestContextHolder.getRequestAttributes() instanceof final ServletRequestAttributes attributes) {
            final HttpServletRequest request = attributes.getRequest();
            final String person = request.getHeader(PERSON);
            if (person != null) {
                final String agent = request.getHeader(AGENT);
                final PersonId id = PersonId.parse(person);
                return Optional.of(agent == null ? Actor.person(id) : Actor.agent(id, agent));
            }
        }
        return this.others.orderedStream().filter(other -> !(other instanceof TestActors)).map(CurrentActor::current)
                .flatMap(Optional::stream).findFirst();
    }
}
