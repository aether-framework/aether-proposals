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
import java.net.URI;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Answers a failure no other handler knows with the same problem document the agent endpoint sends for it, so that
 * every answer of the API is {@code application/problem+json}:
 * <pre>{@code
 * {"title":"Internal Server Error","status":500,"detail":"The server failed; try again later",
 *  "instance":"/api/v1/projects/xini"}
 * }</pre>
 *
 * <p>The failure itself, with its stack trace, goes to the log only; the document never contains internals. The
 * handler runs after {@link ApiProblemHandler} and after Spring's own problem handling, so the exceptions those
 * answer keep their status. Exceptions that carry their own status ({@link ErrorResponse} or
 * {@link ResponseStatus}) and the refusals of Spring Security are handed back unchanged to the handlers that know
 * them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ApiProblemHandler
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class ServerFailureHandler {

    /**
     * Where failures are logged.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ServerFailureHandler.class);

    /**
     * Creates the handler; Spring instantiates it while scanning components.
     */
    public ServerFailureHandler() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Answers a failure with a {@code 500} problem document and logs it.
     *
     * @param exception the failure
     * @param request   the failed request
     * @return the problem document
     * @throws Exception the failure itself if it carries its own status or is a refusal of Spring Security, so that
     *                   the handler that knows it answers
     */
    @NotNull
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handle(@NotNull final Exception exception,
                                                @NotNull final HttpServletRequest request) throws Exception {
        if (exception instanceof ErrorResponse || exception instanceof AccessDeniedException
                || exception instanceof AuthenticationException
                || AnnotatedElementUtils.hasAnnotation(exception.getClass(), ResponseStatus.class)) {
            throw exception;
        }
        LOG.error("{} {} failed", request.getMethod(), request.getRequestURI(), exception);
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "The server failed; try again later");
        problem.setTitle(HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase());
        problem.setInstance(URI.create(request.getRequestURI()));
        return ResponseEntity.internalServerError().body(problem);
    }
}
