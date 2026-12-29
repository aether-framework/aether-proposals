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

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.apache.catalina.util.NetMask;
import org.apache.catalina.valves.RemoteIpValve;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.tomcat.ConfigurableTomcatWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

/**
 * The reverse proxies whose forwarded headers the server believes.
 *
 * <p>The client's address counts for every throttle of guesses. A proxy in front of the server makes every request
 * come from the proxy's address; the proxy names the real client in {@code X-Forwarded-For}. Anybody can send that
 * header, though, so it is believed only from the proxies listed in {@value #PROPERTY} ({@code
 * PROPOSALS_TRUSTED_PROXIES}): a comma-separated list of addresses in CIDR notation, such as {@code 10.0.0.0/8,
 * 192.168.1.5/32}. Empty, the default, believes no forwarded header at all.
 *
 * <p>With trusted proxies, the server reads the client's address from {@code X-Forwarded-For} and the scheme and port
 * from {@code X-Forwarded-Proto} and {@code X-Forwarded-Port}, as Tomcat's {@link RemoteIpValve} does, and only for
 * requests whose connection comes from a listed proxy. Entries of {@code X-Forwarded-For} added by a listed proxy are
 * skipped; the first one from elsewhere is the client.
 *
 * <h2>Thread safety</h2>
 * Immutable after construction; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class TrustedProxies implements WebServerFactoryCustomizer<ConfigurableTomcatWebServerFactory> {

    /**
     * The property with the trusted proxies.
     */
    @NotNull
    public static final String PROPERTY = "proposals.trusted-proxies";

    /**
     * The trusted proxies in CIDR notation; empty for none.
     */
    @NotNull
    private final List<String> proxies;

    /**
     * The trusted proxies, parsed.
     */
    @NotNull
    private final List<NetMask> masks;

    /**
     * Reads the trusted proxies.
     *
     * @param proxies the comma-separated proxies in CIDR notation, or empty for none
     * @throws IllegalArgumentException if an entry is no address in CIDR notation; the server does not start then
     * @throws NullPointerException     if {@code proxies} is {@code null}
     */
    public TrustedProxies(@NotNull @Value("${" + PROPERTY + ":}") final String proxies) {
        this.proxies = Arrays.stream(Objects.requireNonNull(proxies, "proxies").split(",")).map(String::strip)
                .filter(entry -> !entry.isEmpty()).toList();
        final List<NetMask> parsed = new ArrayList<>();
        for (final String entry : this.proxies) {
            if (entry.indexOf('/') < 0) {
                throw new IllegalArgumentException(PROPERTY + " takes addresses in CIDR notation, such as "
                        + "10.0.0.0/8 or 192.168.1.5/32; \"" + entry + "\" has no prefix length");
            }
            try {
                parsed.add(new NetMask(entry));
            } catch (final IllegalArgumentException wrong) {
                throw new IllegalArgumentException(PROPERTY + " takes addresses in CIDR notation, such as "
                        + "10.0.0.0/8 or 192.168.1.5/32; \"" + entry + "\" is none", wrong);
            }
        }
        this.masks = List.copyOf(parsed);
    }

    /**
     * Tells whether any proxy is trusted.
     *
     * @return {@code true} if forwarded headers are believed from some address
     */
    public boolean any() {
        return !this.proxies.isEmpty();
    }

    /**
     * Tells whether forwarded headers are believed from a connection's address.
     *
     * @param address the address the connection comes from
     * @return {@code true} if it lies in a trusted proxy's range
     */
    public boolean trusts(@NotNull final String address) {
        final InetAddress parsed;
        try {
            parsed = InetAddress.ofLiteral(Objects.requireNonNull(address, "address"));
        } catch (final IllegalArgumentException notAnAddress) {
            return false;
        }
        return this.masks.stream().anyMatch(mask -> mask.matches(parsed));
    }

    /**
     * Returns the trusted proxies.
     *
     * @return the proxies in CIDR notation, in the order configured; empty for none
     */
    @NotNull
    public List<String> proxies() {
        return this.proxies;
    }

    /**
     * Adds the valve that reads forwarded headers from trusted proxies, if any proxy is trusted.
     *
     * @param factory the web server factory
     */
    @Override
    public void customize(@NotNull final ConfigurableTomcatWebServerFactory factory) {
        if (this.proxies.isEmpty()) {
            return;
        }
        final RemoteIpValve valve = new RemoteIpValve();
        valve.setRemoteIpHeader("X-Forwarded-For");
        valve.setProtocolHeader("X-Forwarded-Proto");
        valve.setPortHeader("X-Forwarded-Port");
        // Replaces Tomcat's default, which believes every private network and the loopback address.
        valve.setInternalProxies(String.join(",", this.proxies));
        factory.addEngineValves(valve);
    }
}
