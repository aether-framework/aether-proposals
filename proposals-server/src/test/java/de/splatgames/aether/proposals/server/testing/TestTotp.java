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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.identity.secondfactor.Totp;
import de.splatgames.aether.proposals.server.testing.ApiClient.Answer;
import java.time.Clock;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * Turns on authenticator apps for tests and computes their codes.
 *
 * <p>Thread safety: stateless.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestTotp {

    /**
     * Not to be instantiated.
     */
    private TestTotp() {
    }

    /**
     * Turns the app on for a signed-in browser.
     *
     * @param browser the signed-in browser
     * @param clock   the server's clock
     * @return the secret in Base32
     */
    @NotNull
    public static String enable(@NotNull final ApiClient browser, @NotNull final Clock clock) {
        final Answer started = browser.post("/api/v1/account/second-factors/totp", null);
        assertThat(started.status()).as(started.body()).isEqualTo(200);
        final String secret = started.tree().get("secret").stringValue();
        final Answer enabled = browser.put("/api/v1/account/second-factors/totp", Map.of("code", code(secret, clock)));
        assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
        return secret;
    }

    /**
     * Returns the code an app shows now, on the server's clock.
     *
     * @param secret the secret in Base32
     * @param clock  the server's clock
     * @return the code
     */
    @NotNull
    public static String code(@NotNull final String secret, @NotNull final Clock clock) {
        return Totp.code(Totp.fromBase32(secret), Totp.step(clock.instant()));
    }
}
