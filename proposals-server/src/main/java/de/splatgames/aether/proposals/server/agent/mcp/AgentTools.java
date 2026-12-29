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

import io.modelcontextprotocol.spec.McpSchema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.HttpMethod;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/**
 * The MCP tools, each resolved against the REST operation the catalog names for it.
 *
 * <p>Every tool is described from its operation's OpenAPI annotations: the title is the operation's summary, the
 * description adds what a model should know first, the operation's description and the refusals it can answer, and the
 * input schema lists the path variables and query parameters as arguments and the request body as the argument
 * {@code body}. A catalog entry that names no REST operation, or an operation with an argument a tool cannot carry,
 * stops the server from starting.
 *
 * <p>Thread safety: immutable after construction; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentTools {

    /**
     * The tools by name, in catalog order.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, AgentTool> tools;

    /**
     * The tools in catalog order.
     */
    @NotNull
    @Unmodifiable
    private final List<AgentTool> order;

    /**
     * Resolves every catalog entry.
     *
     * @param mapping the REST operations
     * @param json    writes enum constants as their JSON values
     * @throws IllegalStateException if an entry names no REST operation or one a tool cannot carry
     * @throws NullPointerException  if an argument is {@code null}
     */
    public AgentTools(@NotNull final RequestMappingHandlerMapping mapping, @NotNull final JsonMapper json) {
        Objects.requireNonNull(mapping, "mapping");
        final ToolSchemas schemas = new ToolSchemas(Objects.requireNonNull(json, "json"));
        final Map<String, AgentTool> resolved = new LinkedHashMap<>();
        for (final AgentToolCatalog.Entry entry : AgentToolCatalog.tools()) {
            final AgentTool tool = resolve(entry, mapping.getHandlerMethods(), schemas);
            if (resolved.putIfAbsent(entry.name(), tool) != null) {
                throw new IllegalStateException("Two tools are named " + entry.name());
            }
        }
        this.tools = Map.copyOf(resolved);
        this.order = List.copyOf(resolved.values());
    }

    /**
     * Returns the tools.
     *
     * @return the tools, in catalog order
     */
    @NotNull
    @Unmodifiable
    public List<AgentTool> all() {
        return this.order;
    }

    /**
     * Returns a tool by name.
     *
     * @param name the tool's name
     * @return the tool, or empty if there is none of that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<AgentTool> find(@NotNull final String name) {
        return Optional.ofNullable(this.tools.get(Objects.requireNonNull(name, "name")));
    }

    /**
     * Resolves one catalog entry.
     *
     * @param entry    the entry
     * @param handlers the REST operations
     * @param schemas  derives argument schemas
     * @return the tool
     * @throws IllegalStateException if the entry names no single REST operation or one a tool cannot carry
     */
    @NotNull
    private static AgentTool resolve(@NotNull final AgentToolCatalog.Entry entry,
                                     @NotNull final Map<RequestMappingInfo, HandlerMethod> handlers,
                                     @NotNull final ToolSchemas schemas) {
        final List<Map.Entry<RequestMappingInfo, HandlerMethod>> matches = handlers.entrySet().stream()
                .filter(handler -> handler.getValue().getBeanType().equals(entry.controller())
                        && handler.getValue().getMethod().getName().equals(entry.method()))
                .toList();
        if (matches.size() != 1) {
            throw new IllegalStateException("The tool " + entry.name() + " must name one REST operation, but "
                    + entry.controller().getSimpleName() + "#" + entry.method() + " matches " + matches.size());
        }
        final RequestMappingInfo info = matches.getFirst().getKey();
        final HandlerMethod handler = matches.getFirst().getValue().createWithResolvedBean();
        final Method method = handler.getMethod();
        final HttpMethod httpMethod = single(entry, info.getMethodsCondition().getMethods());
        final String path = single(entry, info.getPatternValues());
        final List<ToolArgument> arguments = new ArrayList<>();
        for (final Parameter parameter : method.getParameters()) {
            arguments.add(argument(entry, parameter));
        }
        final boolean writes = AgentTool.writes(entry, httpMethod);
        final boolean destructive = writes && (entry.effect() == AgentToolCatalog.Effect.DESTRUCTIVE
                || HttpMethod.DELETE.equals(httpMethod));
        final Operation operation = method.getAnnotation(Operation.class);
        final String title = operation == null || operation.summary().isBlank() ? entry.name() : operation.summary();
        final McpSchema.Tool tool = McpSchema.Tool.builder(entry.name(), inputSchema(arguments, schemas))
                .title(title)
                .description(description(entry, method, operation, writes, destructive))
                .annotations(McpSchema.ToolAnnotations.builder()
                        .title(title)
                        .readOnlyHint(!writes)
                        .destructiveHint(destructive)
                        .idempotentHint(!writes || HttpMethod.PUT.equals(httpMethod)
                                || HttpMethod.DELETE.equals(httpMethod))
                        .openWorldHint(false)
                        .build())
                .build();
        return new AgentTool(entry, Objects.requireNonNull(handler.getBean()), method, httpMethod, path, arguments,
                tool);
    }

    /**
     * Returns the only HTTP method of an operation.
     *
     * @param entry   the entry, for the message
     * @param methods the operation's methods
     * @return the method
     * @throws IllegalStateException if the operation has not exactly one method
     */
    @NotNull
    private static HttpMethod single(@NotNull final AgentToolCatalog.Entry entry,
                                     @NotNull final Collection<RequestMethod> methods) {
        if (methods.size() != 1) {
            throw new IllegalStateException("The REST operation of the tool " + entry.name()
                    + " must have exactly one HTTP method");
        }
        return methods.iterator().next().asHttpMethod();
    }

    /**
     * Returns the only path pattern of an operation.
     *
     * @param entry    the entry, for the message
     * @param patterns the operation's patterns
     * @return the pattern
     * @throws IllegalStateException if the operation has not exactly one pattern
     */
    @NotNull
    private static String single(@NotNull final AgentToolCatalog.Entry entry,
                                 @NotNull final Set<String> patterns) {
        if (patterns.size() != 1) {
            throw new IllegalStateException("The REST operation of the tool " + entry.name()
                    + " must have exactly one path");
        }
        return patterns.iterator().next();
    }

    /**
     * Returns the argument a controller method parameter takes.
     *
     * @param entry     the entry, for the message
     * @param parameter the parameter
     * @return the argument
     * @throws IllegalStateException if the parameter is neither a path variable, a query parameter nor the body
     */
    @NotNull
    private static ToolArgument argument(@NotNull final AgentToolCatalog.Entry entry,
                                         @NotNull final Parameter parameter) {
        final io.swagger.v3.oas.annotations.Parameter documented =
                parameter.getAnnotation(io.swagger.v3.oas.annotations.Parameter.class);
        final String description = documented == null || documented.description().isBlank() ? null
                : documented.description();
        final PathVariable variable = parameter.getAnnotation(PathVariable.class);
        if (variable != null) {
            return new ToolArgument(named(entry, variable.name(), variable.value()), ToolArgument.Source.PATH,
                    parameter.getParameterizedType(), true, null, description);
        }
        final RequestParam query = parameter.getAnnotation(RequestParam.class);
        if (query != null) {
            final String defaultValue = ValueConstants.DEFAULT_NONE.equals(query.defaultValue()) ? null
                    : query.defaultValue();
            return new ToolArgument(named(entry, query.name(), query.value()), ToolArgument.Source.QUERY,
                    parameter.getParameterizedType(), query.required() && defaultValue == null, defaultValue,
                    description);
        }
        final RequestBody body = parameter.getAnnotation(RequestBody.class);
        if (body != null) {
            return new ToolArgument(ToolArgument.BODY, ToolArgument.Source.BODY, parameter.getParameterizedType(),
                    body.required(), null, description);
        }
        throw new IllegalStateException("The tool " + entry.name() + " cannot carry the parameter "
                + parameter.getName() + " of " + entry.controller().getSimpleName() + "#" + entry.method());
    }

    /**
     * Returns the explicit name of a path variable or query parameter.
     *
     * @param entry the entry, for the message
     * @param name  the annotation's name
     * @param value the annotation's value
     * @return the name
     * @throws IllegalStateException if the annotation names none
     */
    @NotNull
    private static String named(@NotNull final AgentToolCatalog.Entry entry, @NotNull final String name,
                                @NotNull final String value) {
        final String chosen = name.isEmpty() ? value : name;
        if (chosen.isEmpty()) {
            throw new IllegalStateException("A parameter of the tool " + entry.name() + " has no explicit name");
        }
        return chosen;
    }

    /**
     * Writes a tool's description for models.
     *
     * @param entry     the entry
     * @param method    the controller method
     * @param operation the operation's annotation, or {@code null}
     * @param writes      whether the tool changes anything
     * @param destructive whether a client should confirm a call with the person first
     * @return the description
     */
    @NotNull
    private static String description(@NotNull final AgentToolCatalog.Entry entry, @NotNull final Method method,
                                      @Nullable final Operation operation, final boolean writes,
                                      final boolean destructive) {
        final StringBuilder text = new StringBuilder();
        if (entry.guidance() != null) {
            text.append(entry.guidance()).append("\n\n");
        }
        if (operation != null) {
            text.append(operation.summary()).append(". ").append(operation.description());
        }
        final List<String> refusals = new ArrayList<>();
        for (final ApiResponse response : method.getAnnotationsByType(ApiResponse.class)) {
            if (response.responseCode().startsWith("4") && !"401".equals(response.responseCode())) {
                refusals.add(response.responseCode() + ": " + response.description());
            }
        }
        if (!refusals.isEmpty()) {
            text.append("\n\nRefused (the result is an error with a problem document) with ")
                    .append(String.join(" ", refusals));
        }
        if (destructive) {
            text.append("\n\nHard to take back or felt by others: confirm with the person before calling it.");
        }
        text.append(writes ? "\n\nChanges data; needs a token that may write. The change is marked as made by this "
                + "agent for its person." : "\n\nReads only.");
        return text.toString().strip();
    }

    /**
     * Returns a default value as the JSON type of its argument.
     *
     * @param type  the argument's JSON type, or {@code null}
     * @param value the default value as text
     * @return the value
     */
    @NotNull
    private static Object typedDefault(@Nullable final Object type, @NotNull final String value) {
        if ("integer".equals(type)) {
            return Long.parseLong(value);
        }
        if ("boolean".equals(type)) {
            return Boolean.parseBoolean(value);
        }
        return value;
    }

    /**
     * Writes the input schema of a tool.
     *
     * @param arguments the tool's arguments
     * @param schemas   derives argument schemas
     * @return the schema
     */
    @NotNull
    private static Map<String, Object> inputSchema(@NotNull final List<ToolArgument> arguments,
                                                   @NotNull final ToolSchemas schemas) {
        final Map<String, Object> properties = new LinkedHashMap<>();
        final List<String> required = new ArrayList<>();
        for (final ToolArgument argument : arguments) {
            final Map<String, Object> property = schemas.of(argument.type(), (Schema) null);
            if (argument.description() != null) {
                property.put("description", argument.description());
            }
            if (argument.defaultValue() != null) {
                property.put("default", typedDefault(property.get("type"), argument.defaultValue()));
            }
            properties.put(argument.name(), property);
            if (argument.required()) {
                required.add(argument.name());
            }
        }
        final Map<String, Object> schema = ToolSchemas.typed("object");
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        schema.put("additionalProperties", false);
        return schema;
    }
}
