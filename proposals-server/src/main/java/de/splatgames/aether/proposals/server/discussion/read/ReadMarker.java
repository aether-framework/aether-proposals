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

package de.splatgames.aether.proposals.server.discussion.read;

import org.jetbrains.annotations.Nullable;

/**
 * What one person has read of one discussion.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param lastReadSeq    the number of the last post the person read; 0 if they read none
 * @param unreadCount    how many visible posts by others came after it
 * @param firstUnreadSeq the number of the first of those, {@code null} if there is none
 * @param lastSeq        the number of the newest post of the discussion; 0 if it has none
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ReadMarker(int lastReadSeq, int unreadCount, @Nullable Integer firstUnreadSeq, int lastSeq) {
}
