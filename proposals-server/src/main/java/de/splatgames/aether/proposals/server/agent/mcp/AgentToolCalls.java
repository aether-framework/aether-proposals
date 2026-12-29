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

import de.splatgames.aether.proposals.server.agent.access.AgentAuthentication;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ApiProblemHandler;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.lang.reflect.InvocationTargetException;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs tool calls as the agent of the request, through the controller methods of the REST operations.
 *
 * <p>A call binds its arguments the way the REST operation binds its request, runs the operation's controller method
 * with the agent's authentication in place, so the controller sees the agent acting for its person, and answers with
 * the operation's result as JSON. A refusal becomes an error result carrying the problem document the REST operation
 * answers with, made by the same handler. A token that may only read is refused every tool that changes anything
 * before the controller runs.
 *
 * <p>Thread safety: stateless apart from thread-safe collaborators; safe for concurrent use. The authentication is
 * put in place only on the calling thread and only for the call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentToolCalls {

    /**
     * The transport context key of the HTTP request.
     */
    @NotNull
    public static final String REQUEST = "aether.proposals.request";

    /**
     * The transport context key of the agent's authentication.
     */
    @NotNull
    public static final String AUTHENTICATION = "aether.proposals.authentication";

    /**
     * Logs calls that fail unexpectedly, never with their arguments.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(AgentToolCalls.class);

    /**
     * Binds arguments and writes results like the REST API does.
     */
    @NotNull
    private final JsonMapper json;

    /**
     * Writes the problem documents of refusals.
     */
    @NotNull
    private final ApiProblemHandler problems;

    /**
     * Creates the runner.
     *
     * @param json     binds arguments and writes results like the REST API does
     * @param problems writes the problem documents of refusals
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentToolCalls(@NotNull final JsonMapper json, @NotNull final ApiProblemHandler problems) {
        this.json = Objects.requireNonNull(json, "json");
        this.problems = Objects.requireNonNull(problems, "problems");
    }

    /**
     * Returns the transport context of a request: the request and the authentication the agent filter set.
     *
     * @param request the request
     * @return the context
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    public static McpTransportContext context(@NotNull final HttpServletRequest request) {
        final Map<String, Object> values = new HashMap<>();
        values.put(REQUEST, Objects.requireNonNull(request, "request"));
        if (SecurityContextHolder.getContext().getAuthentication() instanceof final AgentAuthentication agent) {
            values.put(AUTHENTICATION, agent);
        }
        return McpTransportContext.create(values);
    }

    /**
     * Runs a tool and answers with its result.
     *
     * @param tool      the tool
     * @param context   the transport context of the request
     * @param arguments the call's arguments, or {@code null} for none
     * @return the result, an error result carrying a problem document for a refusal
     * @throws NullPointerException if {@code tool} or {@code context} is {@code null}
     */
    @NotNull
    public McpSchema.CallToolResult call(@NotNull final AgentTool tool, @NotNull final McpTransportContext context,
                                         @Nullable final Map<String, Object> arguments) {
        final Map<String, Object> given = arguments == null ? Map.of() : arguments;
        final Outcome outcome = this.run(tool, context, given);
        final Object structured = outcome.value() instanceof Map<?, ?> ? outcome.value()
                : Map.of("items", outcome.value());
        return McpSchema.CallToolResult.builder()
                .addTextContent(this.json.writeValueAsString(outcome.value()))
                .structuredContent(structured)
                .isError(outcome.error())
                .build();
    }

    /**
     * Runs a tool and returns its result as a JSON value.
     *
     * @param tool      the tool
     * @param context   the transport context of the request
     * @param arguments the call's arguments
     * @return the result, or the problem document of a refusal
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Outcome run(@NotNull final AgentTool tool, @NotNull final McpTransportContext context,
                @NotNull final Map<String, Object> arguments) {
        Objects.requireNonNull(tool, "tool");
        final HttpServletRequest request = new RestPath((HttpServletRequest) Objects.requireNonNull(
                context.get(REQUEST), "request"), tool.pathFor(arguments));
        if (!(context.get(AUTHENTICATION) instanceof final AgentAuthentication agent)) {
            return this.refusal(ApiException.unauthorized("Send a live agent token"), request);
        }
        if (tool.writes() && !agent.scope().writes()) {
            return this.refusal(ApiException.forbidden(ProblemType.AGENT_READ_ONLY, "This agent token may only "
                    + "read; the tool " + tool.entry().name() + " changes data. Its person can create a token that "
                    + "may write.").with("tool", tool.entry().name()), request);
        }
        final SecurityContext previous = SecurityContextHolder.getContext();
        final RequestAttributes previousAttributes = RequestContextHolder.getRequestAttributes();
        final SecurityContext acting = SecurityContextHolder.createEmptyContext();
        acting.setAuthentication(agent);
        SecurityContextHolder.setContext(acting);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            final Object[] values = this.bind(tool, arguments);
            return new Outcome(this.result(tool.method().invoke(tool.bean(), values)), false);
        } catch (final ApiException refused) {
            return this.refusal(refused, request);
        } catch (final InvocationTargetException failed) {
            return this.failure(tool, failed.getCause(), request);
        } catch (final IllegalAccessException unreachable) {
            throw new IllegalStateException("The controller method of " + tool.entry().name() + " is not public",
                    unreachable);
        } finally {
            SecurityContextHolder.setContext(previous);
            RequestContextHolder.setRequestAttributes(previousAttributes);
        }
    }

    /**
     * Binds a call's arguments to the controller method's parameters, as the REST operation binds its request.
     *
     * @param tool      the tool
     * @param arguments the call's arguments
     * @return the parameter values
     * @throws ApiException if an argument is unknown, missing or of the wrong type
     */
    @NotNull
    private Object[] bind(@NotNull final AgentTool tool, @NotNull final Map<String, Object> arguments) {
        for (final String name : arguments.keySet()) {
            if (tool.arguments().stream().noneMatch(argument -> argument.name().equals(name))) {
                throw ApiException.badRequest("The tool " + tool.entry().name() + " has no argument " + name)
                        .with("argument", name);
            }
        }
        final List<ToolArgument> parameters = tool.arguments();
        final Object[] values = new Object[parameters.size()];
        for (int index = 0; index < values.length; index++) {
            final ToolArgument argument = parameters.get(index);
            final Object given = arguments.get(argument.name());
            if (given == null) {
                if (argument.defaultValue() != null) {
                    values[index] = this.convert(argument, argument.defaultValue());
                } else if (argument.required()) {
                    throw missing(tool, argument);
                } else {
                    values[index] = null;
                }
            } else {
                values[index] = this.convert(argument, given);
            }
        }
        return values;
    }

    /**
     * Returns the refusal for a missing argument: for the body the one the REST operation answers an unreadable body
     * with.
     *
     * @param tool     the tool
     * @param argument the missing argument
     * @return the refusal
     */
    @NotNull
    private static ApiException missing(@NotNull final AgentTool tool, @NotNull final ToolArgument argument) {
        if (argument.source() == ToolArgument.Source.BODY) {
            return ApiException.badRequest("The request body is missing, is not valid JSON, or has a value of the "
                    + "wrong type for this endpoint").with("argument", argument.name());
        }
        return ApiException.badRequest("The tool " + tool.entry().name() + " needs the argument " + argument.name())
                .with("argument", argument.name());
    }

    /**
     * Converts an argument to the type its parameter takes.
     *
     * @param argument the argument
     * @param value    its value
     * @return the converted value
     * @throws ApiException if the value has the wrong type
     */
    @Nullable
    private Object convert(@NotNull final ToolArgument argument, @NotNull final Object value) {
        try {
            if (argument.type() == byte[].class) {
                if (!(value instanceof final String text)) {
                    throw new IllegalArgumentException("not base64 text");
                }
                return Base64.getMimeDecoder().decode(text);
            }
            final JavaType type = this.json.getTypeFactory().constructType(argument.type());
            return this.json.convertValue(value, type);
        } catch (final IllegalArgumentException | JacksonException wrong) {
            throw ApiException.badRequest(argument.source() == ToolArgument.Source.BODY ? "The request body is "
                    + "missing, is not valid JSON, or has a value of the wrong type for this endpoint"
                    : "The argument " + argument.name() + " has a value of the wrong type")
                    .with("argument", argument.name());
        }
    }

    /**
     * Turns a controller method's result into the JSON value a tool answers with.
     *
     * @param result the result
     * @return the JSON value
     */
    @NotNull
    private Object result(@Nullable final Object result) {
        if (result == null) {
            return Map.of("done", true);
        }
        if (result instanceof final ResponseEntity<?> entity) {
            if (entity.getBody() instanceof final byte[] bytes) {
                final Map<String, Object> file = new LinkedHashMap<>();
                final HttpHeaders headers = entity.getHeaders();
                file.put("contentType", headers.getContentType() == null ? "application/octet-stream"
                        : headers.getContentType().toString());
                if (headers.getContentDisposition().getFilename() != null) {
                    file.put("fileName", headers.getContentDisposition().getFilename());
                }
                final Map<String, String> extra = new LinkedHashMap<>();
                headers.forEach((name, values) -> {
                    if (name.regionMatches(true, 0, "X-", 0, 2)) {
                        extra.put(name, String.join(",", values));
                    }
                });
                if (!extra.isEmpty()) {
                    file.put("headers", extra);
                }
                file.put("content", Base64.getEncoder().encodeToString(bytes));
                return file;
            }
            return this.result(entity.getBody());
        }
        final JsonNode tree = this.json.valueToTree(result);
        return this.json.convertValue(tree, Object.class);
    }

    /**
     * Turns an exception of a controller method into a refusal, as the REST API's handler does.
     *
     * @param tool    the tool
     * @param cause   the exception
     * @param request the request
     * @return the problem document
     * @throws RuntimeException the exception, if it is no refusal the REST API answers with a problem
     */
    @NotNull
    private Outcome failure(@NotNull final AgentTool tool, @Nullable final Throwable cause,
                            @NotNull final HttpServletRequest request) {
        return switch (cause) {
            case final ApiException refused -> this.refusal(refused, request);
            case final OptimisticLockingFailureException lost ->
                    this.problem(this.problems.handleConcurrentChange(lost, request));
            case final DataIntegrityViolationException conflict ->
                    this.problem(this.problems.handleConstraint(conflict, request));
            case final PessimisticLockingFailureException busy ->
                    this.problem(this.problems.handleBusy(busy, request));
            case null, default -> {
                LOG.error("The tool {} failed", tool.entry().name(), cause);
                final ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                        "The server failed; try again later");
                problem.setTitle(HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase());
                yield this.problem(ResponseEntity.internalServerError().body(problem));
            }
        };
    }

    /**
     * Returns the problem document of a refusal.
     *
     * @param refused the refusal
     * @param request the request
     * @return the problem document
     */
    @NotNull
    private Outcome refusal(@NotNull final ApiException refused, @NotNull final HttpServletRequest request) {
        return this.problem(this.problems.handle(refused, request));
    }

    /**
     * Turns the REST API's problem response into a tool's error value.
     *
     * @param response the problem response
     * @return the error outcome
     */
    @NotNull
    private Outcome problem(@NotNull final ResponseEntity<ProblemDetail> response) {
        final ProblemDetail problem = Objects.requireNonNull(response.getBody());
        final Map<String, Object> value = new LinkedHashMap<>();
        // The REST answer leaves out what is unset, a plain refusal has no type; the tool result does the same.
        if (problem.getType() != null) {
            value.put("type", problem.getType().toString());
        }
        if (problem.getTitle() != null) {
            value.put("title", problem.getTitle());
        }
        value.put("status", problem.getStatus());
        if (problem.getDetail() != null) {
            value.put("detail", problem.getDetail());
        }
        if (problem.getInstance() != null) {
            value.put("instance", problem.getInstance().toString());
        }
        if (problem.getProperties() != null) {
            problem.getProperties().forEach((name, property) -> value.put(name,
                    this.json.convertValue(this.json.valueToTree(property), Object.class)));
        }
        final String retryAfter = response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER);
        if (retryAfter != null) {
            value.put("retryAfter", Long.parseLong(retryAfter));
        }
        return new Outcome(value, true);
    }

    /**
     * What a call answered.
     *
     * @param value the result, or the problem document of a refusal, as plain JSON values
     * @param error whether the call was refused
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull Object value, boolean error) {

        /**
         * Checks the components.
         *
         * @param value the result, or the problem document of a refusal, as plain JSON values
         * @param error whether the call was refused
         * @throws NullPointerException if {@code value} is {@code null}
         */
        Outcome {
            Objects.requireNonNull(value, "value");
        }

        /**
         * Returns the problem's status of a refused call.
         *
         * @return the status, or {@code 200} for a call that was not refused
         */
        int status() {
            return this.error && this.value instanceof final Map<?, ?> problem
                    && problem.get("status") instanceof final Integer status ? status : 200;
        }
    }

    /**
     * The request of a call, presenting the REST path the call addresses, so refusals name it as their instance.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RestPath extends HttpServletRequestWrapper {

        /**
         * The REST path.
         */
        @NotNull
        private final String path;

        /**
         * Wraps a request.
         *
         * @param request the request
         * @param path    the REST path the call addresses
         */
        RestPath(@NotNull final HttpServletRequest request, @NotNull final String path) {
            super(request);
            this.path = path;
        }

        /**
         * Returns the REST path the call addresses.
         *
         * @return the path
         */
        @NotNull
        @Override
        public String getRequestURI() {
            return this.path;
        }
    }
}
