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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Collects the values a request body leaves out or sends as {@code null}, and refuses the request if there are any,
 * so that a missing value is never read as empty and never surfaces as a server error:
 * <pre>{@code
 * Required.in()
 *         .value("title", body.title())
 *         .entries("sections", body.sections())
 *         .check();
 * }</pre>
 *
 * <p>Instances are not thread-safe; each request makes its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Required {

    /**
     * The description of the refusal, for the API documentation of endpoints that use this check.
     */
    @NotNull
    public static final String DESCRIPTION = "A value is left out or null (missing-value, with missing); nothing was "
            + "changed.";

    /**
     * The paths of the missing values, in the order they were checked.
     */
    @NotNull
    private final List<String> missing = new ArrayList<>();

    /**
     * Creates an empty collection; use {@link #in()}.
     */
    private Required() {
        // Nothing is missing yet.
    }

    /**
     * Starts a check.
     *
     * @return an empty collection
     */
    @NotNull
    public static Required in() {
        return new Required();
    }

    /**
     * Requires a value.
     *
     * @param path  the value's path in the body
     * @param value the value
     * @return this collection
     */
    @NotNull
    public Required value(@NotNull final String path, @Nullable final Object value) {
        if (value == null) {
            this.missing.add(Objects.requireNonNull(path, "path"));
        }
        return this;
    }

    /**
     * Requires a map and every value in it.
     *
     * @param path the map's path in the body
     * @param map  the map
     * @return this collection
     */
    @NotNull
    public Required entries(@NotNull final String path, @Nullable final Map<String, ?> map) {
        if (map == null) {
            return this.value(path, null);
        }
        map.forEach((key, value) -> {
            if (value == null) {
                this.missing.add(path + "." + key);
            }
        });
        return this;
    }

    /**
     * Requires every element of a list that may itself be absent.
     *
     * @param path     the list's path in the body
     * @param elements the list, or {@code null} if it may be left out
     * @return this collection
     */
    @NotNull
    public Required elements(@NotNull final String path, @Nullable final Collection<?> elements) {
        if (elements != null) {
            int index = 0;
            for (final Object element : elements) {
                if (element == null) {
                    this.missing.add(path + "[" + index + "]");
                }
                index++;
            }
        }
        return this;
    }

    /**
     * Refuses the request if a value is missing.
     *
     * @throws ApiException {@code 400} with {@link ProblemType#MISSING_VALUE} and the {@code missing} paths
     */
    public void check() {
        if (!this.missing.isEmpty()) {
            throw ApiException.badRequest(ProblemType.MISSING_VALUE, "The body leaves out or sends null for "
                    + String.join(", ", this.missing) + "; send every value, empty ones as empty")
                    .with("missing", List.copyOf(this.missing));
        }
    }
}
