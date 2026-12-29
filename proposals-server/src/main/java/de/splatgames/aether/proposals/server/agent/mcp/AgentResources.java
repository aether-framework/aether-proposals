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

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncResourceTemplateSpecification;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.json.JsonMapper;

/**
 * The MCP resources: a proposal's text and a discussion's thread, each read through the tools that read them, so a
 * resource shows exactly what the person may read.
 *
 * <ul>
 *   <li>{@value #PROPOSAL}: the proposal, its versions and the newest version's text, or the draft while there is no
 *   version yet and the person may read it;</li>
 *   <li>{@value #PROPOSAL_DISCUSSION}: the discussion of a proposal and its first page of posts;</li>
 *   <li>{@value #DISCUSSION}: a discussion by its number and its first page of posts.</li>
 * </ul>
 *
 * <p>Thread safety: immutable; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentResources {

    /**
     * The address of a proposal's text.
     */
    @NotNull
    public static final String PROPOSAL = "proposals://{key}/proposals/{number}";

    /**
     * The address of a proposal's discussion.
     */
    @NotNull
    public static final String PROPOSAL_DISCUSSION = "proposals://{key}/proposals/{number}/discussion";

    /**
     * The address of a discussion.
     */
    @NotNull
    public static final String DISCUSSION = "proposals://{key}/discussions/{number}";

    /**
     * Matches the address of a proposal's text.
     */
    @NotNull
    private static final Pattern PROPOSAL_URI = Pattern.compile("proposals://([^/]+)/proposals/(\\d{1,9})");

    /**
     * Matches the address of a proposal's discussion.
     */
    @NotNull
    private static final Pattern PROPOSAL_DISCUSSION_URI =
            Pattern.compile("proposals://([^/]+)/proposals/(\\d{1,9})/discussion");

    /**
     * Matches the address of a discussion.
     */
    @NotNull
    private static final Pattern DISCUSSION_URI = Pattern.compile("proposals://([^/]+)/discussions/(\\d{1,9})");

    /**
     * The media type of every resource.
     */
    @NotNull
    private static final String JSON = "application/json";

    /**
     * Finds the tools.
     */
    @NotNull
    private final AgentTools tools;

    /**
     * Runs the tools.
     */
    @NotNull
    private final AgentToolCalls calls;

    /**
     * Writes the resources.
     */
    @NotNull
    private final JsonMapper json;

    /**
     * Creates the resources.
     *
     * @param tools finds the tools
     * @param calls runs the tools
     * @param json  writes the resources
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentResources(@NotNull final AgentTools tools, @NotNull final AgentToolCalls calls,
                          @NotNull final JsonMapper json) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.calls = Objects.requireNonNull(calls, "calls");
        this.json = Objects.requireNonNull(json, "json");
    }

    /**
     * Returns the resource templates with their readers.
     *
     * @return the templates
     */
    @NotNull
    @Unmodifiable
    public List<SyncResourceTemplateSpecification> templates() {
        return List.of(
                new SyncResourceTemplateSpecification(template(PROPOSAL, "proposal", "Proposal text",
                        "A proposal with its versions and the text of its newest version (its draft before the "
                                + "first version, if the person may read it)."),
                        (context, request) -> AgentHandlerGuard.resource(request.uri(),
                                () -> this.readProposal(context, request))),
                new SyncResourceTemplateSpecification(template(PROPOSAL_DISCUSSION, "proposal-discussion",
                        "Proposal discussion", "The discussion of a proposal with its first page of posts."),
                        (context, request) -> AgentHandlerGuard.resource(request.uri(),
                                () -> this.readProposalDiscussion(context, request))),
                new SyncResourceTemplateSpecification(template(DISCUSSION, "discussion", "Discussion thread",
                        "A general topic or proposal discussion, by its number, with its first page of posts."),
                        (context, request) -> AgentHandlerGuard.resource(request.uri(),
                                () -> this.readDiscussion(context, request))));
    }

    /**
     * Describes a resource template.
     *
     * @param uri         the address template
     * @param name        the name
     * @param title       the title
     * @param description what it holds
     * @return the template
     */
    @NotNull
    private static McpSchema.ResourceTemplate template(@NotNull final String uri, @NotNull final String name,
                                                       @NotNull final String title,
                                                       @NotNull final String description) {
        return McpSchema.ResourceTemplate.builder(uri, name).title(title).description(description).mimeType(JSON)
                .build();
    }

    /**
     * Reads a proposal's text.
     *
     * @param context the transport context
     * @param request the read request
     * @return the resource
     * @throws McpError if the address is not a proposal's or the person may not read it
     */
    @NotNull
    McpSchema.ReadResourceResult readProposal(@NotNull final McpTransportContext context,
                                              @NotNull final McpSchema.ReadResourceRequest request) {
        final Matcher address = match(PROPOSAL_URI, request.uri());
        final Map<String, Object> at = Map.of("key", address.group(1), "number",
                Integer.parseInt(address.group(2)));
        final Map<String, Object> result = new LinkedHashMap<>();
        result.put("proposal", this.read(context, "proposal_read", at));
        final Object revisions = this.read(context, "revision_list", at);
        result.put("revisions", revisions);
        final int newest = newest(revisions);
        if (newest > 0) {
            final Map<String, Object> revision = new LinkedHashMap<>(at);
            revision.put("revision", newest);
            result.put("newest", this.read(context, "revision_read", revision));
        } else {
            final AgentToolCalls.Outcome draft = this.calls.run(this.tool("draft_read"), context, at);
            if (!draft.error()) {
                result.put("draft", draft.value());
            }
        }
        return this.resource(request.uri(), result);
    }

    /**
     * Returns the highest version number of a version list.
     *
     * @param revisions the version list
     * @return the number, or {@code 0} if the list has none
     */
    private static int newest(@Nullable final Object revisions) {
        int newest = 0;
        if (revisions instanceof final List<?> list) {
            for (final Object item : list) {
                if (item instanceof final Map<?, ?> revision && revision.get("number") instanceof final Number number) {
                    newest = Math.max(newest, number.intValue());
                }
            }
        }
        return newest;
    }

    /**
     * Reads a proposal's discussion.
     *
     * @param context the transport context
     * @param request the read request
     * @return the resource
     * @throws McpError if the address is not a proposal discussion's or the person may not read it
     */
    @NotNull
    McpSchema.ReadResourceResult readProposalDiscussion(@NotNull final McpTransportContext context,
                                                        @NotNull final McpSchema.ReadResourceRequest request) {
        final Matcher address = match(PROPOSAL_DISCUSSION_URI, request.uri());
        final Object discussion = this.read(context, "proposal_discussion_read", Map.of("key", address.group(1),
                "number", Integer.parseInt(address.group(2))));
        final Object number = discussion instanceof final Map<?, ?> map ? map.get("number") : null;
        return this.resource(request.uri(), this.thread(context, address.group(1), discussion, number));
    }

    /**
     * Reads a discussion.
     *
     * @param context the transport context
     * @param request the read request
     * @return the resource
     * @throws McpError if the address is not a discussion's or the person may not read it
     */
    @NotNull
    McpSchema.ReadResourceResult readDiscussion(@NotNull final McpTransportContext context,
                                                @NotNull final McpSchema.ReadResourceRequest request) {
        final Matcher address = match(DISCUSSION_URI, request.uri());
        final Map<String, Object> at = Map.of("key", address.group(1), "number",
                Integer.parseInt(address.group(2)));
        return this.resource(request.uri(), this.thread(context, address.group(1),
                this.read(context, "discussion_read", at), at.get("number")));
    }

    /**
     * Puts a discussion and its first page of posts together.
     *
     * @param context    the transport context
     * @param key        the project key
     * @param discussion the discussion
     * @param number     its number, or {@code null} if unknown
     * @return the thread
     */
    @NotNull
    private Map<String, Object> thread(@NotNull final McpTransportContext context, @NotNull final String key,
                                       @NotNull final Object discussion, @Nullable final Object number) {
        final Map<String, Object> result = new LinkedHashMap<>();
        result.put("discussion", discussion);
        if (number != null) {
            result.put("posts", this.read(context, "post_list", Map.of("key", key, "number", number)));
        }
        return result;
    }

    /**
     * Runs a reading tool and returns its value.
     *
     * @param context   the transport context
     * @param tool      the tool's name
     * @param arguments its arguments
     * @return the value
     * @throws McpError if the tool refuses
     */
    @NotNull
    private Object read(@NotNull final McpTransportContext context, @NotNull final String tool,
                        @NotNull final Map<String, Object> arguments) {
        final AgentToolCalls.Outcome outcome = this.calls.run(this.tool(tool), context, arguments);
        if (outcome.error()) {
            final Map<?, ?> problem = (Map<?, ?>) outcome.value();
            throw McpError.builder(outcome.status() == 404 ? McpSchema.ErrorCodes.RESOURCE_NOT_FOUND
                            : McpSchema.ErrorCodes.INVALID_REQUEST)
                    .message(String.valueOf(problem.get("detail")))
                    .data(problem)
                    .build();
        }
        return outcome.value();
    }

    /**
     * Returns a tool by name.
     *
     * @param name the tool's name
     * @return the tool
     * @throws IllegalStateException if there is no such tool
     */
    @NotNull
    private AgentTool tool(@NotNull final String name) {
        return this.tools.find(name).orElseThrow(() -> new IllegalStateException("No tool " + name));
    }

    /**
     * Writes a resource.
     *
     * @param uri   its address
     * @param value its content
     * @return the resource
     */
    @NotNull
    private McpSchema.ReadResourceResult resource(@NotNull final String uri, @NotNull final Object value) {
        return McpSchema.ReadResourceResult.builder(List.of(McpSchema.TextResourceContents.builder(uri,
                this.json.writeValueAsString(value)).mimeType(JSON).build())).build();
    }

    /**
     * Matches an address against its template.
     *
     * @param pattern the template's pattern
     * @param uri     the address
     * @return the match
     * @throws McpError if the address does not match
     */
    @NotNull
    private static Matcher match(@NotNull final Pattern pattern, @NotNull final String uri) {
        final Matcher matcher = pattern.matcher(uri);
        if (!matcher.matches()) {
            throw McpError.RESOURCE_NOT_FOUND.apply(uri);
        }
        return matcher;
    }
}
