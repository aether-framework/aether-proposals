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

import de.splatgames.aether.proposals.server.identity.throttle.SignInThrottle;
import org.jetbrains.annotations.NotNull;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

/**
 * Gives every test of the shared server a fresh sign-in throttle.
 *
 * <p>All tests reach the server from 127.0.0.1, so the failed sign-ins of the whole suite would add up in that one
 * address's budget and hold back tests that have nothing to do with guessing. A test of the throttle does its
 * guessing within its own method, where the budgets hold as on a real instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FreshThrottle extends AbstractTestExecutionListener {

    /**
     * Creates the listener; Spring's test context makes it.
     */
    public FreshThrottle() {
        // Made by the test context.
    }

    /**
     * Clears the throttle before each test method.
     *
     * @param context the test context
     */
    @Override
    public void beforeTestMethod(@NotNull final TestContext context) {
        context.getApplicationContext().getBean(SignInThrottle.class).clear();
    }
}
