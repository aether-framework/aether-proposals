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
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.HttpMethod;
import org.springframework.web.util.UriUtils;

/**
 * A tool resolved against its REST operation: the controller and method it runs, its arguments and how a client sees
 * it.
 *
 * @param entry      the catalog entry
 * @param bean       the controller
 * @param method     the controller method
 * @param httpMethod the REST operation's method
 * @param path       the REST operation's path pattern
 * @param arguments  the arguments, in the order the method takes them
 * @param tool       the tool as a client sees it
 * @author Erik Pförtner
 * @since 0.1.0
 */
record AgentTool(@NotNull AgentToolCatalog.Entry entry, @NotNull Object bean, @NotNull Method method,
                 @NotNull HttpMethod httpMethod, @NotNull String path,
                 @NotNull @Unmodifiable List<ToolArgument> arguments, @NotNull McpSchema.Tool tool) {

    /**
     * A variable of a path pattern.
     */
    @NotNull
    private static final Pattern VARIABLE = Pattern.compile("\\{([^}/:]+)(?::[^}]*)?}");

    /**
     * Checks the components.
     *
     * @param entry      the catalog entry
     * @param bean       the controller
     * @param method     the controller method
     * @param httpMethod the REST operation's method
     * @param path       the REST operation's path pattern
     * @param arguments  the arguments, in the order the method takes them
     * @param tool       the tool as a client sees it
     * @throws NullPointerException if a component is {@code null}
     */
    AgentTool {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(bean, "bean");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(httpMethod, "httpMethod");
        Objects.requireNonNull(path, "path");
        arguments = List.copyOf(arguments);
        Objects.requireNonNull(tool, "tool");
    }

    /**
     * Tells whether the tool changes anything, and so needs a token that may write.
     *
     * @return whether it changes data, by {@link #writes(AgentToolCatalog.Entry, HttpMethod)}
     */
    boolean writes() {
        return writes(this.entry, this.httpMethod);
    }

    /**
     * Tells whether a tool changes anything: its REST operation is neither a {@code GET} nor a {@code HEAD}, and its
     * catalog entry does not say it only computes an answer.
     *
     * @param entry      the catalog entry
     * @param httpMethod the REST operation's method
     * @return whether the tool needs a token that may write
     */
    static boolean writes(@NotNull final AgentToolCatalog.Entry entry, @NotNull final HttpMethod httpMethod) {
        return entry.effect() != AgentToolCatalog.Effect.READS
                && !HttpMethod.GET.equals(httpMethod) && !HttpMethod.HEAD.equals(httpMethod);
    }

    /**
     * Returns the REST path a call addresses, for the problem documents of refusals.
     *
     * @param arguments the call's arguments
     * @return the path, with the variables the call names filled in and the others left as encoded placeholders
     */
    @NotNull
    String pathFor(@NotNull final Map<String, Object> arguments) {
        final Matcher matcher = VARIABLE.matcher(this.path);
        final StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            final Object value = arguments.get(matcher.group(1));
            // A variable the call leaves out stays as its encoded placeholder, so the path is still a valid URI.
            matcher.appendReplacement(result, Matcher.quoteReplacement(UriUtils.encodePathSegment(
                    value == null ? matcher.group() : String.valueOf(value), StandardCharsets.UTF_8)));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
