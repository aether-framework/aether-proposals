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

package de.splatgames.aether.proposals.server.project.home;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the rule behind the suggestion: only an instance with exactly one project suggests it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DefaultProjectTest {

    @Test
    @DisplayName("no project and two projects suggest nothing; exactly one suggests that one")
    void sole() {
        assertThat(DefaultProject.soleOf(List.of())).isEmpty();
        assertThat(DefaultProject.soleOf(List.of("xini"))).contains("xini");
        assertThat(DefaultProject.soleOf(List.of("xini", "zeta"))).isEmpty();
    }

    @Test
    @DisplayName("a null list is refused")
    void nullList() {
        assertThatNullPointerException().isThrownBy(() -> DefaultProject.soleOf(null)).withMessage("found");
    }
}
