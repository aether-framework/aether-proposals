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

import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.notification.delivery.NotificationWorker;
import de.splatgames.aether.proposals.server.notification.inbox.Fold;
import de.splatgames.aether.proposals.server.notification.inbox.Inbox;
import de.splatgames.aether.proposals.server.notification.inbox.InboxReason;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Folding under concurrent events: one entry per person and discussion, every post counted exactly once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class FoldingConcurrencyTest {

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The accounts.
     */
    @Autowired
    private Accounts accounts;

    /**
     * The account rows.
     */
    @Autowired
    private AccountRows rows;

    /**
     * The database.
     */
    @Autowired
    private JdbcClient database;

    /**
     * The notification worker, drained after every change.
     */
    @Autowired
    private NotificationWorker worker;

    /**
     * The inbox.
     */
    @Autowired
    private Inbox inbox;

    @Test
    @DisplayName("eight threads folding forty posts, each twice, leave one entry that counts forty posts")
    void concurrentFolds() throws Exception {
        final NotificationRig rig = new NotificationRig(this.port, this.accounts, this.rows, this.database,
                this.worker);
        final UUID owner = rig.person();
        final String key = rig.project(owner, "public");
        final UUID project = this.database.sql("SELECT id FROM project WHERE key = ?").param(key).query(UUID.class)
                .single();
        final PersonId reader = new PersonId(UUID.randomUUID());
        final Actor actor = Actor.person(new PersonId(owner));
        final Instant at = Instant.parse("2030-01-01T00:00:00Z");
        final ExecutorService pool = Executors.newFixedThreadPool(8);
        final List<Future<?>> runs = new ArrayList<>();
        try {
            final CountDownLatch start = new CountDownLatch(1);
            for (int thread = 0; thread < 8; thread++) {
                final int offset = thread;
                runs.add(pool.submit(() -> {
                    start.await();
                    for (int index = 0; index < 10; index++) {
                        final int post = 2 + (offset * 10 + index) % 40;
                        this.inbox.fold(new Fold(reader, project, 7, null, post, true, InboxReason.ACTIVITY, actor,
                                at.plusSeconds(post), false));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> run : runs) {
                run.get();
            }
        } finally {
            pool.shutdownNow();
        }
        final List<Map<String, Object>> entries = this.database.sql("SELECT posts, first_post, last_post, updated_at "
                + "FROM notification_entry WHERE person_id = ?").param(reader.value()).query().listOfRows();
        assertThat(entries).hasSize(1);
        assertThat(entries.getFirst().get("posts")).isEqualTo(40);
        assertThat(entries.getFirst().get("first_post")).isEqualTo(2);
        assertThat(entries.getFirst().get("last_post")).isEqualTo(41);
    }
}
