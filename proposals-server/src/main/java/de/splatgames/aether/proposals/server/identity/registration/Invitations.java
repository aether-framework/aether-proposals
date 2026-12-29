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

package de.splatgames.aether.proposals.server.identity.registration;

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.account.AccountRules;
import de.splatgames.aether.proposals.server.identity.account.Accounts;
import de.splatgames.aether.proposals.server.identity.account.InstanceRole;
import de.splatgames.aether.proposals.server.identity.account.NewAccount;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEventKind;
import de.splatgames.aether.proposals.server.identity.securitylog.SecurityEvents;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.MemberRole;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.settings.ProjectSettingsService;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invitations: an administrator invites an address, and the person who opens the link creates an account with it.
 *
 * <h2>Flow</h2>
 * <ol>
 *   <li>{@link #invite} stores the invitation with the hash of a secret token and mails the link
 *       {@code <public address>/accept-invitation#<token>}, if the instance can send mail. The link is also answered
 *       to the administrator, who can pass it on another way.</li>
 *   <li>{@link #look} tells the page which address the link invites, who sent it and into which project.</li>
 *   <li>{@link #accept} creates the account with the invited address, which counts as confirmed: the link reached
 *       it, or the administrator vouched for it by passing the link on. In the same transaction the account takes
 *       every open invitation to the address and joins each project they name, with its role.</li>
 * </ol>
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>An invitation creates at most one account; its token works once and only until it expires
 *       ({@link #LIFETIME}).</li>
 *   <li>A newer invitation for the same address and the same project (or for no project) withdraws the older one;
 *       invitations to different projects stay open side by side.</li>
 *   <li>The account and its memberships are stored together or not at all. A withdrawn, used or expired
 *       invitation adds no membership; a deleted project is skipped.</li>
 *   <li>Invitations work in every registration mode, both when sent and when accepted: the mode only governs
 *       who may register without one, and an administrator's invitation is the way in, also while registration is
 *       {@link RegistrationMode#CLOSED}.</li>
 *   <li>A refused acceptance, for example with a taken username, leaves the invitation open.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class Invitations {

    /**
     * How long an invitation link works.
     */
    @NotNull
    public static final Duration LIFETIME = Duration.ofDays(7);

    /**
     * The path of the page that opens an invitation link, below the public address; the token follows after
     * {@code #}.
     */
    @NotNull
    public static final String ACCEPT_PATH = "/accept-invitation";

    /**
     * The query of the open invitations, with who sent them and the project they name; the current time is its
     * parameter.
     */
    @NotNull
    private static final String OPEN = "SELECT i.id, i.email, a.username, a.display_name, i.created_at, i.expires_at, "
            + "p.key, p.name, i.project_role FROM invitation i LEFT JOIN account a ON a.id = i.created_by "
            + "LEFT JOIN project p ON p.id = i.project_id WHERE i.used_at IS NULL AND i.withdrawn_at IS NULL "
            + "AND i.expires_at > ?";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * The accounts, read.
     */
    @NotNull
    private final AccountRows rows;

    /**
     * Creates the accounts.
     */
    @NotNull
    private final Accounts accounts;

    /**
     * Knows the public address.
     */
    @NotNull
    private final InstanceSettings settings;

    /**
     * The mode and the mailer.
     */
    @NotNull
    private final RegistrationSettings registration;

    /**
     * The security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * Adds the people who accept to the projects their invitations name.
     */
    @NotNull
    private final ProjectSettingsService projects;

    /**
     * Creates the service.
     *
     * @param jdbc         the database
     * @param rows         the accounts, read
     * @param accounts     creates the accounts
     * @param settings     knows the public address
     * @param registration the mode and the mailer
     * @param events       the security log
     * @param clock        the clock
     * @param projects     adds the people who accept to the projects their invitations name
     * @throws NullPointerException if an argument is {@code null}
     */
    public Invitations(@NotNull final JdbcClient jdbc,
                       @NotNull final AccountRows rows,
                       @NotNull final Accounts accounts,
                       @NotNull final InstanceSettings settings,
                       @NotNull final RegistrationSettings registration,
                       @NotNull final SecurityEvents events,
                       @NotNull final Clock clock,
                       @NotNull final ProjectSettingsService projects) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.registration = Objects.requireNonNull(registration, "registration");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.projects = Objects.requireNonNull(projects, "projects");
    }

    /**
     * Invites an address.
     *
     * @param actor    the administrator
     * @param email    the address
     * @param language the language of the mail
     * @return the invitation and its link
     * @throws ApiException with status 409 and {@link ProblemType#EMAIL_TAKEN} if an account has the address, 409 with
     *                      {@link ProblemType#PUBLIC_ADDRESS_MISSING} without a public address, 422 for an invalid
     *                      address
     */
    @NotNull
    @Transactional
    public Sent invite(@NotNull final Account actor, @Nullable final String email, @NotNull final Locale language) {
        return this.invite(actor, email, language, null);
    }

    /**
     * Invites an address into a project, or only to the instance: accepting creates the account and, for a project,
     * makes it a member there with the role. Withdraws an open invitation for the same address and the same project
     * (or for no project, when {@code target} is {@code null}).
     *
     * @param actor    who sends it; the caller has checked that they may
     * @param email    the address
     * @param language the language of the mail
     * @param target   the project and the role, or {@code null} for an invitation that only creates the account
     * @return the invitation and its link
     * @throws ApiException with status 409 and {@link ProblemType#EMAIL_TAKEN} if an account has the address, 409 with
     *                      {@link ProblemType#PUBLIC_ADDRESS_MISSING} without a public address, 422 for an invalid
     *                      address
     */
    @NotNull
    @Transactional
    public Sent invite(@NotNull final Account actor,
                       @Nullable final String email,
                       @NotNull final Locale language,
                       @Nullable final Target target) {
        final URI base = this.settings.requirePublicAddress("Invitation links");
        final String address = AccountRules.requireEmail(email);
        this.jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param("registration:" + address)
                .query((row, number) -> Boolean.TRUE).single();
        if (this.rows.findByEmail(address).isPresent()) {
            throw ApiException.conflict(ProblemType.EMAIL_TAKEN, "An account has the address " + address
                    + " already");
        }
        final Instant now = this.clock.instant();
        final UUID project = target == null ? null : target.project().id();
        this.jdbc.sql("UPDATE invitation SET withdrawn_at = ? WHERE email = ? AND used_at IS NULL AND withdrawn_at "
                        + "IS NULL AND project_id IS NOT DISTINCT FROM ?").param(Timestamp.from(now)).param(address)
                .param(new SqlParameterValue(Types.OTHER, project)).update();
        final UUID id = UUID.randomUUID();
        final String token = LinkTokens.newToken();
        final Instant expires = now.plus(LIFETIME);
        this.jdbc.sql("INSERT INTO invitation (id, email, token_hash, created_by, created_at, expires_at, project_id, "
                        + "project_role) VALUES (?, ?, ?, ?, ?, ?, ?, ?)").param(id).param(address)
                .param(LinkTokens.hash(token)).param(actor.id()).param(Timestamp.from(now))
                .param(Timestamp.from(expires)).param(new SqlParameterValue(Types.OTHER, project))
                .param(new SqlParameterValue(Types.VARCHAR,
                        target == null ? null : target.role().code())).update();
        final URI link = URI.create(base + ACCEPT_PATH + "#" + token);
        final boolean mailed = this.registration.mailer().map(mailer -> {
            mailer.send(new ConfirmationMail(ConfirmationMail.Kind.INVITATION, address, link, expires, language));
            return Boolean.TRUE;
        }).orElse(Boolean.FALSE);
        this.events.event(SecurityEventKind.INVITATION_CREATED).actor(actor).detail("email", address)
                .detail("mailed", mailed).detail("project", target == null ? "" : target.project().key()).record();
        return new Sent(new Invitation(id, address, actor.username(), actor.displayName(), now, expires,
                target == null ? null : new InvitedProject(target.project().key(), target.project().name(),
                        target.role())), link, mailed);
    }

    /**
     * Returns the open invitations, newest first.
     *
     * @return the invitations neither used, withdrawn nor expired
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<Invitation> open() {
        return this.jdbc.sql(OPEN + " ORDER BY i.created_at DESC, i.id").param(Timestamp.from(this.clock.instant()))
                .query(Invitations::invitation).list();
    }

    /**
     * Returns the open invitations into one project, newest first.
     *
     * @param project the project's id
     * @return the invitations into it neither used, withdrawn nor expired
     * @throws NullPointerException if {@code project} is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<Invitation> open(@NotNull final UUID project) {
        return this.jdbc.sql(OPEN + " AND i.project_id = ? ORDER BY i.created_at DESC, i.id")
                .param(Timestamp.from(this.clock.instant())).param(Objects.requireNonNull(project, "project"))
                .query(Invitations::invitation).list();
    }

    /**
     * Withdraws an open invitation, so its link stops working.
     *
     * @param actor the administrator
     * @param id    the invitation
     * @throws ApiException with status 404 if no open invitation has the id
     */
    @Transactional
    public void withdraw(@NotNull final Account actor, @NotNull final UUID id) {
        this.withdraw(actor, id, null);
    }

    /**
     * Withdraws an open invitation, so its link stops working; with a project, only an invitation into it.
     *
     * @param actor   who withdraws it; the caller has checked that they may
     * @param id      the invitation
     * @param project the project the invitation must name, or {@code null} for any invitation
     * @throws ApiException with status 404 if no open invitation (into the project) has the id
     */
    @Transactional
    public void withdraw(@NotNull final Account actor, @NotNull final UUID id, @Nullable final UUID project) {
        final Optional<String> email = this.jdbc.sql("UPDATE invitation SET withdrawn_at = ? WHERE id = ? AND "
                        + "used_at IS NULL AND withdrawn_at IS NULL AND (CAST(? AS uuid) IS NULL OR project_id = ?) "
                        + "RETURNING email")
                .param(Timestamp.from(this.clock.instant())).param(id)
                .param(new SqlParameterValue(Types.OTHER, project)).param(new SqlParameterValue(Types.OTHER, project))
                .query(String.class).optional();
        if (email.isEmpty()) {
            throw ApiException.notFound("No open invitation has the id " + id);
        }
        this.events.event(SecurityEventKind.INVITATION_WITHDRAWN).actor(actor).detail("email", email.get())
                .record();
    }

    /**
     * Returns what an invitation link invites, without using it.
     *
     * @param token the token of the link
     * @return the invited address and the end of the link
     * @throws ApiException as {@link #accept} does for a link that does not work
     */
    @NotNull
    @Transactional(readOnly = true)
    public Invited look(@Nullable final String token) {
        final Stored stored = this.usable(token, false);
        return this.jdbc.sql("SELECT a.display_name, p.key, p.name, i.project_role FROM invitation i "
                        + "LEFT JOIN account a ON a.id = i.created_by "
                        + "LEFT JOIN project p ON p.id = i.project_id AND p.deleted_at IS NULL WHERE i.id = ?")
                .param(stored.id())
                .query((row, number) -> new Invited(stored.email(), stored.expiresAt(),
                        row.getString("display_name"), project(row)))
                .single();
    }

    /**
     * Checks an invitation link before an acceptance through a sign-in provider, without using it.
     *
     * @param token the token from the link
     * @return the invitation's id, which the provider flow carries instead of the token
     * @throws ApiException with status 404 and {@link ProblemType#LINK_UNKNOWN}, 410 with
     *                      {@link ProblemType#LINK_USED} or {@link ProblemType#LINK_EXPIRED} for an invitation that
     *                      does not work
     */
    @NotNull
    @Transactional(readOnly = true)
    public UUID check(@Nullable final String token) {
        return this.usable(token, false).id();
    }

    /**
     * Takes an invitation for an account created another way, such as through a sign-in provider: locks it and checks
     * it still works. The caller creates the account and then calls {@link #markUsed}, all in one transaction.
     *
     * @param id the invitation's id from {@link #check}
     * @return the invited address
     * @throws ApiException with status 404 and {@link ProblemType#LINK_UNKNOWN} if it is gone, 410 with
     *                      {@link ProblemType#LINK_USED} or {@link ProblemType#LINK_EXPIRED} if it was used, withdrawn
     *                      or has expired meanwhile
     */
    @NotNull
    @Transactional(propagation = Propagation.MANDATORY)
    public String claim(@NotNull final UUID id) {
        final Stored stored = this.working(this.jdbc.sql("SELECT id, email, expires_at, used_at IS NOT NULL AS used, "
                        + "withdrawn_at IS NOT NULL AS withdrawn FROM invitation WHERE id = ? FOR UPDATE")
                .param(id).query(Invitations::stored).optional());
        return stored.email();
    }

    /**
     * Returns the page a person lands on after accepting the invitation: the project it brought them into, or the
     * start page for an invitation that only created the account or whose project was deleted.
     *
     * @param id the invitation's id
     * @return the path of the page, starting with a slash
     */
    @NotNull
    public String landing(@NotNull final UUID id) {
        return this.jdbc.sql("SELECT p.key FROM invitation i JOIN project p ON p.id = i.project_id "
                        + "AND p.deleted_at IS NULL WHERE i.id = ?")
                .param(id).query(String.class).optional()
                .map(key -> "/p/" + URLEncoder.encode(key, StandardCharsets.UTF_8)).orElse("/");
    }

    /**
     * Marks a claimed invitation used by its new account.
     *
     * @param id      the invitation's id
     * @param account the new account
     * @throws IllegalStateException if the invitation was not claimed in this transaction and is used meanwhile
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markUsed(@NotNull final UUID id, @NotNull final Account account) {
        this.use(id, account);
    }

    /**
     * Accepts an invitation: creates the account with the invited address.
     *
     * @param token       the token of the link
     * @param username    the username
     * @param displayName the display name, or {@code null} for the username
     * @param password    the password
     * @return the new account
     * @throws ApiException with status 404 and {@link ProblemType#LINK_UNKNOWN} or 410 with
     *                      {@link ProblemType#LINK_USED} or {@link ProblemType#LINK_EXPIRED} for a link that does not
     *                      work, 409 if the username or the address has an account, 422 if a value breaks a rule
     */
    @NotNull
    @Transactional
    public Account accept(@Nullable final String token,
                          @Nullable final String username,
                          @Nullable final String displayName,
                          @Nullable final String password) {
        final Stored stored = this.usable(token, true);
        final String name = AccountRules.requireUsername(username);
        final Account account = this.accounts.create(new NewAccount(name,
                displayName == null || displayName.isBlank() ? name : displayName, stored.email(),
                AccountRules.requirePassword(password, name), null, InstanceRole.MEMBER, "invitation"));
        this.use(stored.id(), account);
        return account;
    }

    /**
     * Marks the invitation an account was created with used, together with every other open, unexpired invitation
     * to the same address, and makes the account a member of each project they name, in the caller's transaction.
     *
     * <p>Each invitation row is locked by the update, so a withdrawal at the same moment either comes first (and the
     * invitation adds nothing) or finds it used. Projects are joined in the order the invitations were sent.
     *
     * @param id      the invitation the account was created with, locked by the caller and still working
     * @param account the new account
     * @throws IllegalStateException if that invitation is used or withdrawn meanwhile
     */
    private void use(@NotNull final UUID id, @NotNull final Account account) {
        final Instant now = this.clock.instant();
        final List<Taken> taken = this.jdbc.sql("UPDATE invitation SET used_at = ?, used_by = ? WHERE email = "
                        + "(SELECT email FROM invitation WHERE id = ?) AND used_at IS NULL AND withdrawn_at IS NULL "
                        + "AND (id = ? OR expires_at > ?) RETURNING id, project_id, project_role, created_by, "
                        + "created_at")
                .param(Timestamp.from(now)).param(account.id()).param(id).param(id).param(Timestamp.from(now))
                .query((row, number) -> new Taken(row.getObject("id", UUID.class),
                        row.getObject("project_id", UUID.class), row.getString("project_role"),
                        row.getObject("created_by", UUID.class), row.getTimestamp("created_at").toInstant()))
                .list();
        if (taken.stream().noneMatch(invitation -> invitation.id().equals(id))) {
            throw new IllegalStateException("The invitation " + id + " was used or withdrawn meanwhile");
        }
        taken.stream().filter(invitation -> invitation.project() != null)
                .sorted(Comparator.comparing(Taken::createdAt).thenComparing(Taken::id))
                .forEach(invitation -> this.projects.join(Objects.requireNonNull(invitation.project()),
                        PersonId.of(account.id()), MemberRole.fromCode(Objects.requireNonNull(invitation.role())),
                        invitation.inviter() == null ? null : PersonId.of(invitation.inviter()), now));
    }

    /**
     * Finds the invitation of a token and checks that it works.
     *
     * @param token the token
     * @param lock  whether to lock the row until the transaction ends
     * @return the invitation
     */
    @NotNull
    private Stored usable(@Nullable final String token, final boolean lock) {
        return this.working(this.jdbc.sql("SELECT id, email, expires_at, used_at IS NOT NULL AS used, withdrawn_at "
                        + "IS NOT NULL AS withdrawn FROM invitation WHERE token_hash = ?" + (lock ? " FOR UPDATE" : ""))
                .param(LinkTokens.hash(token)).query(Invitations::stored).optional());
    }

    /**
     * Reads an open invitation from a row of {@link #OPEN}.
     *
     * @param row    the row
     * @param number the row's number
     * @return the invitation
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Invitation invitation(@NotNull final ResultSet row, final int number) throws SQLException {
        return new Invitation(row.getObject("id", UUID.class), row.getString("email"), row.getString("username"),
                row.getString("display_name"), row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("expires_at").toInstant(), project(row));
    }

    /**
     * Reads the project an invitation names from the columns {@code key}, {@code name} and {@code project_role}.
     *
     * @param row the row
     * @return the project with the role, or {@code null} if the invitation names none or its project is gone
     * @throws SQLException if a column cannot be read
     */
    @Nullable
    private static InvitedProject project(@NotNull final ResultSet row) throws SQLException {
        final String key = row.getString("key");
        final String role = row.getString("project_role");
        return key == null || role == null ? null : new InvitedProject(key, row.getString("name"),
                MemberRole.fromCode(role));
    }

    /**
     * Reads an invitation row for the checks of a link.
     *
     * @param row    the row
     * @param number the row's number
     * @return the invitation
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Stored stored(@NotNull final ResultSet row, final int number) throws SQLException {
        return new Stored(row.getObject("id", UUID.class), row.getString("email"),
                row.getTimestamp("expires_at").toInstant(), row.getBoolean("used"), row.getBoolean("withdrawn"));
    }

    /**
     * Checks that a found invitation still works.
     *
     * @param found the invitation, or empty if none was found
     * @return the invitation
     * @throws ApiException with status 404 and {@link ProblemType#LINK_UNKNOWN} if none was found, 410 with
     *                      {@link ProblemType#LINK_USED} or {@link ProblemType#LINK_EXPIRED} if it does not work
     */
    @NotNull
    private Stored working(@NotNull final Optional<Stored> found) {
        final Stored stored = found.orElseThrow(() -> ApiException.notFound(ProblemType.LINK_UNKNOWN, "This "
                + "invitation link is not known; it may be cut off"));
        if (stored.used()) {
            throw ApiException.gone(ProblemType.LINK_USED, "This invitation was used already; sign in");
        }
        if (stored.withdrawn()) {
            throw ApiException.gone(ProblemType.LINK_EXPIRED, "This invitation was withdrawn or replaced by a newer "
                    + "one");
        }
        if (!this.clock.instant().isBefore(stored.expiresAt())) {
            throw ApiException.gone(ProblemType.LINK_EXPIRED, "This invitation has expired; ask for a new one");
        }
        return stored;
    }

    /**
     * A sent invitation.
     *
     * @param invitation the invitation
     * @param link       its link, for the administrator to pass on
     * @param mailed     whether a mail went to the address
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sent(@NotNull Invitation invitation, @NotNull URI link, boolean mailed) {

        /**
         * Returns the invitation without its link, which carries a secret token.
         *
         * @return the invitation
         */
        @NotNull
        @Override
        public String toString() {
            return "Invitations.Sent[" + this.invitation + ", mailed=" + this.mailed + "]";
        }
    }

    /**
     * What a link invites.
     *
     * @param email     the invited address
     * @param expiresAt until when the link works
     * @param invitedBy the display name of who sent it, or {@code null} if that account is gone
     * @param project   the project the person joins on accepting, or {@code null} for an invitation that only
     *                  creates the account or whose project was deleted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Invited(@NotNull String email,
                          @NotNull Instant expiresAt,
                          @Nullable String invitedBy,
                          @Nullable InvitedProject project) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if {@code email} or {@code expiresAt} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Invited {
            Objects.requireNonNull(email, "email");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }
    }

    /**
     * The project an invitation brings the person into, and the role there.
     *
     * @param project the project
     * @param role    the role the person gets on accepting
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Target(@NotNull Project project, @NotNull MemberRole role) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Target {
            Objects.requireNonNull(project, "project");
            Objects.requireNonNull(role, "role");
        }

        /**
         * Names the target without the whole project.
         *
         * @return the project key and the role
         */
        @NotNull
        @Override
        public String toString() {
            return "Invitations.Target[" + this.project.key() + " as " + this.role.code() + "]";
        }
    }

    /**
     * An invitation taken by a new account.
     *
     * @param id        the invitation's id
     * @param project   the project it names, or {@code null}
     * @param role      the role code it names, or {@code null}
     * @param inviter   who sent it, or {@code null} if that account is gone
     * @param createdAt when it was sent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Taken(@NotNull UUID id,
                         @Nullable UUID project,
                         @Nullable String role,
                         @Nullable UUID inviter,
                         @NotNull Instant createdAt) {
    }

    /**
     * A stored invitation.
     *
     * @param id        the row
     * @param email     the address
     * @param expiresAt when it expires
     * @param used      whether an account was created with it
     * @param withdrawn whether it was withdrawn
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stored(@NotNull UUID id,
                          @NotNull String email,
                          @NotNull Instant expiresAt,
                          boolean used,
                          boolean withdrawn) {
    }
}
