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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks how typed addresses are read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MailAddressTest {

    @Test
    @DisplayName("the domain is written alike, the local part is kept, and the key ignores case")
    void normalized() {
        assertThat(MailAddress.normalized(" Ada.Lovelace+tag@Example.ORG\t")).contains("Ada.Lovelace+tag@example.org");
        assertThat(MailAddress.normalized("ada@bücher.example")).contains("ada@xn--bcher-kva.example");
        assertThat(MailAddress.key("Ada@example.org")).isEqualTo("ada@example.org");
    }

    @Test
    @DisplayName("anything but one plain address is refused, at the length limits too")
    void refused() {
        for (final String bad : new String[] {"", "ada", "a@b", "ada@example", "ada@example.123", "a b@example.org",
            "ada@exa mple.org", "ada@ex\u200bample.org", "ada@exam\nple.org", "ada\r@example.org",
            "ada@@example.org"}) {
            assertThat(MailAddress.normalized(bad)).as(bad).isEmpty();
        }
        assertThat(MailAddress.normalized("a".repeat(64) + "@example.org")).isPresent();
        assertThat(MailAddress.normalized("a".repeat(65) + "@example.org")).isEmpty();
        final String domain = "d".repeat(63) + "." + "e".repeat(63) + "." + "f".repeat(63) + "." + "g".repeat(55)
                + ".org";
        assertThat(MailAddress.normalized("ab@" + domain)).as("254 characters").isPresent();
        assertThat(MailAddress.normalized("abc@" + domain)).as("255 characters").isEmpty();
    }
}
