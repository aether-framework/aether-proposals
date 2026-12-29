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
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that a mail is refused where it is built when one of its parts is wrong.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MailTest {

    @Test
    @DisplayName("a mail keeps its parts, the domain in lower case, and its description names no recipient or value")
    void parts() {
        final Mail mail = Mail.builder("  Ada@Example.ORG ", "identity.address-confirmation").language("de")
                .value("name", "Ada").values(Map.of("link", "https://x.example/")).category(MailCategory.NOTIFICATION)
                .lifetime(Duration.ofHours(2)).thread("proposal-1").listId("project.xini").build();

        assertThat(mail.recipient()).isEqualTo("Ada@example.org");
        assertThat(mail.template()).isEqualTo("identity.address-confirmation");
        assertThat(mail.language()).isEqualTo("de");
        assertThat(mail.values()).containsExactly(Map.entry("link", "https://x.example/"), Map.entry("name", "Ada"));
        assertThat(mail.category()).isEqualTo(MailCategory.NOTIFICATION);
        assertThat(mail.lifetime()).isEqualTo(Duration.ofHours(2));
        assertThat(mail.thread()).isEqualTo("proposal-1");
        assertThat(mail.listId()).isEqualTo("project.xini");
        assertThat(mail.toString()).isEqualTo("Mail[identity.address-confirmation, NOTIFICATION, de, 2 values]");
        assertThatThrownBy(() -> mail.values().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("defaults: transactional, English, the configured lifetime, no thread or list")
    void defaults() {
        final Mail mail = Mail.builder("ada@example.org", "sample").build();

        assertThat(mail.category()).isEqualTo(MailCategory.TRANSACTIONAL);
        assertThat(mail.language()).isNull();
        assertThat(mail.lifetime()).isNull();
        assertThat(mail.thread()).isNull();
        assertThat(mail.listId()).isNull();
        assertThat(mail.values()).isEmpty();
    }

    @Test
    @DisplayName("a recipient that is no plain address, or two of them, is refused")
    void recipients() {
        for (final String bad : new String[] {"", "ada", "ada@", "@example.org", "ada@localhost",
            "ada@example.org, eve@example.org", "Ada <ada@example.org>", "ada@example.org\r\nBcc: eve@example.org",
            "\"a b\"@example.org", "ada@[127.0.0.1]", "ada@1.2.3.4"}) {
            assertThatThrownBy(() -> Mail.builder(bad, "sample")).as(bad)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> Mail.builder(null, "sample")).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("template and value names follow their patterns")
    void names() {
        for (final String bad : new String[] {"", "Sample", "sample_1", "-sample", "a..b", "a.b.c.d.e", "a/b"}) {
            assertThatThrownBy(() -> Mail.builder("ada@example.org", bad)).as(bad)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        final Mail.Builder builder = Mail.builder("ada@example.org", "sample");
        for (final String bad : new String[] {"", "Name", "first-name", "1name", "a".repeat(65)}) {
            assertThatThrownBy(() -> builder.value(bad, "x")).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(builder.value("a".repeat(64), "x").build().values()).hasSize(1);
        assertThatThrownBy(() -> builder.value("name", null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a value of 8000 characters is taken and one more refused; 64 values are taken and one more refused")
    void limits() {
        final Mail.Builder builder = Mail.builder("ada@example.org", "sample");
        builder.value("long", "x".repeat(Mail.LONGEST_VALUE));
        assertThatThrownBy(() -> builder.value("longer", "x".repeat(Mail.LONGEST_VALUE + 1)))
                .isInstanceOf(IllegalArgumentException.class);

        final Map<String, String> many = new HashMap<>();
        for (int index = 1; index < Mail.MOST_VALUES; index++) {
            many.put("v" + index, "x");
        }
        builder.values(many);
        assertThat(builder.build().values()).hasSize(Mail.MOST_VALUES);
        builder.value("long", "replaced");
        assertThatThrownBy(() -> builder.value("oneMore", "x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("lifetime between one minute and 30 days, thread and list ids safe for a header")
    void lifetimeAndIds() {
        final Mail.Builder builder = Mail.builder("ada@example.org", "sample");
        builder.lifetime(Duration.ofMinutes(1)).lifetime(Duration.ofDays(30));
        assertThatThrownBy(() -> builder.lifetime(Duration.ofSeconds(59))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.lifetime(Duration.ofDays(30).plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        for (final String bad : new String[] {"", "a b", "a>b", "a@b", "-a", "a\r\nb", "x".repeat(201)}) {
            assertThatThrownBy(() -> builder.thread(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> builder.listId(bad)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(builder.thread("x".repeat(200)).build().thread()).hasSize(200);
        assertThatThrownBy(() -> builder.language("x".repeat(36))).isInstanceOf(IllegalArgumentException.class);
    }
}
