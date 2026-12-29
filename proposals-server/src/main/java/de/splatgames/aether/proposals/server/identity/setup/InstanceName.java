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

import de.splatgames.aether.proposals.server.platform.web.ApiException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The instance's name, such as {@code XINI Proposals}, which an administrator sets and the start page shows in place
 * of the product's name. It is kept as the instance setting {@value #SETTING}; an empty value means none is set.
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use; every read goes to the database.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class InstanceName {

    /**
     * The name of the setting.
     */
    @NotNull
    public static final String SETTING = "instance.name";

    /**
     * The longest name, in characters.
     */
    public static final int MAX_LENGTH = 80;

    /**
     * The settings.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * Creates the name.
     *
     * @param settings the settings
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public InstanceName(@NotNull final InstanceSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Returns the name.
     *
     * @return the name, or empty while none is set
     */
    @NotNull
    public Optional<String> value() {
        return this.settings.get(SETTING).filter(text -> !text.isEmpty());
    }

    /**
     * Sets or clears the name.
     *
     * @param name the name; blank clears it. Surrounding white space is removed.
     * @param by   the account that changes it
     * @return the stored name, empty if it was cleared
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws ApiException         with status 422 if the name is longer than {@value #MAX_LENGTH} characters or
     *                              contains a control character
     */
    @NotNull
    public String set(@NotNull final String name, @Nullable final UUID by) {
        final String value = normalize(name);
        this.settings.set(SETTING, value, by);
        return value;
    }

    /**
     * Checks a name and removes surrounding white space.
     *
     * @param name the name as sent
     * @return the name to store, empty for none
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws ApiException         with status 422 if the name is too long or contains a control character
     */
    @NotNull
    static String normalize(@NotNull final String name) {
        final String value = Objects.requireNonNull(name, "name").strip();
        if (value.codePointCount(0, value.length()) > MAX_LENGTH) {
            throw ApiException.invalid("instanceName", "instance-name-too-long", "The instance's name may have at most "
                    + MAX_LENGTH + " characters").with("max", MAX_LENGTH);
        }
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid("instanceName", "instance-name-control",
                    "The instance's name may not contain line breaks or other control characters");
        }
        return value;
    }
}
