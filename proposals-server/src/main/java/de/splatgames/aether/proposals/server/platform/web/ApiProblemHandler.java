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

import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Turns {@link ApiException}s into RFC 9457 problem documents.
 *
 * <p>A response has the exception's status, the status phrase as {@code title}, the exception's message as
 * {@code detail} and the request's path as {@code instance}, with the media type {@code application/problem+json}.
 * A typed exception adds its {@linkplain ProblemType#uri() type} and uses the type's
 * {@linkplain ProblemType#title() title} instead of the status phrase:
 * <pre>{@code
 * {"type":"urn:aether-proposals:problem:version-conflict","title":"Version conflict","status":409,
 *  "detail":"The proposal was changed in the meantime (version 4, expected 3); reload it and try again",
 *  "instance":"/api/v1/projects/xini/proposals/12"}
 * }</pre>
 * A body that cannot be read is a {@code 400} problem document too, without the parser's internal message; where one
 * field holds a value of the wrong type or form, the document names it in the extension member {@code field}. Errors
 * Spring itself raises, such as an unknown address or a wrong method, are problem documents through
 * {@code spring.mvc.problemdetails.enabled}. This handler runs before Spring's own, so that the exceptions it names
 * get the answers described here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiProblemHandler {

    /**
     * Creates the handler; Spring instantiates it while scanning components.
     */
    public ApiProblemHandler() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Answers a refused request.
     *
     * @param exception the refusal
     * @param request   the refused request
     * @return the problem document with the exception's status
     */
    @NotNull
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handle(@NotNull final ApiException exception,
                                                @NotNull final HttpServletRequest request) {
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        problem.setInstance(URI.create(request.getRequestURI()));
        final ProblemType type = exception.type();
        if (type == null) {
            problem.setTitle(exception.status().getReasonPhrase());
        } else {
            problem.setType(type.uri());
            problem.setTitle(type.title());
        }
        exception.properties().forEach(problem::setProperty);
        final Duration retryAfter = exception.retryAfter();
        if (retryAfter != null) {
            final long seconds = Math.max(1, retryAfter.plusMillis(999).toSeconds());
            return ResponseEntity.status(exception.status()).header(HttpHeaders.RETRY_AFTER, Long.toString(seconds))
                    .body(problem);
        }
        return ResponseEntity.status(exception.status()).body(problem);
    }

    /**
     * Answers a change that lost a race against a concurrent change of the same resource.
     *
     * @param exception the failed optimistic lock
     * @param request   the refused request
     * @return a {@code 409 Conflict} problem document that asks the client to reload
     */
    @NotNull
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleConcurrentChange(
            @NotNull final OptimisticLockingFailureException exception,
            @NotNull final HttpServletRequest request) {
        return this.handle(ApiException.conflict(ProblemType.VERSION_CONFLICT, "The resource was changed by someone "
                + "else at the same time; reload it and try again"), request);
    }

    /**
     * Answers a request whose body could not be read.
     *
     * @param exception the failure of reading the body
     * @param request   the refused request
     * @return a {@code 413} problem document of type {@link ProblemType#BODY_TOO_LARGE} if the body grew past
     *         {@link BodyLimitFilter#LIMIT} while it was read, a {@code 400} problem document otherwise
     */
    @NotNull
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadable(@NotNull final HttpMessageNotReadableException exception,
                                                         @NotNull final HttpServletRequest request) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof BodyTooLargeException) {
                return this.handle(ApiException.tooLarge(ProblemType.BODY_TOO_LARGE, BodyLimitFilter.detail())
                        .with("limit", BodyLimitFilter.LIMIT), request);
            }
        }
        final ProblemDetail problem = fieldProblem(exception).orElseGet(() -> ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "The request body is missing, is not valid JSON, or has a value of the wrong "
                        + "type for this endpoint"));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setTitle(HttpStatus.BAD_REQUEST.getReasonPhrase());
        return ResponseEntity.badRequest().body(problem);
    }

    /**
     * Describes a body that is valid JSON but holds a value of the wrong type or form in one field.
     *
     * <p>The problem document names the field in the extension member {@code field}, as a path such as
     * {@code scope} or {@code steps[2].name}, so that a client can mark it. For a field that takes one of a few
     * words, the detail lists them and the extension member {@code allowed} carries them:
     * <pre>{@code
     * {"status":400,"detail":"The field scope does not take the value \"WRITE\"; it takes one of: read, write",
     *  "field":"scope","allowed":["read","write"]}
     * }</pre>
     *
     * @param exception the failure of reading the body
     * @return the problem document, or empty if the failure names no field, such as a body that is not JSON
     */
    @NotNull
    private static Optional<ProblemDetail> fieldProblem(@NotNull final HttpMessageNotReadableException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof final MismatchedInputException mismatch && !mismatch.getPath().isEmpty()) {
                final String field = path(mismatch.getPath());
                final List<String> allowed = allowed(mismatch.getTargetType());
                final StringBuilder detail = new StringBuilder("The field ").append(field);
                if (mismatch instanceof final InvalidFormatException format && format.getValue() != null) {
                    detail.append(" does not take the value \"").append(format.getValue()).append('"');
                } else {
                    detail.append(" has a value of the wrong type");
                }
                if (!allowed.isEmpty()) {
                    detail.append("; it takes one of: ").append(String.join(", ", allowed));
                }
                final ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                        detail.toString());
                problem.setProperty("field", field);
                if (!allowed.isEmpty()) {
                    problem.setProperty("allowed", allowed);
                }
                return Optional.of(problem);
            }
        }
        return Optional.empty();
    }

    /**
     * Writes the path to a field the way a client names it: properties joined by dots, list positions in brackets.
     *
     * @param path the path from the body's root
     * @return the path, such as {@code steps[2].name}
     */
    @NotNull
    private static String path(@NotNull final List<JacksonException.Reference> path) {
        final StringBuilder text = new StringBuilder();
        for (final JacksonException.Reference step : path) {
            if (step.getPropertyName() != null) {
                if (!text.isEmpty()) {
                    text.append('.');
                }
                text.append(step.getPropertyName());
            } else if (step.getIndex() >= 0) {
                text.append('[').append(step.getIndex()).append(']');
            }
        }
        return text.toString();
    }

    /**
     * Lists the words a field of an enum type takes, as they are written in JSON.
     *
     * <p>A constant is written as the result of its type's {@link JsonValue} method where the type has one, as its
     * name otherwise.
     *
     * @param type the field's type, or {@code null} if unknown
     * @return the words, or an empty list if the type is no enum
     */
    @NotNull
    @Unmodifiable
    private static List<String> allowed(@Nullable final Class<?> type) {
        if (type == null || !type.isEnum()) {
            return List.of();
        }
        final Method value = Arrays.stream(type.getMethods())
                .filter(method -> method.isAnnotationPresent(JsonValue.class) && method.getParameterCount() == 0)
                .findFirst().orElse(null);
        final List<String> words = new ArrayList<>();
        for (final Object constant : type.getEnumConstants()) {
            try {
                words.add(value == null ? ((Enum<?>) constant).name() : String.valueOf(value.invoke(constant)));
            } catch (final ReflectiveOperationException unreadable) {
                return List.of();
            }
        }
        return List.copyOf(words);
    }

    /**
     * Answers a change that a database constraint refused, such as a name another request took at the same time.
     *
     * @param exception the refused change
     * @param request   the refused request
     * @return a {@code 409 Conflict} problem document without database details
     */
    @NotNull
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraint(@NotNull final DataIntegrityViolationException exception,
                                                          @NotNull final HttpServletRequest request) {
        return this.handle(ApiException.conflict("The change conflicts with another change made at the same time; "
                + "reload and try again"), request);
    }

    /**
     * Answers a request that waited too long for a row another request holds locked: the request changed nothing and
     * may be sent again in a moment.
     *
     * @param exception the lock that could not be taken
     * @param request   the refused request
     * @return a {@code 429 Too Many Requests} problem document with a one-second {@code Retry-After}
     */
    @NotNull
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleBusy(@NotNull final PessimisticLockingFailureException exception,
                                                    @NotNull final HttpServletRequest request) {
        return this.handle(ApiException.tooManyRequests("Another request is busy with the same thing; try again in "
                + "a moment", Duration.ofSeconds(1)), request);
    }
}
