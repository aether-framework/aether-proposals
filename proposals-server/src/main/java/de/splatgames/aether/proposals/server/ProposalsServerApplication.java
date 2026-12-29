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

package de.splatgames.aether.proposals.server;

import org.jetbrains.annotations.NotNull;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Starts the Aether Proposals server.
 *
 * <p>The server needs a PostgreSQL database, named by {@code spring.datasource.url}; Flyway brings its schema up to
 * date before the server accepts requests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootApplication
public class ProposalsServerApplication {

    /**
     * Creates the configuration class; Spring instantiates it while starting.
     */
    public ProposalsServerApplication() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Starts the server with the given command-line arguments, which override the settings of
     * {@code application.properties}.
     *
     * @param arguments the command-line arguments, for example {@code --server.port=9090}
     */
    public static void main(@NotNull final String[] arguments) {
        SpringApplication.run(ProposalsServerApplication.class, arguments);
    }
}
