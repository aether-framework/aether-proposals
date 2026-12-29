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

package de.splatgames.aether.proposals.server.publicpage;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests which addresses the server draws as public pages: exactly the routes of the browser application that show a
 * project, a proposal, its history, the topics and a topic, read as the application reads them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PublicRouteTest {

    @Test
    @DisplayName("the five page addresses are read with their key and number, a trailing slash ignored")
    void pages() {
        assertThat(PublicRoute.parse("/p/xini")).contains(new PublicRoute.ProjectPage("xini"));
        assertThat(PublicRoute.parse("/p/xini/")).contains(new PublicRoute.ProjectPage("xini"));
        assertThat(PublicRoute.parse("/p/xini/4")).contains(new PublicRoute.ProposalPage("xini", 4));
        assertThat(PublicRoute.parse("/p/xini/XIP-0004")).contains(new PublicRoute.ProposalPage("xini", 4));
        assertThat(PublicRoute.parse("/p/xini/0007")).contains(new PublicRoute.ProposalPage("xini", 7));
        assertThat(PublicRoute.parse("/p/xini/4/history")).contains(new PublicRoute.HistoryPage("xini", 4));
        assertThat(PublicRoute.parse("/p/xini/discussions")).contains(new PublicRoute.TopicsPage("xini"));
        assertThat(PublicRoute.parse("/p/xini/discussions/12")).contains(new PublicRoute.TopicPage("xini", 12));
        assertThat(PublicRoute.parse("/p/x%69ni/4")).as("a segment is decoded")
                .contains(new PublicRoute.ProposalPage("xini", 4));
    }

    @Test
    @DisplayName("the application's other routes and anything malformed are no public page")
    void notPages() {
        for (final String path : new String[] {"/", "/p", "/p/", "/p//4", "/p/xini/new", "/p/xini/settings",
                "/p/xini/settings/states", "/p/xini/4/edit", "/p/xini/discussions/new", "/p/xini/0",
                "/p/xini/-4", "/p/xini/4/5", "/p/xini/discussions/0", "/p/xini/discussions/012",
                "/p/xini/discussions/1234567890", "/p/xini/1234567890", "/p/x%zzni", "/p/xini/4/history/x",
                "/projects", "/api/v1/projects/xini", "/sign-in", "/p/xini/4.js"}) {
            assertThat(PublicRoute.parse(path)).as(path).isEmpty();
        }
    }

    @Test
    @DisplayName("each page names its own address, the one a link preview and the canonical link carry")
    void paths() {
        assertThat(new PublicRoute.ProjectPage("xini").path()).isEqualTo("/p/xini");
        assertThat(new PublicRoute.ProposalPage("xini", 4).path()).isEqualTo("/p/xini/4");
        assertThat(new PublicRoute.HistoryPage("xini", 4).path()).isEqualTo("/p/xini/4/history");
        assertThat(new PublicRoute.TopicsPage("xini").path()).isEqualTo("/p/xini/discussions");
        assertThat(new PublicRoute.TopicPage("xini", 12).path()).isEqualTo("/p/xini/discussions/12");
        assertThat(new PublicRoute.ProjectPage("a b/<c>").path()).as("a key is encoded")
                .isEqualTo("/p/a%20b%2F%3Cc%3E");
    }
}
