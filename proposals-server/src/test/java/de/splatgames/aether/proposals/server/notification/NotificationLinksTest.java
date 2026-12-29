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

package de.splatgames.aether.proposals.server.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link NotificationLinks}: the paths must be the ones the browser application routes, or a notification
 * opens a page that does not exist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NotificationLinksTest {

    /**
     * A post in a proposal's discussion opens the proposal's page at the post.
     */
    @Test
    @DisplayName("a post of a proposal links to the proposal page of the application, at the post")
    void proposalPost() {
        assertThat(NotificationLinks.post("xini", 12, 4, 17)).isEqualTo("/p/xini/4#post-17");
        assertThat(NotificationLinks.proposal("xini", 4)).isEqualTo("/p/xini/4");
        assertThat(NotificationLinks.item("xini", 12, 4)).isEqualTo("/p/xini/4");
    }

    /**
     * A project and a general topic have pages below the project's path.
     */
    @Test
    @DisplayName("a project and a general topic link below the project's path")
    void projectAndTopic() {
        assertThat(NotificationLinks.project("xini")).isEqualTo("/p/xini");
        assertThat(NotificationLinks.post("xini", 3, null, 1)).isEqualTo("/p/xini/discussions/3#post-1");
    }

    /**
     * An absolute link joins the base without a doubled slash.
     */
    @Test
    @DisplayName("an absolute link joins the instance's address and the path with one slash")
    void absolute() {
        assertThat(NotificationLinks.absolute(URI.create("https://proposals.example/"), "/p/xini"))
                .isEqualTo("https://proposals.example/p/xini");
        assertThat(NotificationLinks.absolute(URI.create("https://proposals.example"), "/p/xini"))
                .isEqualTo("https://proposals.example/p/xini");
    }
}
