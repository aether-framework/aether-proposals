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

package de.splatgames.aether.proposals.server.platform.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the outbox settings: the waits between tries, and the settings that stop the start.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MailSettingsTest {

    @Test
    @DisplayName("the waits are 10 s, 30 s, 90 s and so on, never longer than a day")
    void retryDelay() {
        final MailSettings settings = settings(Duration.ofMinutes(2), Duration.ofSeconds(30), 1, 4);

        assertThat(settings.retryDelay(1)).isEqualTo(Duration.ofSeconds(10));
        assertThat(settings.retryDelay(2)).isEqualTo(Duration.ofSeconds(30));
        assertThat(settings.retryDelay(3)).isEqualTo(Duration.ofSeconds(90));
        assertThat(settings.retryDelay(9)).isEqualTo(Duration.ofSeconds(65_610));
        assertThat(settings.retryDelay(10)).isEqualTo(Duration.ofDays(1));
        assertThat(settings.retryDelay(Integer.MAX_VALUE)).isEqualTo(Duration.ofDays(1));
        assertThatThrownBy(() -> settings.retryDelay(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a lease not longer than one try stops the start, since two senders could send one mail")
    void leaseLongerThanTry() {
        assertThatThrownBy(() -> settings(Duration.ofSeconds(30), Duration.ofSeconds(30), 1, 4))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("proposals.mail.lease");
        assertThat(settings(Duration.ofSeconds(31), Duration.ofSeconds(30), 1, 4).lease())
                .isEqualTo(Duration.ofSeconds(31));
    }

    @Test
    @DisplayName("numbers out of range and durations that are not positive stop the start")
    void ranges() {
        assertThatThrownBy(() -> settings(Duration.ofMinutes(2), Duration.ofSeconds(30), 0, 4))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("max-tries");
        assertThatThrownBy(() -> settings(Duration.ofMinutes(2), Duration.ofSeconds(30), 1, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("workers");
        assertThatThrownBy(() -> settings(Duration.ofMinutes(2), Duration.ofSeconds(30), 1, 65))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("workers");
        assertThat(settings(Duration.ofMinutes(2), Duration.ofSeconds(30), 1, 64).workers()).isEqualTo(64);
        assertThatThrownBy(() -> settings(Duration.ofMinutes(2), Duration.ZERO, 1, 4))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("try-timeout");
        assertThatThrownBy(() -> new MailSettings("", Duration.ofSeconds(15), Duration.ofMinutes(2),
                Duration.ofSeconds(30), 10, Duration.ofSeconds(10), 0, 4, Duration.ofDays(3), Duration.ofDays(30),
                Duration.ofDays(1))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("retry-growth");
    }

    /**
     * Makes settings that differ in the values that matter here.
     *
     * @param lease      the lease
     * @param tryTimeout the bound of a try
     * @param maxTries   the tries
     * @param workers    the workers
     * @return the settings
     */
    @NotNull
    private static MailSettings settings(@NotNull final Duration lease, @NotNull final Duration tryTimeout,
                                         final int maxTries, final int workers) {
        return new MailSettings("", Duration.ofSeconds(15), lease, tryTimeout, maxTries, Duration.ofSeconds(10), 3,
                workers, Duration.ofDays(3), Duration.ofDays(30), Duration.ofDays(1));
    }
}
