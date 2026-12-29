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


package de.splatgames.aether.proposals.server.testing;

import de.splatgames.aether.proposals.server.platform.web.ApiDescriptionWarmup;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;

/**
 * Waits for the description of the API to be built, so a test's request for {@code /api/openapi} is served from the
 * cache and its client's time limit measures the serving, never the building on a busy machine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ApiDescriptions {

    /**
     * How long the build may take before it counts as hung. It takes seconds on an idle machine; the bound is far
     * above what any slow runner needs, so it only ends a build that will never finish.
     */
    @NotNull
    public static final Duration HANG = Duration.ofMinutes(3);

    /**
     * Not instantiated.
     */
    private ApiDescriptions() {
    }

    /**
     * Waits until the warm-up has built the description of the API, or failed.
     *
     * @param warmup the server's warm-up
     * @throws AssertionError if the warm-up does not end within {@link #HANG} or the wait is interrupted
     */
    public static void awaitBuilt(@NotNull final ApiDescriptionWarmup warmup) {
        try {
            warmup.ready().get(HANG.toSeconds(), TimeUnit.SECONDS);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while the description of the API was built", interrupted);
        } catch (final ExecutionException | TimeoutException failure) {
            throw new AssertionError("the description of the API was not built within " + HANG, failure);
        }
    }
}
