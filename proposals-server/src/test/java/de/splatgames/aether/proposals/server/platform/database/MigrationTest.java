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

package de.splatgames.aether.proposals.server.platform.database;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.proposals.server.testing.ServerTest;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks that the server brings a new, empty database up to the current schema before it starts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ServerTest
class MigrationTest {

    /**
     * The database of the started server.
     */
    @Autowired
    private JdbcClient database;

    @Test
    @DisplayName("every migration ran on the empty database, the first one being version 1")
    void migrated() {
        final List<@NotNull String> versions = this.database
                .sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank")
                .query(String.class).list();

        assertThat(versions).first().isEqualTo("1");
        assertThat(this.database.sql("SELECT count(*) FROM flyway_schema_history WHERE NOT success")
                .query(Integer.class).single()).isZero();
    }
}
