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

package de.splatgames.aether.proposals.server.notification.mail;

import de.splatgames.aether.proposals.server.notification.Readers;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.mail.MailGuard;
import de.splatgames.aether.proposals.server.platform.mail.MailVerdict;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Checks a notification mail once more right before the outbox sends it, against what {@link NotificationMails}
 * wrote down with it, so a mail never tells what its reader may no longer see.
 *
 * <p>A mail is canceled if, by now:
 * <ul>
 *   <li>the account is gone or no longer active,</li>
 *   <li>its address changed (the mail would go to an address its owner gave up),</li>
 *   <li>the person turned notification mails off,</li>
 *   <li>the person may no longer read the project, or the project is gone,</li>
 *   <li>or the post the mail quotes was hidden or is gone.</li>
 * </ul>
 * The first three end the whole mail. For the last two, a daily digest drops only the lines of the entries that
 * fail and is sent with the rest, its count lowered to match; it is canceled only when no line is left. A mail about
 * one event, and a digest written before its lines were numbered, is canceled as a whole. Mails this class wrote
 * nothing down for, all mails that are not notifications among them, pass.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class NotificationMailGuard implements MailGuard {

    /**
     * The value of a digest that holds its lines.
     */
    @NotNull
    private static final String ITEMS = "items";

    /**
     * The value of a digest that holds the number of its lines.
     */
    @NotNull
    private static final String COUNT = "count";

    /**
     * Splits the lines of a digest.
     */
    @NotNull
    private static final Pattern LINE = Pattern.compile("\n", Pattern.LITERAL);

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * The read access.
     */
    @NotNull
    private final Readers readers;

    /**
     * The settings.
     */
    @NotNull
    private final SettingsStore settings;

    /**
     * Creates the guard.
     *
     * @param database the database
     * @param readers  the read access
     * @param settings the settings
     * @throws NullPointerException if an argument is {@code null}
     */
    public NotificationMailGuard(@NotNull final JdbcClient database, @NotNull final Readers readers,
                                 @NotNull final SettingsStore settings) {
        this.database = Objects.requireNonNull(database, "database");
        this.readers = Objects.requireNonNull(readers, "readers");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Checks a mail as a whole: it is canceled if any part of it fails.
     *
     * @param mail      the mail's id
     * @param recipient the address it goes to
     * @return why it must not be sent, empty if it may
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<String> refusal(@NotNull final UUID mail, @NotNull final String recipient) {
        Objects.requireNonNull(mail, "mail");
        Objects.requireNonNull(recipient, "recipient");
        final List<Row> rows = this.rows(mail);
        final Readers.Check check = this.readers.check();
        for (final Row row : rows) {
            final Optional<String> refusal = this.personRefusal(row, recipient)
                    .or(() -> this.contentRefusal(row, check));
            if (refusal.isPresent()) {
                return refusal;
            }
        }
        return Optional.empty();
    }

    /**
     * Decides about a mail: a digest loses only the lines its reader may no longer see.
     *
     * @param mail      the mail's id
     * @param recipient the address it goes to
     * @param values    the values the mail was written with
     * @return the verdict
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public MailVerdict verdict(@NotNull final UUID mail, @NotNull final String recipient,
                               @NotNull final Map<String, String> values) {
        Objects.requireNonNull(mail, "mail");
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(values, "values");
        final List<Row> rows = this.rows(mail);
        if (rows.isEmpty()) {
            return MailVerdict.send(values);
        }
        for (final Row row : rows) {
            final Optional<String> refusal = this.personRefusal(row, recipient);
            if (refusal.isPresent()) {
                return MailVerdict.cancel(refusal.get());
            }
        }
        final Readers.Check check = this.readers.check();
        final Set<Integer> dropped = new HashSet<>();
        @Nullable String first = null;
        for (final Row row : rows) {
            final Optional<String> refusal = this.contentRefusal(row, check);
            if (refusal.isPresent()) {
                if (row.ordinal() == null) {
                    return MailVerdict.cancel(refusal.get());
                }
                dropped.add(row.ordinal());
                first = first == null ? refusal.get() : first;
            }
        }
        if (first == null) {
            return MailVerdict.send(values);
        }
        final String items = values.get(ITEMS);
        final List<String> lines = items == null ? List.of() : List.of(LINE.split(items, -1));
        final Set<Integer> numbered = new HashSet<>();
        for (final Row row : rows) {
            numbered.add(row.ordinal());
        }
        if (lines.size() != rows.size() || numbered.size() != rows.size()) {
            return MailVerdict.cancel(first);
        }
        for (int line = 0; line < lines.size(); line++) {
            if (!numbered.contains(line)) {
                return MailVerdict.cancel(first);
            }
        }
        final List<String> kept = new ArrayList<>();
        for (int line = 0; line < lines.size(); line++) {
            if (!dropped.contains(line)) {
                kept.add(lines.get(line));
            }
        }
        if (kept.isEmpty()) {
            return MailVerdict.cancel(first);
        }
        final Map<String, String> left = new HashMap<>(values);
        left.put(ITEMS, String.join("\n", kept));
        left.put(COUNT, Integer.toString(kept.size()));
        return MailVerdict.send(left);
    }

    /**
     * Reads what was written down for a mail, with the current state.
     *
     * @param mail the mail's id
     * @return the rows, empty if this class wrote nothing down for it
     */
    @NotNull
    private List<Row> rows(@NotNull final UUID mail) {
        return this.database.sql("SELECT g.person_id, g.address, g.discussion, g.post, g.ordinal, p.key, "
                        + "a.state, a.email, "
                        + "(SELECT po.hidden_at IS NOT NULL FROM discussion d JOIN post po ON po.discussion_id = d.id "
                        + "WHERE d.project_id = g.project_id AND d.number = g.discussion AND po.seq = g.post) "
                        + "AS hidden, "
                        + "(SELECT pr.number FROM discussion d JOIN proposal pr ON pr.id = d.proposal_id "
                        + "WHERE d.project_id = g.project_id AND d.number = g.discussion) AS proposal "
                        + "FROM notification_mail_guard g LEFT JOIN project p ON p.id = g.project_id "
                        + "LEFT JOIN account a ON a.id = g.person_id WHERE g.mail_id = ?")
                .param(mail)
                .query((row, index) -> new Row(PersonId.of(row.getObject("person_id", UUID.class)),
                        row.getString("address"), row.getObject("post", Integer.class), row.getString("key"),
                        row.getString("state"), row.getString("email"), row.getObject("hidden", Boolean.class),
                        row.getObject("ordinal", Integer.class), row.getObject("proposal", Integer.class)))
                .list();
    }

    /**
     * Checks what ends a whole mail: the account, its address and its settings.
     *
     * @param row       what was written down
     * @param recipient the address the mail goes to
     * @return why the mail must not be sent, empty if this part holds
     */
    @NotNull
    private Optional<String> personRefusal(@NotNull final Row row, @NotNull final String recipient) {
        if (!"ACTIVE".equals(row.state())) {
            return Optional.of("the account is no longer active");
        }
        if (row.email() == null || !row.email().equalsIgnoreCase(row.address())
                || !row.address().equalsIgnoreCase(recipient)) {
            return Optional.of("the address changed");
        }
        if (this.settings.of(row.person()).email() == EmailMode.OFF) {
            return Optional.of("notification mails were turned off");
        }
        return Optional.empty();
    }

    /**
     * Checks what one part of a mail is about: the project and the post it quotes.
     *
     * @param row   what was written down
     * @param check the read access
     * @return why this part must not be sent, empty if it holds
     */
    @NotNull
    private Optional<String> contentRefusal(@NotNull final Row row, @NotNull final Readers.Check check) {
        if (row.project() == null || !check.mayRead(row.person(), row.project(), row.proposal())) {
            return Optional.of("the project may no longer be read");
        }
        if (row.post() != null && !Boolean.FALSE.equals(row.hidden())) {
            return Optional.of("the post was hidden");
        }
        return Optional.empty();
    }

    /**
     * What was written down for a mail, with the current state.
     *
     * @param person   the recipient
     * @param address  the address the mail was written to
     * @param post     the post the mail quotes, or {@code null}
     * @param project  the project's key, {@code null} if it is gone
     * @param state    the account's state, {@code null} if it is gone
     * @param email    the account's address now, or {@code null}
     * @param hidden   whether the post is hidden, {@code null} if it is gone
     * @param ordinal  the line of a digest the row stands for, or {@code null}
     * @param proposal the number of the proposal the discussion belongs to, or {@code null} for a topic
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@NotNull PersonId person, @NotNull String address, @Nullable Integer post,
                       @Nullable String project, @Nullable String state, @Nullable String email,
                       @Nullable Boolean hidden, @Nullable Integer ordinal, @Nullable Integer proposal) {
    }
}
