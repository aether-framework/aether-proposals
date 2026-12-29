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

package de.splatgames.aether.proposals.server.platform.time;

import java.time.Clock;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the clock every service reads the time from: the system clock in UTC.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfiguration {

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public ClockConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the clock of the server.
     *
     * @return the system clock in UTC
     */
    @NotNull
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
