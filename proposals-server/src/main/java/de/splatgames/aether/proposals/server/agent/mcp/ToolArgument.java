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


package de.splatgames.aether.proposals.server.agent.mcp;

import java.lang.reflect.Type;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One argument of a tool: a path variable, a query parameter or the request body of its REST operation.
 *
 * @param name         the argument's name, as the tool takes it
 * @param source       where the REST operation takes it from
 * @param type         the Java type the controller method takes
 * @param required     whether the tool must be given it
 * @param defaultValue the value the REST operation uses when it is left out, as text, or {@code null}
 * @param description  what it is, for models, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ToolArgument(@NotNull String name, @NotNull Source source, @NotNull Type type, boolean required,
                    @Nullable String defaultValue, @Nullable String description) {

    /**
     * The name of the argument that carries the request body.
     */
    @NotNull
    static final String BODY = "body";

    /**
     * Checks the required components.
     *
     * @param name         the argument's name, as the tool takes it
     * @param source       where the REST operation takes it from
     * @param type         the Java type the controller method takes
     * @param required     whether the tool must be given it
     * @param defaultValue the value the REST operation uses when it is left out, as text, or {@code null}
     * @param description  what it is, for models, or {@code null}
     * @throws NullPointerException if a required component is {@code null}
     */
    ToolArgument {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(type, "type");
    }

    /**
     * Where the REST operation takes an argument from.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Source {

        /**
         * A variable of the path.
         */
        PATH,

        /**
         * A query parameter.
         */
        QUERY,

        /**
         * The request body.
         */
        BODY
    }
}
