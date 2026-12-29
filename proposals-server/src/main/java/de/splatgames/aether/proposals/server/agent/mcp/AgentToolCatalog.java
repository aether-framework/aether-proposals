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


package de.splatgames.aether.proposals.server.agent.mcp;

import de.splatgames.aether.proposals.server.agent.token.web.AgentTokenController;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionController;
import de.splatgames.aether.proposals.server.discussion.web.ProposalDiscussionController;
import de.splatgames.aether.proposals.server.exchange.web.ExchangeController;
import de.splatgames.aether.proposals.server.identity.account.web.v1.AccountAdminController;
import de.splatgames.aether.proposals.server.identity.account.web.v1.EmailChangeController;
import de.splatgames.aether.proposals.server.identity.account.web.v1.OwnAccountController;
import de.splatgames.aether.proposals.server.identity.passwordlink.web.v1.PasswordResetController;
import de.splatgames.aether.proposals.server.identity.passwordlink.web.v1.SetUpLinkController;
import de.splatgames.aether.proposals.server.identity.provider.web.v1.OwnIdentityController;
import de.splatgames.aether.proposals.server.identity.provider.web.v1.ProviderAdminController;
import de.splatgames.aether.proposals.server.identity.provider.web.v1.SignInProviderController;
import de.splatgames.aether.proposals.server.identity.registration.web.v1.InvitationController;
import de.splatgames.aether.proposals.server.identity.registration.web.v1.ProjectInvitationController;
import de.splatgames.aether.proposals.server.identity.registration.web.v1.RegistrationController;
import de.splatgames.aether.proposals.server.identity.secondfactor.web.v1.SecondFactorController;
import de.splatgames.aether.proposals.server.identity.securitylog.web.v1.SecurityEventController;
import de.splatgames.aether.proposals.server.identity.session.web.v1.SessionController;
import de.splatgames.aether.proposals.server.identity.setup.web.v1.InstanceSettingsController;
import de.splatgames.aether.proposals.server.identity.setup.web.v1.MailCheckController;
import de.splatgames.aether.proposals.server.identity.setup.web.v1.SetupController;
import de.splatgames.aether.proposals.server.notification.web.FeedController;
import de.splatgames.aether.proposals.server.notification.web.InboxController;
import de.splatgames.aether.proposals.server.notification.web.NotificationSettingsController;
import de.splatgames.aether.proposals.server.notification.web.SubscriptionController;
import de.splatgames.aether.proposals.server.notification.web.UnsubscribeController;
import de.splatgames.aether.proposals.server.project.home.web.DefaultProjectController;
import de.splatgames.aether.proposals.server.project.settings.web.ProjectSettingsController;
import de.splatgames.aether.proposals.server.project.web.ProjectController;
import de.splatgames.aether.proposals.server.proposal.web.ProposalController;
import de.splatgames.aether.proposals.server.proposal.web.VisitController;
import de.splatgames.aether.proposals.server.proposal.web.WritingController;
import de.splatgames.aether.proposals.server.search.web.SavedViewController;
import de.splatgames.aether.proposals.server.search.web.SearchController;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Which REST operation each MCP tool runs, and why the operations without a tool have none.
 *
 * <p>A tool runs exactly the controller method of its REST operation, so it checks, refuses and answers exactly as
 * the operation does for the person. Every REST operation is either listed here as a tool or excluded here, one
 * method at a time, with its reason; a test holds the API to that, so a new endpoint cannot be left out unnoticed.
 *
 * <p>Thread safety: immutable; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentToolCatalog {

    /**
     * Why the sign-in endpoints have no tools.
     */
    @NotNull
    private static final String SIGN_IN = "Signing in, registering, resetting a password and setting up the instance "
            + "happen in the person's browser, before any agent token exists.";

    /**
     * Why the own-account endpoints have no tools.
     */
    @NotNull
    private static final String CREDENTIALS = "An agent never reads or changes its person's account, credentials, "
            + "second factor, linked sign-in identities or security log, so a leaked token cannot take the account "
            + "over.";

    /**
     * Why the administration endpoints have no tools.
     */
    @NotNull
    private static final String ADMINISTRATION = "Administering the instance (accounts, invitations, sign-in "
            + "providers, settings) stays with the administrator in person; an agent never acts with administrator "
            + "rights.";

    /**
     * The tools, in the order a client lists them.
     */
    @NotNull
    @Unmodifiable
    private static final List<Entry> TOOLS = List.of(
            new Entry("instance_read", DefaultProjectController.class, "instance", "Tells the instance's name and "
                    + "the project its start page opens, if the person may read one; start there when no project "
                    + "is named."),
            new Entry("preset_list", ProjectController.class, "presets", null),
            new Entry("project_list", ProjectController.class, "list", "Lists the projects the person may read, by "
                    + "key, with open and in-review counts; pass a page's nextCursor as cursor to get the next."),
            new Entry("project_create", ProjectController.class, "create", null),
            new Entry("project_read", ProjectController.class, "read", "Start here: it tells the project's states, "
                    + "the person's role and what they may do. Owner and deciders come as person identifiers; "
                    + "people_name turns them into usernames and display names."),
            new Entry("template_read", ProjectController.class, "template", "The template lists the sections and "
                    + "fields a proposal of this project has, by key: draft_save takes its texts under these keys "
                    + "in sections and fields."),
            new Entry("template_version_read", ProjectController.class, "templateVersion", null),
            new Entry("template_publish", ProjectController.class, "publishTemplate", null, Effect.DESTRUCTIVE),
            new Entry("deciders_set", ProjectController.class, "setDeciders", null),
            new Entry("template_impact", ProjectSettingsController.class, "impact", "Call it before template_publish "
                    + "and tell the person what moves.", Effect.READS),
            new Entry("project_settings_read", ProjectSettingsController.class, "read", null),
            new Entry("project_settings_change", ProjectSettingsController.class, "change", null),
            new Entry("project_archive", ProjectSettingsController.class, "archive", null, Effect.DESTRUCTIVE),
            new Entry("project_delete", ProjectSettingsController.class, "delete", "Ask the person before deleting: "
                    + "the project disappears for everyone. Archiving keeps it readable."),
            new Entry("member_list", ProjectSettingsController.class, "members", null),
            new Entry("person_lookup", ProjectSettingsController.class, "lookup", null),
            new Entry("member_add", ProjectSettingsController.class, "add", null),
            new Entry("member_role_change", ProjectSettingsController.class, "changeRole", null,
                    Effect.DESTRUCTIVE),
            new Entry("member_remove", ProjectSettingsController.class, "remove", null),
            new Entry("project_invitation_list", ProjectInvitationController.class, "list", null),
            new Entry("project_invitation_withdraw", ProjectInvitationController.class, "withdraw", null),
            new Entry("people_name", ProjectController.class, "people", "Turns the person identifiers of a "
                    + "project's entries into usernames and display names, up to 100 at once."),
            new Entry("people_suggest", ProjectController.class, "suggestPeople", "Finds the username to write "
                    + "after @ to mention someone in a post: people who acted in the project whose username or name "
                    + "begins with the letters given."),
            new Entry("proposal_list", ProposalController.class, "list", "Pages through the project's proposals, "
                    + "newest first, with their titles and states; pass a page's nextCursor as cursor to get the "
                    + "next."),
            new Entry("proposal_search", SearchController.class, "search", "Finds proposals by number, words and "
                    + "filters (is:, group:, by:me, decided:, number:, <field>:, sort:); start here to find a proposal "
                    + "when the number is not known. Results carry a snippet and how the search was understood."),
            new Entry("proposal_search_counts", SearchController.class, "counts", null),
            new Entry("view_list", SavedViewController.class, "list", "Lists the person's saved views (named "
                    + "searches) in a project; run one by passing its query to proposal_search."),
            new Entry("view_create", SavedViewController.class, "create", null),
            new Entry("view_change", SavedViewController.class, "change", null),
            new Entry("view_delete", SavedViewController.class, "delete", null),
            new Entry("view_order", SavedViewController.class, "order", null),
            new Entry("proposal_create", ProposalController.class, "create", "Creates a proposal with an empty "
                    + "draft; write the text with draft_save under the section keys template_read lists, then publish "
                    + "it with revision_publish."),
            new Entry("proposal_read", ProposalController.class, "read", null),
            new Entry("draft_read", ProposalController.class, "draft", "Read the draft before saving it: draft_save "
                    + "needs the version it returns. Its sections and fields are keyed by the template's keys, which "
                    + "template_read names with their titles."),
            new Entry("draft_save", ProposalController.class, "saveDraft", "Pass the version the last draft_read "
                    + "or draft_save returned; a version-conflict refusal means someone else saved in between, so read "
                    + "the draft again and merge instead of overwriting."),
            new Entry("revision_publish", ProposalController.class, "publish", null),
            new Entry("revision_list", ProposalController.class, "revisions", null),
            new Entry("revision_read", ProposalController.class, "revision", null),
            new Entry("proposal_diff", ProposalController.class, "diff", null),
            new Entry("markdown_preview", WritingController.class, "preview", "Renders a section text as a "
                    + "version would show it and checks its code examples, without saving; use it before draft_save "
                    + "to see whether an example parses.", Effect.READS),
            new Entry("proposal_state_change", ProposalController.class, "changeState", "Moves a proposal to "
                    + "another state, as the template lets the person's role. A role refusal for a move the person "
                    + "may only ask for means: ask with state_change_ask, and the people who make it grant or "
                    + "decline it."),
            new Entry("proposal_withdraw", WritingController.class, "withdraw", "Withdraws a proposal the person "
                    + "wrote, into a closed state the template lets authors reach; no decision is needed.",
                    Effect.DESTRUCTIVE),
            new Entry("state_change_ask", ProposalController.class, "ask", null),
            new Entry("state_change_ask_decline", ProposalController.class, "declineAsk", null),
            new Entry("trail_read", ProposalController.class, "trail", null),
            new Entry("position_list", ProposalController.class, "positions", null),
            new Entry("position_set", ProposalController.class, "setPosition", null),
            new Entry("position_withdraw", ProposalController.class, "withdrawPosition", null),
            new Entry("proposal_discussion_read", ProposalDiscussionController.class, "discussion", "Returns the "
                    + "discussion of a proposal with its number; the discussion_* and post_* tools take that number."),
            new Entry("review_list", ProposalDiscussionController.class, "reviews", null),
            new Entry("review_extend", ProposalDiscussionController.class, "extendReview", null),
            new Entry("decision_list", ProposalDiscussionController.class, "decisions", null),
            new Entry("decision_record", ProposalDiscussionController.class, "decide", null, Effect.DESTRUCTIVE),
            new Entry("topic_list", DiscussionController.class, "topics", null),
            new Entry("topic_open", DiscussionController.class, "open", null),
            new Entry("discussion_read", DiscussionController.class, "read", null),
            new Entry("topic_resolve", DiscussionController.class, "resolve", null),
            new Entry("topic_resolution_list", DiscussionController.class, "resolutions", null),
            new Entry("topic_promote", DiscussionController.class, "promote", null),
            new Entry("post_list", DiscussionController.class, "posts", null),
            new Entry("post_write", DiscussionController.class, "write", "Writes a post, a reply (replyTo), a "
                    + "quote of a passage of the proposal (quote, with its anchor), a quote of an earlier post "
                    + "(quotedPost: its seq, and excerpt for picked words) or a concern (concern: true)."),
            new Entry("post_read", DiscussionController.class, "post", null),
            new Entry("post_edit", DiscussionController.class, "edit", null),
            new Entry("post_history", DiscussionController.class, "history", null),
            new Entry("post_hide", DiscussionController.class, "hide", null, Effect.DESTRUCTIVE),
            new Entry("post_restore", DiscussionController.class, "restore", null),
            new Entry("concern_resolve", DiscussionController.class, "resolveConcern", null),
            new Entry("concern_reopen", DiscussionController.class, "reopenConcern", null),
            new Entry("post_address", DiscussionController.class, "address", null),
            new Entry("read_marker", DiscussionController.class, "marker", null),
            new Entry("mark_read", DiscussionController.class, "markRead", null),
            new Entry("proposal_seen_read", VisitController.class, "seen", null),
            new Entry("proposal_seen_mark", VisitController.class, "markSeen", null),
            new Entry("exchange_format_read", ExchangeController.class, "format", null),
            new Entry("exchange_format_save", ExchangeController.class, "saveFormat", null),
            new Entry("exchange_import", ExchangeController.class, "importArchive", "Pass the zip archive as "
                    + "base64 in body; try dryRun first. The request is limited to 2 MiB, so an archive of about "
                    + "1.5 MiB at most fits.", Effect.DESTRUCTIVE),
            new Entry("exchange_export", ExchangeController.class, "export", "Returns the zip archive as base64 in "
                    + "the content field, with the file name and the warning count."),
            new Entry("exchange_export_warnings", ExchangeController.class, "exportWarnings", null),
            new Entry("watch_list", SubscriptionController.class, "list", "Lists what the person watches: "
                    + "projects, proposals and discussions, each with its level."),
            new Entry("watch_read", SubscriptionController.class, "read", "Tells whether the person watches a "
                    + "project (target project, number 0), a proposal or a discussion, and at which level."),
            new Entry("watch_set", SubscriptionController.class, "watch", "Watches a project (target project, "
                    + "number 0), a proposal or a discussion, or changes the level of the watch: all, important or "
                    + "none (muted)."),
            new Entry("watch_remove", SubscriptionController.class, "unwatch", null),
            new Entry("inbox_list", InboxController.class, "list", "Pages through the person's notifications, "
                    + "newest first; pass a page's nextCursor as cursor to get the next. Each entry has a reason: "
                    + "activity, concern, quote, mention, decision, request (an ask to move it), declined (an ask "
                    + "turned down), moved (a state change, with from, to and the mover's reason), granted (an ask "
                    + "fulfilled), answered (a post of the person marked as answered in a version) or member "
                    + "(the person was added to the project)."),
            new Entry("inbox_unread_count", InboxController.class, "unreadCount", null),
            new Entry("inbox_read", InboxController.class, "read", null),
            new Entry("inbox_mark_read", InboxController.class, "markRead", null),
            new Entry("inbox_mark_unread", InboxController.class, "markUnread", null),
            new Entry("inbox_mark_all_read", InboxController.class, "markAllRead", null, Effect.DESTRUCTIVE),
            new Entry("mail_settings_read", NotificationSettingsController.class, "settings", null),
            new Entry("mail_settings_change", NotificationSettingsController.class, "change", null),
            new Entry("feed_key_read", NotificationSettingsController.class, "feedKey", null),
            new Entry("feed_key_revoke", NotificationSettingsController.class, "revoke", null));

    /**
     * Why the browser session endpoints have no tools.
     */
    @NotNull
    private static final String SESSION = "The browser session and its password confirmations belong to the "
            + "person's browser; an agent authenticates with its token on every request and has no session to read, "
            + "confirm or end.";

    /**
     * Why the first-run setup has no tools.
     */
    @NotNull
    private static final String SETUP = "The first-run setup works only while the instance has no account at all, so "
            + "no agent token, which always belongs to an account, can exist yet; afterwards it locks itself.";

    /**
     * Why the agent token endpoints have no tools.
     */
    @NotNull
    private static final String TOKENS = "An agent never creates, lists or revokes agent tokens; only its person "
            + "does, signed in.";

    /**
     * Why the Atom feeds have no tools.
     */
    @NotNull
    private static final String FEEDS = "Atom feeds are link targets for feed readers, opened without a session; "
            + "an agent reads the same events through inbox_list and trail_read.";

    /**
     * Why inviting someone without an account into a project has no tool.
     */
    @NotNull
    private static final String INVITE = "Inviting someone without an account creates an account on the instance, "
            + "which only an administrator may, and an agent never acts with administrator rights; an agent adds "
            + "people who have an account with member_add.";

    /**
     * Why creating a feed key has no tool.
     */
    @NotNull
    private static final String FEED_KEY = "Creates a long-lived credential; people only.";

    /**
     * Why the unsubscribe link has no tool.
     */
    @NotNull
    private static final String UNSUBSCRIBE = "The unsubscribe page is the link target in a notification mail, "
            + "opened by a mail client without a session; an agent changes mail settings with mail_settings_change.";

    /**
     * The controller methods without a tool, by controller and method name, each with its reason.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, String> EXCLUDED = Map.ofEntries(
            Map.entry(key(SessionController.class, "password"), SIGN_IN),
            Map.entry(key(SessionController.class, "totp"), SIGN_IN),
            Map.entry(key(SessionController.class, "recoveryCode"), SIGN_IN),
            Map.entry(key(SessionController.class, "passkeyOptions"), SIGN_IN),
            Map.entry(key(SessionController.class, "passkey"), SIGN_IN),
            Map.entry(key(SessionController.class, "current"), SESSION),
            Map.entry(key(SessionController.class, "signOut"), SESSION),
            Map.entry(key(SessionController.class, "confirm"), SESSION),
            Map.entry(key(SessionController.class, "confirmOptions"), SESSION),
            Map.entry(key(SessionController.class, "confirmPasskey"), SESSION),
            Map.entry(key(SessionController.class, "list"), SESSION),
            Map.entry(key(SessionController.class, "endOthers"), SESSION),
            Map.entry(key(SessionController.class, "endOne"), SESSION),
            Map.entry(key(RegistrationController.class, "status"), SIGN_IN),
            Map.entry(key(RegistrationController.class, "register"), SIGN_IN),
            Map.entry(key(RegistrationController.class, "confirm"), SIGN_IN),
            Map.entry(key(RegistrationController.class, "invitation"), SIGN_IN),
            Map.entry(key(RegistrationController.class, "accept"), SIGN_IN),
            Map.entry(key(PasswordResetController.class, "request"), SIGN_IN),
            Map.entry(key(PasswordResetController.class, "confirm"), SIGN_IN),
            Map.entry(key(SetUpLinkController.class, "signIn"), SIGN_IN),
            Map.entry(key(SignInProviderController.class, "list"), SIGN_IN),
            Map.entry(key(SignInProviderController.class, "start"), SIGN_IN),
            Map.entry(key(SignInProviderController.class, "startInvitation"), SIGN_IN),
            Map.entry(key(SignInProviderController.class, "callback"), SIGN_IN),
            Map.entry(key(SetupController.class, "status"), SETUP),
            Map.entry(key(SetupController.class, "run"), SETUP),
            Map.entry(key(OwnAccountController.class, "get"), CREDENTIALS),
            Map.entry(key(OwnAccountController.class, "change"), CREDENTIALS),
            Map.entry(key(OwnAccountController.class, "changePassword"), CREDENTIALS),
            Map.entry(key(EmailChangeController.class, "pending"), CREDENTIALS),
            Map.entry(key(EmailChangeController.class, "request"), CREDENTIALS),
            Map.entry(key(EmailChangeController.class, "cancel"), CREDENTIALS),
            Map.entry(key(EmailChangeController.class, "confirm"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "overview"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "startTotp"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "enableTotp"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "removeTotp"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "renewRecoveryCodes"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "passkeyOptions"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "addPasskey"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "renamePasskey"), CREDENTIALS),
            Map.entry(key(SecondFactorController.class, "removePasskey"), CREDENTIALS),
            Map.entry(key(OwnIdentityController.class, "list"), CREDENTIALS),
            Map.entry(key(OwnIdentityController.class, "connect"), CREDENTIALS),
            Map.entry(key(OwnIdentityController.class, "disconnect"), CREDENTIALS),
            Map.entry(key(SecurityEventController.class, "own"), CREDENTIALS),
            Map.entry(key(SecurityEventController.class, "all"), ADMINISTRATION),
            Map.entry(key(AccountAdminController.class, "list"), ADMINISTRATION),
            Map.entry(key(AccountAdminController.class, "get"), ADMINISTRATION),
            Map.entry(key(AccountAdminController.class, "change"), ADMINISTRATION),
            Map.entry(key(AccountAdminController.class, "create"), ADMINISTRATION),
            Map.entry(key(AccountAdminController.class, "renewSetUpLink"), ADMINISTRATION),
            Map.entry(key(AccountAdminController.class, "makeResetLink"), ADMINISTRATION),
            Map.entry(key(AccountAdminController.class, "changeEmail"), ADMINISTRATION),
            Map.entry(key(ProviderAdminController.class, "list"), ADMINISTRATION),
            Map.entry(key(ProviderAdminController.class, "presets"), ADMINISTRATION),
            Map.entry(key(ProviderAdminController.class, "get"), ADMINISTRATION),
            Map.entry(key(ProviderAdminController.class, "create"), ADMINISTRATION),
            Map.entry(key(ProviderAdminController.class, "change"), ADMINISTRATION),
            Map.entry(key(ProviderAdminController.class, "delete"), ADMINISTRATION),
            Map.entry(key(InstanceSettingsController.class, "get"), ADMINISTRATION),
            Map.entry(key(InstanceSettingsController.class, "change"), ADMINISTRATION),
            Map.entry(key(MailCheckController.class, "read"), ADMINISTRATION),
            Map.entry(key(MailCheckController.class, "test"), ADMINISTRATION),
            Map.entry(key(DefaultProjectController.class, "read"), ADMINISTRATION),
            Map.entry(key(DefaultProjectController.class, "choose"), ADMINISTRATION),
            Map.entry(key(DefaultProjectController.class, "clear"), ADMINISTRATION),
            Map.entry(key(InvitationController.class, "list"), ADMINISTRATION),
            Map.entry(key(InvitationController.class, "invite"), ADMINISTRATION),
            Map.entry(key(InvitationController.class, "withdraw"), ADMINISTRATION),
            Map.entry(key(AgentTokenController.class, "list"), TOKENS),
            Map.entry(key(AgentTokenController.class, "create"), TOKENS),
            Map.entry(key(AgentTokenController.class, "revoke"), TOKENS),
            Map.entry(key(FeedController.class, "project"), FEEDS),
            Map.entry(key(FeedController.class, "proposal"), FEEDS),
            Map.entry(key(FeedController.class, "keyedProject"), FEEDS),
            Map.entry(key(FeedController.class, "keyedProposal"), FEEDS),
            Map.entry(key(FeedController.class, "basicProject"), FEEDS),
            Map.entry(key(FeedController.class, "basicProposal"), FEEDS),
            Map.entry(key(UnsubscribeController.class, "page"), UNSUBSCRIBE),
            Map.entry(key(UnsubscribeController.class, "unsubscribe"), UNSUBSCRIBE),
            Map.entry(key(NotificationSettingsController.class, "regenerate"), FEED_KEY),
            Map.entry(key(ProjectInvitationController.class, "invite"), INVITE));

    /**
     * The tools by controller and method name.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, Entry> BY_METHOD = TOOLS.stream()
            .collect(Collectors.toUnmodifiableMap(entry -> key(entry.controller(), entry.method()), entry -> entry));

    /**
     * Holds the catalog only.
     *
     * @throws AssertionError always
     */
    private AgentToolCatalog() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns the tools.
     *
     * @return the tools, in the order a client lists them
     */
    @NotNull
    @Unmodifiable
    public static List<Entry> tools() {
        return TOOLS;
    }

    /**
     * Returns the tool that runs a controller method.
     *
     * @param method the controller method
     * @return the tool, or empty if the method has none
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @NotNull
    public static Optional<Entry> toolFor(@NotNull final Method method) {
        Objects.requireNonNull(method, "method");
        return Optional.ofNullable(BY_METHOD.get(key(method.getDeclaringClass(), method.getName())));
    }

    /**
     * Returns why a controller method has no tool.
     *
     * @param method the controller method
     * @return the reason, or empty if none is recorded
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @NotNull
    public static Optional<String> exclusionFor(@NotNull final Method method) {
        Objects.requireNonNull(method, "method");
        return Optional.ofNullable(EXCLUDED.get(key(method.getDeclaringClass(), method.getName())));
    }

    /**
     * Returns the controller methods without a tool, for the test that holds every one of them to a real endpoint.
     *
     * @return the keys, each the controller's class name and the method name joined by {@code #}
     */
    @NotNull
    @Unmodifiable
    static Set<String> excludedMethods() {
        return EXCLUDED.keySet();
    }

    /**
     * Returns the key of a controller method.
     *
     * @param controller the controller class
     * @param method     the method name
     * @return the key
     */
    @NotNull
    private static String key(@NotNull final Class<?> controller, @NotNull final String method) {
        return controller.getName() + "#" + method;
    }

    /**
     * What a tool does to the data, beyond what its HTTP method says. It decides the scope a token needs, the
     * sentence that ends the description and the hints a client reads before it asks the person.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Effect {

        /**
         * As the HTTP method says: a {@code GET} reads, every other method changes data, and only a {@code DELETE}
         * destroys.
         */
        BY_METHOD,

        /**
         * Computes an answer from what it is sent and saves nothing, although its REST operation is a {@code POST};
         * a token for reading may call it.
         */
        READS,

        /**
         * Changes data in a way a client should confirm with the person first: it takes something away from
         * others, moves many entries at once or cannot be taken back with one call.
         */
        DESTRUCTIVE
    }

    /**
     * One tool: its name, the controller method it runs, what a model should know beyond the operation's own
     * description, and what it does to the data.
     *
     * @param name       the tool's name
     * @param controller the controller class
     * @param method     the name of the controller method
     * @param guidance   what a model should know first, or {@code null}
     * @param effect     what the tool does to the data
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull String name, @NotNull Class<?> controller, @NotNull String method,
                        @Nullable String guidance, @NotNull Effect effect) {

        /**
         * Checks the components.
         *
         * @param name       the tool's name
         * @param controller the controller class
         * @param method     the name of the controller method
         * @param guidance   what a model should know first, or {@code null}
         * @param effect     what the tool does to the data
         * @throws NullPointerException if a required component is {@code null}
         */
        public Entry {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(controller, "controller");
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(effect, "effect");
        }

        /**
         * Creates an entry whose effect follows its HTTP method.
         *
         * @param name       the tool's name
         * @param controller the controller class
         * @param method     the name of the controller method
         * @param guidance   what a model should know first, or {@code null}
         * @throws NullPointerException if a required component is {@code null}
         */
        public Entry(@NotNull final String name, @NotNull final Class<?> controller, @NotNull final String method,
                     @Nullable final String guidance) {
            this(name, controller, method, guidance, Effect.BY_METHOD);
        }
    }
}
