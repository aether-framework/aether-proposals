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

package de.splatgames.aether.proposals.server.discussion.access;

/**
 * What a person wants to do in the discussions of a project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiscussionPermissions
 */
public enum DiscussionAction {

    /**
     * Read discussions and their posts.
     */
    READ,

    /**
     * Write: start topics, post, reply, edit one's own posts, raise and resolve one's own concerns, keep one's read
     * marker.
     */
    POST,

    /**
     * Moderate: hide posts with a reason and restore them, and resolve or reopen any topic.
     */
    MODERATE
}
