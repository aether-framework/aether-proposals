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

import java.util.concurrent.atomic.AtomicReference;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.RemoteIpValve;
import org.apache.catalina.valves.ValveBase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;

/**
 * Checks that forwarded headers are believed only from the proxies an operator lists, never by default.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TrustedProxiesTest {

    @Test
    @DisplayName("without trusted proxies no forwarded header is believed: the server adds no valve")
    void noneByDefault() {
        final TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory();
        final TrustedProxies none = new TrustedProxies(" ");

        none.customize(factory);

        assertThat(none.any()).isFalse();
        assertThat(factory.getEngineValves()).isEmpty();
        assertThat(none.trusts("127.0.0.1")).isFalse();
    }

    @Test
    @DisplayName("from a trusted proxy the forwarded client counts; from anywhere else the header is ignored")
    void onlyFromTrustedProxies() throws Exception {
        final TrustedProxies proxies = new TrustedProxies("10.0.0.0/8, 192.168.1.5/32");
        final TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory();
        proxies.customize(factory);
        assertThat(factory.getEngineValves()).singleElement().isInstanceOf(RemoteIpValve.class);
        final RemoteIpValve valve = (RemoteIpValve) factory.getEngineValves().iterator().next();

        assertThat(clientSeen(valve, "10.1.2.3", "203.0.113.9")).isEqualTo("203.0.113.9");
        assertThat(clientSeen(valve, "192.168.1.5", "203.0.113.9")).isEqualTo("203.0.113.9");
        assertThat(clientSeen(valve, "192.168.1.6", "203.0.113.9")).as("a private address that is not listed")
                .isEqualTo("192.168.1.6");
        assertThat(clientSeen(valve, "127.0.0.1", "203.0.113.9")).as("loopback, trusted by Tomcat's default")
                .isEqualTo("127.0.0.1");
        assertThat(clientSeen(valve, "198.51.100.4", "203.0.113.9")).isEqualTo("198.51.100.4");
        assertThat(proxies.trusts("10.200.0.1")).isTrue();
        assertThat(proxies.trusts("192.168.1.6")).isFalse();
    }

    @Test
    @DisplayName("an entry that is no address in CIDR notation stops the start with a sentence that says why")
    void refusesWrongEntries() {
        assertThatThrownBy(() -> new TrustedProxies("10.0.0.1")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CIDR");
        assertThatThrownBy(() -> new TrustedProxies("10.0.0.0/8,proxy.example.org/32"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("proxy.example.org/32");
    }

    /**
     * Sends a request with {@code X-Forwarded-For} through the valve and returns the client address the server sees.
     *
     * @param valve     the valve
     * @param remote    the address the connection comes from
     * @param forwarded the value of {@code X-Forwarded-For}
     * @return the client address seen behind the valve
     * @throws Exception if the valve fails
     */
    @Nullable
    private static String clientSeen(@NotNull final RemoteIpValve valve,
                                     @NotNull final String remote,
                                     @NotNull final String forwarded) throws Exception {
        final org.apache.coyote.Request coyote = new org.apache.coyote.Request();
        final org.apache.coyote.Response coyoteResponse = new org.apache.coyote.Response();
        coyote.setResponse(coyoteResponse);
        final Request request = new Request(new Connector(), coyote);
        final Response response = new Response(coyoteResponse);
        response.setRequest(request);
        request.setRemoteAddr(remote);
        request.setRemoteHost(remote);
        request.getCoyoteRequest().getMimeHeaders().addValue("X-Forwarded-For").setString(forwarded);
        final AtomicReference<String> seen = new AtomicReference<>();
        valve.setNext(new Recorder(seen));
        valve.invoke(request, response);
        return seen.get();
    }

    /**
     * The valve after the one under test: records the client address it sees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Recorder extends ValveBase {

        /**
         * Where the address goes.
         */
        @NotNull
        private final AtomicReference<String> seen;

        /**
         * Creates the recorder.
         *
         * @param seen where the address goes
         */
        private Recorder(@NotNull final AtomicReference<String> seen) {
            this.seen = seen;
        }

        /**
         * Records the client address.
         *
         * @param request  the request
         * @param response the response
         */
        @Override
        public void invoke(@NotNull final Request request, @NotNull final Response response) {
            this.seen.set(request.getRemoteAddr());
        }
    }
}
