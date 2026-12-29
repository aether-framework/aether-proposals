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

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * Builds the {@code next} link of a page of a list.
 *
 * <p>Every paged list of the API answers with the same three members: {@code items}, {@code nextCursor} and
 * {@code next}. The cursor is what a client passes as the query parameter {@value #CURSOR} to get the following page;
 * the link is the address of that page: the address of the current request with its query kept and only the cursor
 * replaced, as a path with query, without scheme and host. Both are {@code null} on the last page.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PageLinks {

    /**
     * The name of the query parameter that names where a page starts.
     */
    @NotNull
    public static final String CURSOR = "cursor";

    /**
     * Not instantiable.
     */
    private PageLinks() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the link of the page a cursor starts, for the request being served.
     *
     * <p>Call it on the thread that serves the request.
     *
     * @param cursor the cursor of the next page, or {@code null} on the last page
     * @return the path and query of the next page, such as {@code /api/v1/notifications/inbox?limit=50&cursor=abc}, or
     *         {@code null} when {@code cursor} is {@code null}
     * @throws IllegalStateException if no request is being served on this thread
     */
    @Nullable
    public static String next(@Nullable final String cursor) {
        if (cursor == null) {
            return null;
        }
        final HttpServletRequest request =
                ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        // The path and the query come as the client sent them, already encoded; only the cursor is encoded here,
        // and build() without encoding joins the parts as they are.
        return UriComponentsBuilder.newInstance()
                .path(request.getRequestURI())
                .query(request.getQueryString())
                .replaceQueryParam(CURSOR, UriUtils.encodeQueryParam(cursor, StandardCharsets.UTF_8))
                .build()
                .toUriString();
    }
}
