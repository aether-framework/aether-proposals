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

import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps unexpected failures of the MCP handlers away from the agent.
 *
 * <p>The SDK turns an exception that leaves a handler into a protocol error carrying the exception's message, which
 * may name tables, columns or other internals. Every tool and resource handler runs through this guard: what the
 * handler answers, and the protocol errors it raises on purpose, pass unchanged; anything else is logged in full on the
 * server and answered with a generic error.
 *
 * <p>Thread safety: stateless; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AgentHandlerGuard {

    /**
     * The words an agent sees for an unexpected failure.
     */
    @NotNull
    static final String FAILED = "The server failed; try again later";

    /**
     * Logs the failures with their details.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(AgentHandlerGuard.class);

    /**
     * Not instantiable.
     *
     * @throws AssertionError always
     */
    private AgentHandlerGuard() {
        throw new AssertionError("No instances");
    }

    /**
     * Runs a tool handler.
     *
     * @param tool    the tool's name, for the log
     * @param handler the handler
     * @return the handler's result, or a generic error result if it failed unexpectedly
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static McpSchema.CallToolResult tool(@NotNull final String tool,
                                         @NotNull final Supplier<McpSchema.CallToolResult> handler) {
        Objects.requireNonNull(tool, "tool");
        try {
            return Objects.requireNonNull(handler.get(), "result");
        } catch (final RuntimeException failed) {
            LOG.error("The tool {} failed", tool, failed);
            return McpSchema.CallToolResult.builder()
                    .addTextContent("{\"status\":500,\"title\":\"Internal Server Error\",\"detail\":\"" + FAILED
                            + "\"}")
                    .structuredContent(Map.of("status", 500, "title", "Internal Server Error", "detail", FAILED))
                    .isError(true)
                    .build();
        }
    }

    /**
     * Runs a resource handler.
     *
     * @param uri     the address read, for the log
     * @param handler the handler
     * @return the handler's result
     * @throws McpError the handler's own protocol error, or a generic internal error if it failed unexpectedly
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static McpSchema.ReadResourceResult resource(@NotNull final String uri,
                                                 @NotNull final Supplier<McpSchema.ReadResourceResult> handler) {
        Objects.requireNonNull(uri, "uri");
        try {
            return Objects.requireNonNull(handler.get(), "result");
        } catch (final McpError refused) {
            throw refused;
        } catch (final RuntimeException failed) {
            LOG.error("Reading the resource {} failed", uri, failed);
            throw McpError.builder(McpSchema.ErrorCodes.INTERNAL_ERROR).message(FAILED).build();
        }
    }
}
