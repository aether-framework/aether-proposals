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

import de.splatgames.aether.proposals.server.identity.account.Account;
import de.splatgames.aether.proposals.server.identity.account.AccountRows;
import de.splatgames.aether.proposals.server.identity.setup.InstanceSettings;
import de.splatgames.aether.proposals.server.notification.NotificationLinks;
import de.splatgames.aether.proposals.server.notification.inbox.InboxEntry;
import de.splatgames.aether.proposals.server.person.PersonId;
import de.splatgames.aether.proposals.server.platform.mail.Enqueued;
import de.splatgames.aether.proposals.server.platform.mail.Mail;
import de.splatgames.aether.proposals.server.platform.mail.MailCategory;
import de.splatgames.aether.proposals.server.platform.mail.MailOutbox;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Writes notification mails into the outbox: one per notification, or one digest.
 *
 * <p>A mail goes only to an active account with an address, and only while the instance has a public address, since
 * every mail links back to it and carries a one-click unsubscribe link. Mails about one proposal or topic share a
 * thread, so mail programs show them together, and every mail of a project carries the project's list id.
 *
 * <p>Every mail is written together with what it is about (person, address, project, discussion, quoted post); just
 * before sending, the outbox asks {@link NotificationMailGuard} whether all of it still holds, so a mail written
 * before the person lost access, a post was hidden or the person unsubscribed is canceled, never sent. These mails
 * keep out of the platform's own digest: notifications have a digest of their own.
 *
 * <p>Thread-safe; every method writes in the caller's transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class NotificationMails {

    /**
     * The database, for what the outbox checks before sending.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * The longest excerpt of a post, in characters.
     */
    private static final int EXCERPT = 400;

    /**
     * The accounts.
     */
    @NotNull
    private final AccountRows accounts;

    /**
     * The instance settings, for the public address.
     */
    @NotNull
    private final InstanceSettings instance;

    /**
     * The outbox.
     */
    @NotNull
    private final MailOutbox outbox;

    /**
     * The unsubscribe links.
     */
    @NotNull
    private final UnsubscribeLinks unsubscribe;

    /**
     * Creates the mail writer.
     *
     * @param accounts    the accounts
     * @param instance    the instance settings, for the public address
     * @param outbox      the outbox
     * @param unsubscribe the unsubscribe links
     * @param database    the database
     * @throws NullPointerException if an argument is {@code null}
     */
    public NotificationMails(@NotNull final AccountRows accounts, @NotNull final InstanceSettings instance,
                             @NotNull final MailOutbox outbox, @NotNull final UnsubscribeLinks unsubscribe,
                             @NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.instance = Objects.requireNonNull(instance, "instance");
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.unsubscribe = Objects.requireNonNull(unsubscribe, "unsubscribe");
    }

    /**
     * Writes the mail about one notification, together with what the outbox checks before sending it, unless a mail
     * with the same key was written before.
     *
     * @param recipient who gets it, at which address, with which settings
     * @param notice    what happened
     * @param actor     the name of who caused it, as the mail shows it
     * @param project   the project's id
     * @param key       names the event and the person, so a second delivery of the event writes no second mail
     * @return {@code true} if a mail was written now or before, {@code false} if the instance has no public address
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean immediate(@NotNull final Recipient recipient, @NotNull final Notice notice,
                             @NotNull final String actor, @NotNull final UUID project, @NotNull final String key) {
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(notice, "notice");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(key, "key");
        final Optional<URI> base = this.instance.publicAddress();
        if (base.isEmpty()) {
            return false;
        }
        if (this.database.sql("SELECT count(*) FROM notification_mail_guard WHERE dedupe = ?").param(key)
                .query(Integer.class).single() > 0) {
            return true;
        }
        final String template = switch (notice.reason()) {
            case ACTIVITY -> "notification.post";
            case CONCERN -> "notification.concern";
            case QUOTE -> "notification.quote";
            case MENTION -> "notification.mention";
            case DECLINED -> "notification.declined";
            case REQUEST -> "notification.request";
            case DECISION -> "notification.decision";
            case MOVED -> "notification.moved";
            case GRANTED -> "notification.granted";
            case ANSWERED -> "notification.answered";
            case POSITION -> "notification.position." + Objects.requireNonNullElse(notice.to(), "support");
            case VERSION -> "notification.version";
            case MEMBER, JOINED -> throw new IllegalArgumentException("a membership is told in the inbox only");
        };
        final String path = !notice.reason().linksToPost() && notice.proposal() != null
                ? NotificationLinks.proposal(notice.project(), notice.proposal())
                : NotificationLinks.post(notice.project(), notice.discussion(), notice.proposal(), notice.post());
        final Mail.Builder mail = Mail.builder(recipient.address(), template)
                .language(recipient.settings().language())
                .category(MailCategory.NOTIFICATION)
                .ownDigest()
                .value("project", notice.projectName())
                .value("item", notice.item())
                .value("actor", actor)
                .value("link", NotificationLinks.absolute(base.get(), path))
                .value("unsubscribe", this.unsubscribe.link(base.get(), recipient.person()))
                .thread(thread(notice.project(), notice.discussion(), notice.proposal()))
                .listId(listId(notice.project()));
        if (notice.excerpt() != null && !notice.excerpt().isBlank()) {
            mail.value("excerpt", excerpt(notice.excerpt()));
        }
        if (notice.from() != null && notice.to() != null) {
            mail.value("from", notice.from()).value("to", notice.to());
        }
        if (notice.version() != null) {
            mail.value("version", Integer.toString(notice.version()));
        }
        final Enqueued written = this.outbox.enqueue(mail.build());
        this.database.sql("INSERT INTO notification_mail_guard (mail_id, person_id, project_id, discussion, post, "
                        + "address, dedupe) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(written.id(), recipient.person().value(), project, notice.discussion(), notice.post(),
                        recipient.address(), key)
                .update();
        return true;
    }

    /**
     * Writes a person's daily digest. Each entry is one line of the value {@code items}; the guard row of an entry
     * names its line, so the send-time check can drop the lines its reader may no longer see.
     *
     * @param recipient who gets it
     * @param settings  what the recipient chose, for the language
     * @param entries   the unread entries, at least one
     * @return the id the outbox gave the mail, empty if the recipient has no active account with an address or the
     *         instance has no public address
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code entries} is empty
     */
    @NotNull
    public Optional<Enqueued> digest(@NotNull final PersonId recipient, @NotNull final NotificationSettings settings,
                                     @NotNull final List<InboxEntry> entries) {
        Objects.requireNonNull(settings, "settings");
        if (Objects.requireNonNull(entries, "entries").isEmpty()) {
            throw new IllegalArgumentException("a digest has at least one entry");
        }
        final Optional<String> address = this.address(recipient);
        final Optional<URI> base = this.instance.publicAddress();
        if (address.isEmpty() || base.isEmpty()) {
            return Optional.empty();
        }
        final String items = entries.stream()
                .map(entry -> entry.projectName() + ": " + item(entry.label(), entry.discussion(), entry.title())
                        + (entry.posts() > 1 ? " (" + entry.posts() + ")" : ""))
                .collect(Collectors.joining("\n"));
        final Enqueued written = this.outbox.enqueue(Mail.builder(address.get(), "notification.digest")
                .language(settings.language())
                .category(MailCategory.NOTIFICATION)
                .ownDigest()
                .value("count", Integer.toString(entries.size()))
                .value("items", items)
                .value("link", NotificationLinks.absolute(base.get(), NotificationLinks.inbox()))
                .value("unsubscribe", this.unsubscribe.link(base.get(), recipient))
                .build());
        for (int line = 0; line < entries.size(); line++) {
            final InboxEntry entry = entries.get(line);
            this.database.sql("INSERT INTO notification_mail_guard (mail_id, person_id, project_id, discussion, post, "
                            + "address, ordinal) SELECT ?, ?, p.id, ?, NULL, ?, ? FROM project p WHERE p.key = ? "
                            + "ON CONFLICT DO NOTHING")
                    .params(written.id(), recipient.value(), entry.discussion(), address.get(), line,
                            entry.project())
                    .update();
        }
        return Optional.of(written);
    }

    /**
     * Names a proposal or topic in a mail.
     *
     * @param label      the proposal's label, such as {@code AP-0004}, or {@code null} for a general topic
     * @param discussion the discussion number
     * @param title      the title, possibly empty
     * @return the name, such as {@code AP-0004 Dark mode} or {@code #3 Release plan}
     */
    @NotNull
    public static String item(@Nullable final String label, final int discussion, @NotNull final String title) {
        final String head = label == null ? "#" + discussion : label;
        return title.isBlank() ? head : head + " " + title;
    }

    /**
     * Returns the thread of the mails about a proposal or topic.
     *
     * @param project    the project key
     * @param discussion the discussion number
     * @param proposal   the proposal number, or {@code null} for a general topic
     * @return the thread id
     */
    @NotNull
    static String thread(@NotNull final String project, final int discussion, @Nullable final Integer proposal) {
        return proposal == null ? "discussion-" + project + "-" + discussion : "proposal-" + project + "-" + proposal;
    }

    /**
     * Returns the list id of a project's mails.
     *
     * @param project the project key
     * @return the list id
     */
    @NotNull
    static String listId(@NotNull final String project) {
        return "project-" + project.toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the address of an active account.
     *
     * @param person the person
     * @return the address, empty if the person has no active account with one
     */
    @NotNull
    private Optional<String> address(@NotNull final PersonId person) {
        return this.accounts.findById(person.value()).filter(Account::active).map(Account::email)
                .filter(email -> !email.isBlank());
    }

    /**
     * Shortens a post to its start.
     *
     * @param body the post's text
     * @return at most {@value #EXCERPT} characters, cut at a space where possible
     */
    @NotNull
    private static String excerpt(@NotNull final String body) {
        final String flat = body.strip().replaceAll("\\s+", " ");
        if (flat.length() <= EXCERPT) {
            return flat;
        }
        final int space = flat.lastIndexOf(' ', EXCERPT);
        return flat.substring(0, space > EXCERPT / 2 ? space : EXCERPT) + " ...";
    }
}
