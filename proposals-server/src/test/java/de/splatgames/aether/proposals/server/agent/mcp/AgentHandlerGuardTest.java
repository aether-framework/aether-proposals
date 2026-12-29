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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Tests that an unexpected failure inside a tool or resource handler reaches the agent only as a generic error, while
 * the details go to the server's log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ExtendWith(OutputCaptureExtension.class)
class AgentHandlerGuardTest {

    /**
     * A message no agent may ever see.
     */
    private static final String INTERNAL = "relation \"agent_token\" column token_hash leaked";

    @Test
    @DisplayName("a tool that fails unexpectedly answers a generic error and logs the details")
    void hidesToolFailures(@NotNull final CapturedOutput output) {
        final McpSchema.CallToolResult result = AgentHandlerGuard.tool("project_read", () -> {
            throw new IllegalStateException(INTERNAL);
        });
        assertThat(result.isError()).isTrue();
        assertThat(result.content().toString()).doesNotContain(INTERNAL).contains("The server failed");
        assertThat(String.valueOf(result.structuredContent())).doesNotContain(INTERNAL).contains("500");
        assertThat(output.getAll()).contains(INTERNAL).contains("project_read");
    }

    @Test
    @DisplayName("a tool that answers is passed through unchanged")
    void passesToolResults() {
        final McpSchema.CallToolResult fine = McpSchema.CallToolResult.builder().addTextContent("ok").build();
        assertThat(AgentHandlerGuard.tool("project_read", () -> fine)).isSameAs(fine);
    }

    @Test
    @DisplayName("a resource that fails unexpectedly throws a generic protocol error; its own refusals pass")
    void hidesResourceFailures(@NotNull final CapturedOutput output) {
        assertThatThrownBy(() -> AgentHandlerGuard.resource("proposals://x/proposals/1", () -> {
            throw new IllegalArgumentException(INTERNAL);
        })).isInstanceOfSatisfying(McpError.class, e -> {
            assertThat(e.getMessage()).doesNotContain(INTERNAL);
            assertThat(e.getJsonRpcError().code()).isEqualTo(McpSchema.ErrorCodes.INTERNAL_ERROR);
        });
        assertThat(output.getAll()).contains(INTERNAL);
        final McpError refused = McpError.RESOURCE_NOT_FOUND.apply("proposals://x/proposals/2");
        assertThatThrownBy(() -> AgentHandlerGuard.resource("proposals://x/proposals/2", () -> {
            throw refused;
        })).isSameAs(refused);
        final McpSchema.ReadResourceResult read = McpSchema.ReadResourceResult.builder(List.of()).build();
        assertThat(AgentHandlerGuard.resource("proposals://x/proposals/3", () -> read)).isSameAs(read);
    }
}
