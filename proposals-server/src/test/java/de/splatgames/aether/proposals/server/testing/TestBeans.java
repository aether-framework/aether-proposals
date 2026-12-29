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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * The beans every server test context adds: a clock tests can move and a mailer that records what it would send.
 *
 * <p>Both are primary beans of their own names, so they win over the server's without overriding a bean definition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestBeans {

    /**
     * Creates the configuration.
     */
    public TestBeans() {
        // Spring creates the instance.
    }

    /**
     * The clock of the server.
     *
     * @return a clock tests can move forward
     */
    @NotNull
    @Bean
    @Primary
    public MutableClock testClock() {
        return new MutableClock();
    }

    /**
     * The mailer of the server.
     *
     * @return a mailer that records the mails
     */
    @NotNull
    @Bean
    @Primary
    public RecordingConfirmationMailer recordingConfirmationMailer() {
        return new RecordingConfirmationMailer();
    }
}
