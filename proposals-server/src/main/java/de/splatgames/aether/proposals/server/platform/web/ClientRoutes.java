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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Serves the browser application's files from {@code spring.web.resources.static-locations} and answers its routes
 * with its page, through {@link ClientRouteResolver}.
 *
 * <p>It registers the handler for {@code /**} before Spring Boot's own, which then adds none: the files are served
 * from the same locations as before, only routes of the application now find its page.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ClientRoutes implements WebMvcConfigurer {

    /**
     * The settings of the static files.
     */
    @NotNull
    private final WebProperties web;

    /**
     * Creates the configuration.
     *
     * @param web the settings of the static files
     * @throws NullPointerException if {@code web} is {@code null}
     */
    public ClientRoutes(@NotNull final WebProperties web) {
        this.web = Objects.requireNonNull(web, "web");
    }

    /**
     * Registers the application's files and routes.
     *
     * @param registry where handlers of files are registered
     */
    @Override
    public void addResourceHandlers(@NotNull final ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
                .addResourceLocations(this.web.getResources().getStaticLocations())
                .resourceChain(true)
                .addResolver(new ClientRouteResolver());
    }
}
