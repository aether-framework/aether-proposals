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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Checks that {@link ServerFailureHandler} answers unknown failures with a problem document without internals, and
 * hands back the exceptions other handlers know.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ServerFailureHandlerTest {

    @Test
    @DisplayName("an unexpected failure is a 500 problem document that hides the exception's message")
    void unexpected() throws Exception {
        final ResponseEntity<ProblemDetail> response = new ServerFailureHandler().handle(
                new IllegalStateException("SELECT secret FROM accounts"),
                new MockHttpServletRequest("GET", "/api/v1/projects/xini"));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("Internal Server Error");
        assertThat(problem.getDetail()).isEqualTo("The server failed; try again later");
        assertThat(problem.getInstance()).isEqualTo(URI.create("/api/v1/projects/xini"));
        assertThat(problem.toString()).doesNotContain("secret");
    }

    @Test
    @DisplayName("exceptions with their own status and refusals of Spring Security are handed back unchanged")
    void handsBack() {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/projects/xini");
        final ResponseStatusException status = new ResponseStatusException(HttpStatus.NOT_FOUND);
        final AccessDeniedException denied = new AccessDeniedException("denied");

        assertThatThrownBy(() -> new ServerFailureHandler().handle(status, request)).isSameAs(status);
        assertThatThrownBy(() -> new ServerFailureHandler().handle(denied, request)).isSameAs(denied);
    }
}
