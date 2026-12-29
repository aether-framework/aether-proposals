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

import org.jetbrains.annotations.NotNull;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

/**
 * Starts a database for a test context and stops it with the context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WithPostgres implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    /**
     * Starts a database and tells the server where it is.
     *
     * @param context the context that is about to start
     */
    @Override
    public void initialize(@NotNull final ConfigurableApplicationContext context) {
        final TestPostgres postgres = TestPostgres.start();
        context.addApplicationListener((ApplicationListener<ContextClosedEvent>) event -> postgres.close());
        TestPropertyValues.of("spring.datasource.url=" + postgres.url(),
                "spring.datasource.username=" + TestPostgres.USER,
                "spring.datasource.password=" + postgres.password()).applyTo(context);
    }
}
