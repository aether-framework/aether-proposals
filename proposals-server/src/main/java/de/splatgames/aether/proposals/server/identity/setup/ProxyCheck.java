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

import de.splatgames.aether.proposals.server.platform.web.TrustedProxies;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Warns at start when the server most likely runs behind a reverse proxy that it does not believe.
 *
 * <p>A public address with {@code https} means a proxy ends TLS in front of the server in almost every installation.
 * Without trusted proxies ({@value TrustedProxies#PROPERTY}), every request then seems to come from the proxy, and all
 * people share one count in the throttles of guesses: many failures from anybody hold back everybody else's attempts
 * that already failed once, and the security log names the proxy instead of the client.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use; it keeps no state of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProxyCheck {

    /**
     * The log the warning goes to.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ProxyCheck.class);

    /**
     * Reads the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The trusted proxies.
     */
    @NotNull
    private final TrustedProxies proxies;

    /**
     * Creates the check.
     *
     * @param settings reads the public address
     * @param proxies  the trusted proxies
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProxyCheck(@NotNull final InstanceSettings settings, @NotNull final TrustedProxies proxies) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.proxies = Objects.requireNonNull(proxies, "proxies");
    }

    /**
     * Returns the warning for a public address and the trusted proxies.
     *
     * @param publicAddress the public address, if any
     * @param anyTrusted    whether any proxy is trusted
     * @return the warning, if the address uses {@code https} and no proxy is trusted
     */
    @NotNull
    public static Optional<String> warning(@NotNull final Optional<URI> publicAddress, final boolean anyTrusted) {
        if (anyTrusted || publicAddress.filter(address -> "https".equalsIgnoreCase(address.getScheme())).isEmpty()) {
            return Optional.empty();
        }
        return Optional.of("The public address " + publicAddress.get() + " uses https, so a reverse proxy most "
                + "likely stands in front of this server, but PROPOSALS_TRUSTED_PROXIES is empty. Every request then "
                + "seems to come from the proxy: the throttles of guesses count all people as one, and the security "
                + "log names the proxy. List the proxy's address in PROPOSALS_TRUSTED_PROXIES, such as "
                + "172.16.0.0/12 for a proxy in a Docker network.");
    }

    /**
     * Logs {@link #warning(Optional, boolean)} once the server is ready.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warnAtStart() {
        warning(this.settings.publicAddress(), this.proxies.any()).ifPresent(LOG::warn);
    }
}
