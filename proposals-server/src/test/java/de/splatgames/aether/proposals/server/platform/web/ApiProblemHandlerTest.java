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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Checks the problem documents {@link ApiProblemHandler} makes of refusals, without a server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ApiProblemHandlerTest {

    /**
     * The handler under test.
     */
    @NotNull
    private final ApiProblemHandler handler = new ApiProblemHandler();

    /**
     * The refused request.
     */
    @NotNull
    private final MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/api/v1/projects/xini");

    @Test
    @DisplayName("an untyped refusal carries its status, the status phrase, the detail and the path, and no type")
    void untyped() {
        final ResponseEntity<ProblemDetail> response = this.handler.handle(
                ApiException.notFound("No project is called xini; check the address"), this.request);

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getType()).as("absent, which RFC 9457 reads as about:blank").isNull();
        assertThat(problem.getTitle()).isEqualTo("Not Found");
        assertThat(problem.getDetail()).isEqualTo("No project is called xini; check the address");
        assertThat(problem.getInstance()).isEqualTo(URI.create("/api/v1/projects/xini"));
    }

    @Test
    @DisplayName("a typed refusal carries the URN and the title of its type, and its extension members")
    void typed() {
        final ResponseEntity<ProblemDetail> response = this.handler.handle(ApiException.conflict(
                ProblemType.VERSION_CONFLICT, "Changed in the meantime").with("current", 4), this.request);

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getType()).isEqualTo(URI.create("urn:aether-proposals:problem:version-conflict"));
        assertThat(problem.getTitle()).isEqualTo("Version conflict");
        assertThat(problem.getProperties()).containsEntry("current", 4);
    }

    @Test
    @DisplayName("a wait is sent as Retry-After in whole seconds, rounded up, and at least one")
    void retryAfter() {
        assertThat(this.handler.handle(ApiException.tooManyRequests("Slow down", Duration.ofMillis(1_001)),
                this.request).getHeaders().getFirst("Retry-After")).isEqualTo("2");
        assertThat(this.handler.handle(ApiException.tooManyRequests("Slow down", Duration.ZERO), this.request)
                .getHeaders().getFirst("Retry-After")).isEqualTo("1");
    }

    @Test
    @DisplayName("an extension member never replaces a standard member")
    void standardMembersStay() {
        assertThatThrownBy(() -> ApiException.badRequest("Wrong").with("detail", "other"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a lost race is a version conflict, a refused constraint a 409, a held lock a 429")
    void databaseFailures() {
        final ResponseEntity<ProblemDetail> race = this.handler.handleConcurrentChange(
                new OptimisticLockingFailureException("row 7"), this.request);
        final ResponseEntity<ProblemDetail> constraint = this.handler.handleConstraint(
                new DataIntegrityViolationException("duplicate key value violates unique constraint"), this.request);
        final ResponseEntity<ProblemDetail> busy = this.handler.handleBusy(
                new PessimisticLockingFailureException("lock timeout"), this.request);

        assertThat(race.getStatusCode().value()).isEqualTo(409);
        assertThat(race.getBody()).extracting(ProblemDetail::getType)
                .isEqualTo(URI.create("urn:aether-proposals:problem:version-conflict"));
        assertThat(constraint.getStatusCode().value()).isEqualTo(409);
        assertThat(constraint.getBody()).extracting(ProblemDetail::getDetail).asString()
                .doesNotContain("duplicate key");
        assertThat(busy.getStatusCode().value()).isEqualTo(429);
        assertThat(busy.getHeaders().getFirst("Retry-After")).isEqualTo("1");
    }
}
