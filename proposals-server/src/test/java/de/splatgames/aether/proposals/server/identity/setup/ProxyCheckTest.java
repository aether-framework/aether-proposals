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

package de.splatgames.aether.proposals.server.identity.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the start warning about a reverse proxy the server does not believe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProxyCheckTest {

    @Test
    @DisplayName("an https address without trusted proxies warns, naming the setting; anything else stays quiet")
    void warnsOnlyForHttpsWithoutProxies() {
        assertThat(ProxyCheck.warning(Optional.of(URI.create("https://proposals.example.org")), false))
                .hasValueSatisfying(warning -> assertThat(warning).contains("PROPOSALS_TRUSTED_PROXIES"));
        assertThat(ProxyCheck.warning(Optional.of(URI.create("https://proposals.example.org")), true)).isEmpty();
        assertThat(ProxyCheck.warning(Optional.of(URI.create("http://localhost:8080")), false)).isEmpty();
        assertThat(ProxyCheck.warning(Optional.empty(), false)).isEmpty();
    }
}
