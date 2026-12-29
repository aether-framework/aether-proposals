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
package de.splatgames.aether.proposals.server.platform.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Gives the API description at {@code /api/openapi} its identity, its ways to authenticate and one schema for every
 * refusal.
 *
 * <h2>What the description carries</h2>
 * <ul>
 *   <li>{@code info}: the title, the version of the running server (from the build) and the license.</li>
 *   <li>Three security schemes. {@value #SESSION} is the browser session cookie the sign-in sets. {@value #CSRF} is
 *       the {@code X-XSRF-TOKEN} header every changing request sends, holding the value of the {@code XSRF-TOKEN}
 *       cookie any earlier answer set. {@value #AGENT} is the bearer token of an agent; it authenticates the MCP
 *       endpoint {@code /mcp} only, so no operation of the REST API names it.</li>
 *   <li>Per operation the requirements: a changing request needs the session and the CSRF header, except the
 *       sign-in and sign-out, setup, registration and password reset, which are answered with and without a session
 *       and need only the header, and the one-click unsubscribe, which needs neither. A read needs the session if
 *       it documents a {@code 401}; otherwise it is answered with and without one, by what the asker may see.
 *       Feeds carry their key in the address and need nothing.</li>
 *   <li>The schema {@value #PROBLEM}, the RFC 9457 problem document, as the {@code application/problem+json} body of
 *       every {@code 4xx} and {@code 5xx} answer.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ApiProblemHandler
 */
@Configuration(proxyBeanMethods = false)
public class ApiDescriptionConfiguration {

    /**
     * The name of the security scheme of the browser session cookie.
     */
    @NotNull
    public static final String SESSION = "session";

    /**
     * The name of the security scheme of the CSRF header.
     */
    @NotNull
    public static final String CSRF = "csrf";

    /**
     * The name of the security scheme of an agent's bearer token.
     */
    @NotNull
    public static final String AGENT = "agentToken";

    /**
     * The name of the schema of a problem document.
     */
    @NotNull
    public static final String PROBLEM = "Problem";

    /**
     * The media type of a problem document.
     */
    @NotNull
    private static final String PROBLEM_JSON = "application/problem+json";

    /**
     * The addresses, each with everything below it, whose changing requests are answered with and without a session
     * and need only the CSRF header: the setup, the sign-in and sign-out, the registration and the password reset.
     */
    @NotNull
    @Unmodifiable
    private static final List<String> ANONYMOUS = List.of("/api/v1/setup", "/api/v1/session", "/api/v1/sign-in",
            "/api/v1/registration", "/api/v1/password-reset");

    /**
     * The address prefixes that need neither session nor CSRF header: the secret in the address is the whole proof.
     */
    @NotNull
    @Unmodifiable
    private static final List<String> OPEN = List.of("/api/v1/feeds/", "/api/v1/unsubscribe");

    /**
     * Creates the configuration; Spring instantiates it while scanning components.
     */
    public ApiDescriptionConfiguration() {
        // Spring creates the instance; the beans are built by the methods below.
    }

    /**
     * Describes the API as a whole: title, version, license and security schemes.
     *
     * @param build the build's properties, absent when the server runs from classes without them
     * @return the description springdoc completes with the operations
     */
    @Bean
    @NotNull
    public OpenAPI apiDescription(@NotNull final ObjectProvider<BuildProperties> build) {
        final BuildProperties properties = build.getIfAvailable();
        final String version = properties == null || properties.getVersion() == null ? "dev"
                : properties.getVersion();
        return new OpenAPI()
                .info(new Info()
                        .title("Aether Proposals API")
                        .version(version)
                        .description("The REST API of Aether Proposals: projects, proposals, discussions, decisions "
                                + "and notifications. A browser signs in with POST /api/v1/sign-in and is then "
                                + "known by the session cookie; every changing request also sends the value of the "
                                + "XSRF-TOKEN cookie in the X-XSRF-TOKEN header. Refusals are problem documents "
                                + "(RFC 9457) whose type names the problem and whose field, where present, names "
                                + "the value to change. Agents use the MCP endpoint /mcp with a bearer token "
                                + "instead.")
                        .license(new License().name("Apache License 2.0")
                                .url("https://www.apache.org/licenses/LICENSE-2.0")))
                .components(new Components()
                        .addSecuritySchemes(SESSION, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE).name("SESSION")
                                .description("The browser session, set by the sign-in; it ends after eight hours "
                                        + "without use."))
                        .addSecuritySchemes(CSRF, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER).name("X-XSRF-TOKEN")
                                .description("The value of the XSRF-TOKEN cookie, which any answer sets; every "
                                        + "POST, PUT, PATCH and DELETE sends it, or it is refused with 403."))
                        .addSecuritySchemes(AGENT, new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .description("An agent token, created by its person in the account settings. It "
                                        + "authenticates the MCP endpoint /mcp only; the REST API does not take it.")));
    }

    /**
     * Adds the problem schema, and the security requirements and the problem body of every operation, once springdoc
     * has read the controllers.
     *
     * @return the customizer
     */
    @Bean
    @NotNull
    public OpenApiCustomizer apiSecurityAndProblems() {
        return openApi -> {
            // Added here and not on the bean: a schema set on the bean does not survive springdoc's own building
            // of the description, a customizer runs after it.
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            openApi.getComponents().addSchemas(PROBLEM, problemSchema());
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, item) -> item.readOperationsMap()
                    .forEach((method, operation) -> describe(path, method, operation)));
        };
    }

    /**
     * Adds the requirements and the problem body to one operation.
     *
     * @param path      the operation's path
     * @param method    the operation's method
     * @param operation the operation
     */
    private static void describe(@NotNull final String path, @NotNull final PathItem.HttpMethod method,
                                 @NotNull final Operation operation) {
        operation.setSecurity(requirements(path, method, operation));
        if (operation.getResponses() == null) {
            return;
        }
        for (final Map.Entry<String, ApiResponse> response : operation.getResponses().entrySet()) {
            if (response.getKey().startsWith("4") || response.getKey().startsWith("5")) {
                Content content = response.getValue().getContent();
                if (content == null) {
                    content = new Content();
                    response.getValue().setContent(content);
                }
                content.addMediaType(PROBLEM_JSON, new MediaType().schema(new Schema<>().$ref(
                        "#/components/schemas/" + PROBLEM)));
            }
        }
    }

    /**
     * Returns what an operation needs to be let through, as alternatives.
     *
     * @param path      the operation's path
     * @param method    the operation's method
     * @param operation the operation
     * @return the requirements; empty for an operation that needs nothing
     */
    @NotNull
    private static List<SecurityRequirement> requirements(@NotNull final String path,
                                                          @NotNull final PathItem.HttpMethod method,
                                                          @NotNull final Operation operation) {
        if (OPEN.stream().anyMatch(path::startsWith)) {
            return List.of();
        }
        final boolean reads = method == PathItem.HttpMethod.GET || method == PathItem.HttpMethod.HEAD;
        if (reads) {
            final boolean signedIn = operation.getResponses() != null && operation.getResponses().containsKey("401");
            return signedIn ? List.of(new SecurityRequirement().addList(SESSION))
                    : List.of(new SecurityRequirement().addList(SESSION), new SecurityRequirement());
        }
        if (ANONYMOUS.stream().anyMatch(prefix -> path.equals(prefix) || path.startsWith(prefix + "/"))) {
            return List.of(new SecurityRequirement().addList(SESSION).addList(CSRF),
                    new SecurityRequirement().addList(CSRF));
        }
        return List.of(new SecurityRequirement().addList(SESSION).addList(CSRF));
    }

    /**
     * Describes a problem document: the members of RFC 9457 and the extension members a client reads.
     *
     * @return the schema
     */
    @NotNull
    private static Schema<Object> problemSchema() {
        final ObjectSchema schema = new ObjectSchema();
        schema.description("A refusal or failure (RFC 9457). The detail is an English sentence for people; clients "
                + "react to type, status and the extension members instead of the wording.");
        schema.addProperty("type", new StringSchema().format("uri").description("The kind of problem, "
                + "urn:aether-proposals:problem:<name>; absent for a problem the status says enough about.")
                .example("urn:aether-proposals:problem:version-conflict"));
        schema.addProperty("title", new StringSchema().description("The short summary of the kind of problem."));
        schema.addProperty("status", new IntegerSchema().description("The HTTP status.").example(409));
        schema.addProperty("detail", new StringSchema().description("What to change, in English."));
        schema.addProperty("instance", new StringSchema().format("uri-reference")
                .description("The address of the refused request."));
        schema.addProperty("field", new StringSchema().description("The input the problem is about, such as "
                + "password or steps[2].name; a form marks it without reading the detail.").example("password"));
        schema.addProperty("rule", new StringSchema().description("The rule the value broke, a stable code a client "
                + "translates, such as password-too-short. The values its sentence names, such as min or max, are "
                + "members of their own.").example("password-too-short"));
        schema.addProperty("problems", new ArraySchema().items(new StringSchema()).description("Every problem of "
                + "a refusal that found several, as English sentences."));
        schema.addProperty("rules", new ArraySchema().items(new ObjectSchema().addProperty("rule", new StringSchema()
                .description("The rule's stable code, such as name-length.")).additionalProperties(true))
                .description("The codes behind problems, in the same order, each with the values its sentence "
                        + "names, such as part, key and max."));
        schema.setAdditionalProperties(true);
        return schema;
    }
}
