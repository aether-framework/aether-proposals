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

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Refuses request bodies larger than {@value #LIMIT} bytes (2 MiB) with a {@code 413} problem document of type
 * {@link ProblemType#BODY_TOO_LARGE}.
 *
 * <p>A body that announces its length is refused before a byte of it is read. A body without a length (chunked) is
 * counted while it is read, and reading fails with {@link BodyTooLargeException} at the first byte past the limit,
 * which {@link ApiProblemHandler} turns into the same problem document. Either way no more than the limit is held in
 * memory. The largest valid draft (every section at its most characters) is far below what a project needs in one
 * request, so the limit only stops misuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class BodyLimitFilter extends OncePerRequestFilter {

    /**
     * The most bytes a request body may have: 2 MiB.
     */
    public static final long LIMIT = 2L * 1024 * 1024;

    /**
     * Writes the problem document of a refusal before any controller runs.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Creates the filter; Spring calls it.
     */
    public BodyLimitFilter() {
        // Nothing to set up: the limit is fixed.
    }

    /**
     * Refuses a body that announces more than the limit, and counts every other one while it is read.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the chain
     * @throws ServletException if a later filter or the servlet fails
     * @throws IOException      if reading or writing fails
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        if (request.getContentLengthLong() > LIMIT) {
            refuse(request, response);
            return;
        }
        chain.doFilter(new Limited(request), response);
    }

    /**
     * Returns the detail sentence of a refusal.
     *
     * @return the sentence
     */
    @NotNull
    static String detail() {
        return "The request body is larger than " + LIMIT + " bytes (2 MiB); send less at once";
    }

    /**
     * Answers a body that is too large.
     *
     * @param request  the request
     * @param response the response
     * @throws IOException if writing fails
     */
    private static void refuse(@NotNull final HttpServletRequest request,
                               @NotNull final HttpServletResponse response) throws IOException {
        final Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", ProblemType.BODY_TOO_LARGE.uri().toString());
        problem.put("title", ProblemType.BODY_TOO_LARGE.title());
        problem.put("status", HttpStatus.CONTENT_TOO_LARGE.value());
        problem.put("detail", detail());
        problem.put("instance", request.getRequestURI());
        problem.put("limit", LIMIT);
        response.setStatus(HttpStatus.CONTENT_TOO_LARGE.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Connection", "close");
        response.getOutputStream().write(JSON.writeValueAsBytes(problem));
    }

    /**
     * A request whose body is counted while it is read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Limited extends HttpServletRequestWrapper {

        /**
         * The counted body, once asked for.
         */
        @Nullable
        private Counted body;

        /**
         * Wraps a request.
         *
         * @param request the request
         */
        Limited(@NotNull final HttpServletRequest request) {
            super(request);
        }

        /**
         * Returns the counted body.
         *
         * @return the body
         * @throws IOException if the body cannot be opened
         */
        @NotNull
        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (this.body == null) {
                this.body = new Counted(super.getInputStream());
            }
            return this.body;
        }

        /**
         * Returns the counted body as text in the request's encoding, UTF-8 if it names none.
         *
         * @return the reader
         * @throws IOException if the body cannot be opened
         */
        @NotNull
        @Override
        public BufferedReader getReader() throws IOException {
            final String encoding = this.getCharacterEncoding();
            final Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(this.getInputStream(), charset));
        }
    }

    /**
     * A body stream that fails past the limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counted extends ServletInputStream {

        /**
         * The body.
         */
        @NotNull
        private final ServletInputStream delegate;

        /**
         * The bytes read so far.
         */
        private long read;

        /**
         * Wraps a body.
         *
         * @param delegate the body
         */
        Counted(@NotNull final ServletInputStream delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        /**
         * Reads one byte.
         *
         * @return the byte, or {@code -1} at the end
         * @throws IOException if reading fails or the body grows past the limit
         */
        @Override
        public int read() throws IOException {
            final int value = this.delegate.read();
            if (value >= 0) {
                this.count(1);
            }
            return value;
        }

        /**
         * Reads bytes into an array.
         *
         * @param buffer the array
         * @param offset where to start in it
         * @param length the most bytes to read
         * @return the bytes read, or {@code -1} at the end
         * @throws IOException if reading fails or the body grows past the limit
         */
        @Override
        public int read(@NotNull final byte[] buffer, final int offset, final int length) throws IOException {
            final int count = this.delegate.read(buffer, offset, length);
            if (count > 0) {
                this.count(count);
            }
            return count;
        }

        /**
         * Adds bytes to the count.
         *
         * @param bytes the bytes just read
         * @throws BodyTooLargeException if the count passes the limit
         */
        private void count(final int bytes) throws BodyTooLargeException {
            this.read += bytes;
            if (this.read > LIMIT) {
                throw new BodyTooLargeException(LIMIT);
            }
        }

        /**
         * Tells whether the body is read to its end.
         *
         * @return whether it is
         */
        @Override
        public boolean isFinished() {
            return this.delegate.isFinished();
        }

        /**
         * Tells whether a byte can be read without blocking.
         *
         * @return whether it can
         */
        @Override
        public boolean isReady() {
            return this.delegate.isReady();
        }

        /**
         * Sets the listener of non-blocking reads.
         *
         * @param listener the listener
         */
        @Override
        public void setReadListener(@NotNull final ReadListener listener) {
            this.delegate.setReadListener(listener);
        }
    }
}
