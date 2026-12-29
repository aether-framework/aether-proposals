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

package de.splatgames.aether.proposals.server.project.settings;

import de.splatgames.aether.proposals.server.project.Visibility;
import org.jetbrains.annotations.Nullable;

/**
 * A change of the settings readers see; every value left {@code null} stays as it is.
 *
 * @param name         the new name, or {@code null}
 * @param description  the new description, an empty text to remove it, or {@code null} to keep it
 * @param visibility   the new visibility, or {@code null}
 * @param numberPrefix the new number prefix, or {@code null}
 * @param numberWidth  the new number width, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SettingsChange(@Nullable String name,
                             @Nullable String description,
                             @Nullable Visibility visibility,
                             @Nullable String numberPrefix,
                             @Nullable Integer numberWidth) {
}
