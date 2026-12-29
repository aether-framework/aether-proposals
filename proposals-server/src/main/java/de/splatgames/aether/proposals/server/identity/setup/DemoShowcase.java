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

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Whether the start page and the sign-in offer the demo proposal, a sample with an invented discussion that runs in
 * the browser. A fresh instance does not: for a team with its own projects the sample is about another product, so an
 * administrator turns it on, for example on an instance that shows people what the tool does. It is kept as the
 * instance setting {@value #SETTING}; only {@code "true"} turns it on.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use; every read goes to the database.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DemoShowcase {

    /**
     * The instance setting that holds the choice.
     */
    @NotNull
    public static final String SETTING = "instance.show-demo";

    /**
     * Reads and stores the setting.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Creates the component.
     *
     * @param settings reads and stores the setting
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public DemoShowcase(@NotNull final InstanceSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Tells whether the demo proposal is offered.
     *
     * @return {@code true} only after an administrator turned it on
     */
    public boolean shown() {
        return this.settings.get(SETTING).map("true"::equals).orElse(false);
    }

    /**
     * Turns the offer of the demo proposal on or off.
     *
     * @param shown whether to offer it
     * @param by    the administrator, or {@code null} for the system
     */
    public void set(final boolean shown, @Nullable final UUID by) {
        this.settings.set(SETTING, Boolean.toString(shown), by);
    }
}
