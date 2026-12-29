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


package de.splatgames.aether.proposals.server.notification.mail;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.security.SecretKeys;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The lifetime of unsubscribe links and their survival of a key rotation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnsubscribeLinksTest {

    /**
     * The key a link was made with.
     */
    @NotNull
    private static final String OLD = key(1);

    /**
     * The key that replaced it.
     */
    @NotNull
    private static final String NEW = key(2);

    /**
     * The person.
     */
    @NotNull
    private static final PersonId PERSON = new PersonId(UUID.fromString("0b8e7c1a-3f7e-4f1d-9a51-6a1c2b9d0e11"));

    @Test
    @DisplayName("a link made with a replaced key works while that key is an old key and stops once it is dropped")
    void rotation() {
        final Clock clock = at("2026-03-15T10:00:00Z");
        final String token = new UnsubscribeLinks(new SecretKeys(OLD), clock).token(PERSON);

        assertThat(new UnsubscribeLinks(new SecretKeys(NEW, OLD), clock).valid(PERSON, token))
                .as("the old key is still listed").isTrue();
        assertThat(new UnsubscribeLinks(new SecretKeys(NEW), clock).valid(PERSON, token))
                .as("the old key was dropped").isFalse();
        assertThat(new UnsubscribeLinks(new SecretKeys(NEW, OLD), clock).token(PERSON))
                .as("new links use the new key").isNotEqualTo(token);
    }

    @Test
    @DisplayName("a link is accepted in the month it was made and the eleven after, never before or later")
    void lifetime() {
        final String token = new UnsubscribeLinks(new SecretKeys(OLD), at("2026-03-01T00:00:00Z")).token(PERSON);
        assertThat(token).startsWith("202603.");

        assertThat(valid(token, "2026-03-31T23:59:59Z")).isTrue();
        assertThat(valid(token, "2027-02-28T23:59:59Z")).as("the twelfth month").isTrue();
        assertThat(valid(token, "2027-03-01T00:00:00Z")).as("the thirteenth month").isFalse();
        assertThat(valid(token, "2026-02-28T23:59:59Z")).as("a month from the future").isFalse();
    }

    @Test
    @DisplayName("the month cannot be moved without breaking the signature, and malformed tokens are refused")
    void tampering() {
        final Clock clock = at("2026-03-15T10:00:00Z");
        final UnsubscribeLinks links = new UnsubscribeLinks(new SecretKeys(OLD), clock);
        final String token = links.token(PERSON);
        final String signature = token.substring(token.indexOf('.') + 1);

        assertThat(links.valid(PERSON, "202602." + signature)).isFalse();
        assertThat(links.valid(PERSON, signature)).isFalse();
        assertThat(links.valid(PERSON, "2026-3." + signature)).isFalse();
        assertThat(links.valid(PERSON, "202603.!!")).isFalse();
        assertThat(links.valid(PERSON, null)).isFalse();
        assertThat(links.valid(new PersonId(UUID.randomUUID()), token)).as("another person").isFalse();
        assertThat(links.valid(PERSON, token)).isTrue();
    }

    /**
     * Checks a token, made with the old key, at a moment.
     *
     * @param token the token
     * @param when  the moment
     * @return whether it is accepted
     */
    private static boolean valid(@NotNull final String token, @NotNull final String when) {
        return new UnsubscribeLinks(new SecretKeys(OLD), at(when)).valid(PERSON, token);
    }

    /**
     * Returns a clock that stands at a moment.
     *
     * @param when the moment
     * @return the clock
     */
    @NotNull
    private static Clock at(@NotNull final String when) {
        return Clock.fixed(Instant.parse(when), ZoneOffset.UTC);
    }

    /**
     * Returns a key of 32 equal bytes in Base64.
     *
     * @param fill the byte
     * @return the key
     */
    @NotNull
    private static String key(final int fill) {
        final byte[] bytes = new byte[32];
        Arrays.fill(bytes, (byte) fill);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
