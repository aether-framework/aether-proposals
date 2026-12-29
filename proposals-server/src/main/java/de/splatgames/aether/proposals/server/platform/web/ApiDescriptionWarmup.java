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

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.webmvc.api.OpenApiResource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Builds the description of the API once the application is ready, in the background, so the first request for
 * {@code /api/openapi} is served from the cache instead of waiting seconds while every controller is read.
 *
 * <p>The description is the same for every reader and every language: the API is described in English only, and
 * the server serves the description of {@link #LOCALE} whatever language a request asks for. A request that comes
 * while the warm-up still runs waits for it and is then served from the cache; the description is never built twice.
 * If the warm-up fails, it is logged and the first request builds the description as it would without a warm-up.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ApiDescriptionWarmup {

    /**
     * The language the description is built in; the only one the server serves.
     */
    @NotNull
    public static final Locale LOCALE = Locale.ENGLISH;

    /**
     * The log.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ApiDescriptionWarmup.class);

    /**
     * The resources that serve the description; none if the description is switched off.
     */
    @NotNull
    private final ObjectProvider<OpenApiResource> resources;

    /**
     * Whether the warm-up was started.
     */
    @NotNull
    private final AtomicBoolean started = new AtomicBoolean();

    /**
     * Completes when the warm-up has ended, whether it built the description or failed.
     */
    @NotNull
    private final CompletableFuture<Void> ready = new CompletableFuture<>();

    /**
     * Creates the warm-up; Spring calls it.
     *
     * @param resources the resources that serve the description
     * @throws NullPointerException if {@code resources} is {@code null}
     */
    public ApiDescriptionWarmup(@NotNull final ObjectProvider<OpenApiResource> resources) {
        this.resources = Objects.requireNonNull(resources, "resources");
    }

    /**
     * Starts building the description in a background thread once the application is ready. Called once per
     * application start; a second call changes nothing.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!this.started.compareAndSet(false, true)) {
            return;
        }
        Thread.ofPlatform().daemon().name("api-description-warmup").start(this::build);
    }

    /**
     * Returns the end of the warm-up, for whoever wants the first request to be served from the cache.
     *
     * @return a future that completes normally when the warm-up has ended, also when it failed
     */
    @NotNull
    public CompletableFuture<Void> ready() {
        return this.ready;
    }

    /**
     * Builds the description of every resource that serves one, and logs how long it took.
     */
    private void build() {
        final long start = System.nanoTime();
        try {
            final List<OpenApiResource> all = this.resources.orderedStream().toList();
            for (final OpenApiResource resource : all) {
                resource.getOpenApiDocument(LOCALE);
            }
            if (!all.isEmpty()) {
                LOG.info("Built the description of the API in {} ms",
                        Duration.ofNanos(System.nanoTime() - start).toMillis());
            }
        } catch (final RuntimeException failure) {
            LOG.warn("The description of the API could not be built ahead; the first request builds it", failure);
        } finally {
            this.ready.complete(null);
        }
    }
}
