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


package de.splatgames.aether.proposals.server.platform.data;

import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs a read in one read-only transaction that sees a single snapshot of the database.
 *
 * <p>A read that takes several statements (a project, its template, a proposal, its trail) would otherwise see a
 * change committed between two of them, such as a new template version that renamed the proposal's state, and could
 * put together parts that never existed at the same time. Under {@code REPEATABLE READ} every statement of the
 * transaction sees the database as of its first statement; a read-only transaction in PostgreSQL never fails for
 * that.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ReadSnapshot {

    /**
     * Runs the reads.
     */
    @NotNull
    private final TransactionTemplate reads;

    /**
     * Creates the runner; Spring calls it.
     *
     * @param transactions the transaction manager
     * @throws NullPointerException if {@code transactions} is {@code null}
     */
    public ReadSnapshot(@NotNull final PlatformTransactionManager transactions) {
        this.reads = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.reads.setReadOnly(true);
        this.reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    /**
     * Runs a read in one snapshot. Inside a transaction already open, the read joins it.
     *
     * @param read the read
     * @param <T>  the type of the result
     * @return the result
     * @throws NullPointerException if {@code read} is {@code null} or returns {@code null}
     */
    @NotNull
    public <T> T read(@NotNull final Supplier<T> read) {
        Objects.requireNonNull(read, "read");
        return Objects.requireNonNull(this.reads.execute(status -> read.get()), "read result");
    }
}
