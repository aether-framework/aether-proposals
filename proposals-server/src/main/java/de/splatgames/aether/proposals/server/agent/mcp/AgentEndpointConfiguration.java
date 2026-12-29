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

import de.splatgames.aether.proposals.server.agent.access.AgentSecurityConfiguration;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.platform.web.ApiProblemHandler;
import de.splatgames.aether.proposals.server.platform.web.BodyLimitFilter;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/**
 * The MCP endpoint at {@value AgentSecurityConfiguration#PATH}: streamable HTTP, stateless, one JSON-RPC request per
 * POST.
 *
 * <p>Requests reach it only through the agent filter chain, so every call carries the authentication of a live agent
 * token. The tools and resources run as that agent acting for its person.
 *
 * <p>Thread safety: configuration; the beans are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class AgentEndpointConfiguration {

    /**
     * The name the server introduces itself with.
     */
    @NotNull
    public static final String SERVER_NAME = "aether-proposals";

    /**
     * What a model is told about the server when it connects.
     */
    @NotNull
    public static final String INSTRUCTIONS = "Aether Proposals is where a project's changes are proposed, discussed "
            + "and decided. Every tool acts for the person who created this connection's token, with exactly their "
            + "rights; every change is recorded as made by this agent for them. Start with project_read for a project "
            + "key, then proposal_list. Proposals are written as drafts (draft_read, draft_save with the version it "
            + "returned) and published as versions (revision_publish). Discussions are read with discussion_read and "
            + "post_list. A refused call returns an error with a problem document: status, type, title, detail.";

    /**
     * Creates the configuration.
     */
    public AgentEndpointConfiguration() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Resolves the tools against the REST operations.
     *
     * @param mapping the REST operations
     * @param json    the REST API's mapper
     * @return the tools
     */
    @NotNull
    @Bean
    public AgentTools agentTools(@NotNull @Qualifier("requestMappingHandlerMapping")
                                 final RequestMappingHandlerMapping mapping,
                                 @NotNull final JsonMapper json) {
        return new AgentTools(mapping, json);
    }

    /**
     * Runs tool calls.
     *
     * @param json     the REST API's mapper
     * @param problems writes the problem documents of refusals
     * @return the runner
     */
    @NotNull
    @Bean
    public AgentToolCalls agentToolCalls(@NotNull final JsonMapper json, @NotNull final ApiProblemHandler problems) {
        return new AgentToolCalls(json, problems);
    }

    /**
     * Reads the resources.
     *
     * @param tools the tools
     * @param calls runs tool calls
     * @param json  the REST API's mapper
     * @return the resources
     */
    @NotNull
    @Bean
    public AgentResources agentResources(@NotNull final AgentTools tools, @NotNull final AgentToolCalls calls,
                                         @NotNull final JsonMapper json) {
        return new AgentResources(tools, calls, json);
    }

    /**
     * Creates the transport, the servlet that answers the endpoint; it accepts browser requests only from the
     * instance's own origin.
     *
     * @param settings knows the instance's public address
     * @return the transport
     */
    @NotNull
    @Bean
    public HttpServletStatelessServerTransport agentTransport(@NotNull final InstanceSettings settings) {
        return HttpServletStatelessServerTransport.builder()
                .httpHeaderValidator(new AgentOriginValidator(settings))
                .jsonMapper(McpJsonDefaults.getMapper())
                .messageEndpoint(AgentSecurityConfiguration.PATH)
                .contextExtractor(AgentToolCalls::context)
                .maxRequestSize((int) BodyLimitFilter.LIMIT)
                .build();
    }

    /**
     * Registers the transport at the endpoint's address.
     *
     * @param transport the transport
     * @return the registration
     */
    @NotNull
    @Bean
    public ServletRegistrationBean<HttpServletStatelessServerTransport> agentEndpoint(
            @NotNull final HttpServletStatelessServerTransport transport) {
        final ServletRegistrationBean<HttpServletStatelessServerTransport> registration =
                new ServletRegistrationBean<>(transport, AgentSecurityConfiguration.PATH);
        registration.setName("agentMcpEndpoint");
        return registration;
    }

    /**
     * Creates the MCP server with the tools and resources and connects it to the transport.
     *
     * @param transport the transport
     * @param tools     the tools
     * @param calls     runs tool calls
     * @param resources the resources
     * @return the server
     */
    @NotNull
    @Bean
    public McpStatelessSyncServer agentMcpServer(@NotNull final HttpServletStatelessServerTransport transport,
                                                 @NotNull final AgentTools tools,
                                                 @NotNull final AgentToolCalls calls,
                                                 @NotNull final AgentResources resources) {
        final List<SyncToolSpecification> specifications = tools.all().stream()
                .map(tool -> new SyncToolSpecification(tool.tool(),
                        (context, request) -> AgentHandlerGuard.tool(tool.entry().name(),
                                () -> calls.call(tool, context, request.arguments()))))
                .toList();
        return McpServer.sync(transport)
                .serverInfo(SERVER_NAME, version())
                .instructions(INSTRUCTIONS)
                .jsonMapper(McpJsonDefaults.getMapper())
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).resources(false, false).build())
                .strictToolNameValidation(true)
                .validateToolInputs(false)
                .immediateExecution(true)
                .tools(specifications)
                .resourceTemplates(resources.templates())
                .build();
    }

    /**
     * Returns the server's version, from the jar's manifest.
     *
     * @return the version, or {@code "dev"} when run from classes
     */
    @NotNull
    static String version() {
        final String version = AgentEndpointConfiguration.class.getPackage().getImplementationVersion();
        return version == null || version.isBlank() ? "dev" : version;
    }
}
