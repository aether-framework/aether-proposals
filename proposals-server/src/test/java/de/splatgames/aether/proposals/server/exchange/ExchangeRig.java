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


package de.splatgames.aether.proposals.server.exchange;

import de.splatgames.aether.proposals.server.exchange.archive.ArchiveEntry;
import de.splatgames.aether.proposals.server.exchange.archive.ArchiveLimits;
import de.splatgames.aether.proposals.server.exchange.archive.ArchiveReader;
import de.splatgames.aether.proposals.server.exchange.archive.ArchiveWriter;
import de.splatgames.aether.proposals.server.exchange.store.ExchangeRepository;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.data.ReadSnapshot;
import de.splatgames.aether.proposals.server.project.NewProject;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.access.ProposalPermissions;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.proposal.ProposalRig;
import de.splatgames.aether.proposals.server.proposal.workflow.StateRenames;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import de.splatgames.aether.proposals.server.testing.AllowAllPermissions;
import de.splatgames.aether.proposals.server.testing.TestClock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Builds the exchange service by hand over the test database, with a fresh XINI project whose exchange format is
 * the XINI one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExchangeRig {

    /**
     * The clock of the services.
     */
    @NotNull
    public final TestClock clock;

    /**
     * The proposal services.
     */
    @NotNull
    public final ProposalRig rig;

    /**
     * The service under test.
     */
    @NotNull
    public final ExchangeService exchange;

    /**
     * The exchange tables.
     */
    @NotNull
    public final ExchangeRepository store;

    /**
     * The fresh project.
     */
    @NotNull
    public final Project project;

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Builds the services and creates the project.
     *
     * @param database     the test database
     * @param transactions its transactions
     * @param snapshot     its read snapshots
     * @param owner        the project's owner
     * @param permissions  the permissions the services ask
     */
    public ExchangeRig(@NotNull final JdbcClient database,
                       @NotNull final TransactionTemplate transactions,
                       @NotNull final ReadSnapshot snapshot,
                       @NotNull final Actor owner,
                       @NotNull final ProposalPermissions permissions) {
        this.database = Objects.requireNonNull(database, "database");
        this.clock = new TestClock(Instant.parse("2026-12-26T09:00:00Z"));
        this.rig = new ProposalRig(database, transactions, this.clock, permissions);
        this.store = new ExchangeRepository(database);
        final ProposalLookup lookup = new ProposalLookup(this.rig.projects, this.rig.projectRows,
                this.rig.proposalRows, new TemplateStore(database));
        this.exchange = new ExchangeService(this.rig.projects, this.rig.projectRows, lookup, this.rig.proposalRows,
                this.rig.revisionRows, this.rig.trailRows, this.rig.positionRows, this.store, transactions, snapshot,
                new StateRenames(this.rig.proposalRows, this.rig.trailRows, () -> this.rig.stateListeners),
                this.clock);
        this.project = this.rig.projects.create(owner, new NewProject(ProposalRig.uniqueKey("xchg"), "XINI",
                Visibility.PUBLIC, "XIP", 4, Set.of(), XiniExchange.template()));
        this.exchange.saveFormat(owner, this.project.key(), XiniExchange.format());
    }

    /**
     * Builds the services with every action allowed.
     *
     * @param database     the test database
     * @param transactions its transactions
     * @param snapshot     its read snapshots
     * @param owner        the project's owner
     */
    public ExchangeRig(@NotNull final JdbcClient database,
                       @NotNull final TransactionTemplate transactions,
                       @NotNull final ReadSnapshot snapshot,
                       @NotNull final Actor owner) {
        this(database, transactions, snapshot, owner, new AllowAllPermissions());
    }

    /**
     * Zips files.
     *
     * @param files the bytes by name
     * @return the archive
     */
    @NotNull
    public static byte[] zip(@NotNull final Map<String, byte[]> files) {
        final List<ArchiveEntry> entries = new ArrayList<>();
        files.forEach((name, bytes) -> entries.add(new ArchiveEntry(name, bytes)));
        return ArchiveWriter.write(entries);
    }

    /**
     * Unzips an archive.
     *
     * @param archive the archive
     * @return the bytes by name, sorted by name
     */
    @NotNull
    public static Map<String, byte[]> unzip(@NotNull final byte[] archive) {
        final Map<String, byte[]> files = new TreeMap<>();
        ArchiveReader.read(archive, ArchiveLimits.IMPORT).forEach(entry -> files.put(entry.name(), entry.bytes()));
        return files;
    }

    /**
     * Counts what the project holds, to show that a refused or idempotent import wrote nothing.
     *
     * @return proposals, versions, trail entries, sync points, kept files, the sum of draft save counts, the next
     *         number, the newest sync time, the newest kept-file time and the known file texts, in this order
     */
    @NotNull
    public List<Long> footprint() {
        final UUID id = this.project.id();
        return List.of(this.count("SELECT count(*) FROM proposal WHERE project_id = ?", id),
                this.count("SELECT count(*) FROM revision r JOIN proposal p ON p.id = r.proposal_id "
                        + "WHERE p.project_id = ?", id),
                this.count("SELECT count(*) FROM trail_entry t JOIN proposal p ON p.id = t.proposal_id "
                        + "WHERE p.project_id = ?", id),
                this.count("SELECT count(*) FROM exchange_sync s JOIN proposal p ON p.id = s.proposal_id "
                        + "WHERE p.project_id = ?", id),
                this.count("SELECT count(*) FROM exchange_file WHERE project_id = ?", id),
                this.count("SELECT coalesce(sum(draft_version), 0) FROM proposal WHERE project_id = ?", id),
                this.count("SELECT next_number FROM project WHERE id = ?", id),
                this.count("SELECT coalesce(extract(epoch FROM max(s.synced_at))::bigint, 0) FROM exchange_sync s "
                        + "JOIN proposal p ON p.id = s.proposal_id WHERE p.project_id = ?", id),
                this.count("SELECT coalesce(extract(epoch FROM max(updated_at))::bigint, 0) FROM exchange_file "
                        + "WHERE project_id = ?", id),
                this.count("SELECT count(*) FROM exchange_base b JOIN proposal p ON p.id = b.proposal_id "
                        + "WHERE p.project_id = ?", id));
    }

    /**
     * Runs a count query.
     *
     * @param sql the query with one parameter
     * @param id  the parameter
     * @return the count
     */
    private long count(@NotNull final String sql, @NotNull final UUID id) {
        return this.database.sql(sql).param(id).query(Long.class).single();
    }
}
