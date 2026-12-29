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

package de.splatgames.aether.proposals.server.platform.web;

import java.net.URI;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The typed problems of the API: each names, in the problem document's {@code type}, why a request conflicts with the
 * server's state, so a client can react without parsing the detail sentence.
 *
 * <p>Every type is a URN {@code urn:aether-proposals:problem:<name>}. The names are part of the protocol the browser
 * application relies on; a name never changes once released, and a new kind of problem gets a new constant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ApiException#conflict(ProblemType, String)
 */
public enum ProblemType {

    /**
     * The version a change was based on is outdated: someone else changed the resource since. The client re-reads,
     * shows the other change and lets the person decide; it never overwrites what they have not seen.
     */
    VERSION_CONFLICT("version-conflict", "Version conflict"),

    /**
     * A project key is taken; the client picks another key.
     */
    PROJECT_KEY_TAKEN("project-key-taken", "Project key taken"),

    /**
     * The project is archived: it is read only until its owner takes it out of the archive.
     */
    PROJECT_ARCHIVED("project-archived", "Project archived"),

    /**
     * A confirmation does not match what it must repeat, such as the key typed to delete a project; nothing changed.
     */
    CONFIRMATION_MISMATCH("confirmation-mismatch", "Confirmation does not match"),

    /**
     * No active account has the username or e-mail address given, for example when adding a member to a project.
     */
    ACCOUNT_UNKNOWN("account-unknown", "Unknown account"),

    /**
     * A template definition, or a step from one template version to the next, breaks the template rules; the
     * {@code problems} member lists every broken rule.
     */
    TEMPLATE_INVALID("template-invalid", "Invalid template"),

    /**
     * A new template version would drop a state that proposals are in; the {@code states} member names the states.
     * The client renames the state in the new version or moves the proposals first.
     */
    STATE_IN_USE("state-in-use", "State in use"),

    /**
     * A new template version changes the type or choices of header fields so that values in proposals' drafts no
     * longer fit, and no change says what happens to them; the {@code fields} member names the fields and the
     * {@code proposals} member the proposals. The client adds a {@code retire-invalid-values} change per field, which
     * moves those values to the proposals' retired part, or fixes the drafts first.
     */
    VALUES_INVALIDATED("values-invalidated", "Values invalidated"),

    /**
     * The project's template changed since the client read the text it sends; the client reloads the draft, which
     * comes in the new template's shape, and applies the change again.
     */
    TEMPLATE_CHANGED("template-changed", "Template changed"),

    /**
     * A proposal text breaks the template's rules (unknown section, value too long, wrong field value); the
     * {@code problems} member lists every broken rule.
     */
    CONTENT_INVALID("content-invalid", "Invalid proposal text"),

    /**
     * The person is neither an author of the proposal nor the owner of the project, so they may not change its text.
     */
    NOT_A_WRITER("not-a-writer", "Not an author"),

    /**
     * The proposal's state only takes amendments, and a new version needs a message that says what it amends.
     */
    MESSAGE_REQUIRED("message-required", "Message required"),

    /**
     * The proposal's state freezes its text: the draft cannot be edited and no version published.
     */
    TEXT_FROZEN("text-frozen", "Text frozen"),

    /**
     * The draft equals the newest published version, so publishing would add an empty version.
     */
    NOTHING_TO_PUBLISH("nothing-to-publish", "Nothing to publish"),

    /**
     * The proposal is no longer in the state the client saw; the {@code state} member names the current one. The
     * client reloads and decides again.
     */
    STATE_CHANGED("state-changed", "State changed"),

    /**
     * The template's rules refuse the state change; the {@code refusals} member lists every reason with what to do.
     */
    TRANSITION_REFUSED("transition-refused", "State change refused"),

    /**
     * The target state is a decided or final one, which a proposal reaches only by a decision: the client posts it to
     * the {@code decisions} link of the proposal, which records the reason and answers every open concern.
     */
    DECISION_REQUIRED("decision-required", "Decision required"),

    /**
     * A position can only be taken or withdrawn on the newest published version; the {@code newest} member names it.
     */
    NOT_NEWEST_VERSION("not-newest-version", "Not the newest version"),

    /**
     * An author of a proposal tried to take a position on it; its authors speak through the text and the
     * discussion. A position held from before its holder joined the authors can still be changed or withdrawn.
     */
    OWN_PROPOSAL("own-proposal", "Own proposal"),

    /**
     * The same state change was already asked for and the proposal has not moved since; the {@code asked} member
     * holds the trail number of the open ask.
     */
    ASK_OPEN("ask-open", "Already asked"),

    /**
     * No ask for the named state change is open: it was answered by a move or a decline, or never made; the
     * {@code state} member names the state the proposal is in.
     */
    ASK_NOT_OPEN("ask-not-open", "No open ask"),

    /**
     * A section of a proposal is longer than allowed; the {@code sections} member names the sections and the
     * {@code limit} member gives the most characters a section holds.
     */
    SECTION_TOO_LONG("section-too-long", "Section too long"),

    /**
     * The request body is larger than the server reads; the {@code limit} member gives the most bytes it accepts.
     */
    BODY_TOO_LARGE("body-too-large", "Request body too large"),

    /**
     * The request body leaves out a value the endpoint needs, or holds {@code null} where a value belongs; the
     * {@code missing} member lists them as paths such as {@code sections}, {@code fields.target} or
     * {@code deciders[2]}. Nothing was changed: a missing value is never read as empty.
     */
    MISSING_VALUE("missing-value", "Missing value"),

    /**
     * The instance has its first administrator already; the client goes to the sign-in instead of the setup.
     */
    SETUP_DONE("setup-done", "Already set up"),

    /**
     * The username is taken by another account; the client asks for another one.
     */
    USERNAME_TAKEN("username-taken", "Username taken"),

    /**
     * The e-mail address belongs to another account.
     */
    EMAIL_TAKEN("email-taken", "Address taken"),

    /**
     * The change would leave the instance without an active administrator.
     */
    LAST_ADMINISTRATOR("last-administrator", "Last administrator"),

    /**
     * The current password sent to confirm a change is wrong.
     */
    WRONG_PASSWORD("wrong-password", "Wrong password"),

    /**
     * A sensitive change needs the person to confirm it is them first, at {@code POST /api/v1/session/confirmation},
     * because the sign-in or the last confirmation is too long ago.
     */
    CONFIRMATION_REQUIRED("confirmation-required", "Confirmation required"),

    /**
     * The change would leave the account without any way to sign in.
     */
    LAST_SIGN_IN_METHOD("last-sign-in-method", "Last sign-in method"),

    /**
     * The account's second factor is a passkey, but the server cannot check passkeys now, because the instance has no
     * public address; the sign-in is refused rather than finished without its second step.
     */
    PASSKEYS_UNAVAILABLE("passkeys-unavailable", "Passkeys unavailable"),

    /**
     * A sign-in waited too long for its second step, or the account changed meanwhile; the client starts the sign-in
     * again.
     */
    SIGN_IN_EXPIRED("sign-in-expired", "Sign-in expired"),

    /**
     * The instance takes no new accounts this way: registration is closed, or open only to invitations.
     */
    REGISTRATION_CLOSED("registration-closed", "Registration closed"),

    /**
     * The instance cannot send e-mail, which the request needs.
     */
    MAIL_UNAVAILABLE("mail-unavailable", "E-mail unavailable"),

    /**
     * The request needs the instance's public address, which no administrator has set.
     */
    PUBLIC_ADDRESS_MISSING("public-address-missing", "Public address missing"),

    /**
     * A confirmation or invitation link is not known here: mistyped, cut off, or replaced by a newer one.
     */
    LINK_UNKNOWN("link-unknown", "Unknown link"),

    /**
     * A confirmation or invitation link was used already; each works once.
     */
    LINK_USED("link-used", "Link used"),

    /**
     * A confirmation or invitation link has expired or was withdrawn.
     */
    LINK_EXPIRED("link-expired", "Link expired"),

    /**
     * The account has no way to sign in yet (no password, passkey or provider); until it sets one, only that is
     * allowed.
     */
    SIGN_IN_METHOD_REQUIRED("sign-in-method-required", "Sign-in method required"),

    /**
     * The instance requires a second factor of this account, which has none yet; until it sets one up, only that is
     * allowed.
     */
    SECOND_FACTOR_REQUIRED("second-factor-required", "Second factor required"),

    /**
     * An uploaded archive is not read: it is no zip archive, holds a path that leaves it or a file twice, or unpacks
     * to more than allowed. Nothing was imported.
     */
    ARCHIVE_INVALID("archive-invalid", "Archive not readable"),

    /**
     * Files of an import cannot be read into proposals; the {@code report} member gives the outcome and reason for
     * every file. Nothing was imported.
     */
    IMPORT_REFUSED("import-refused", "Import refused"),

    /**
     * Proposals of an import changed both in their files and on the server since the last import; the {@code report}
     * member names them. Nothing was imported or overwritten.
     */
    IMPORT_CONFLICT("import-conflict", "Import conflict"),

    /**
     * An exchange format does not fit the project's template; the {@code problems} member lists what to change.
     */
    EXCHANGE_FORMAT_INVALID("exchange-format-invalid", "Invalid exchange format"),

    /**
     * The discussion is closed: its template closes a proposal's discussion once a decision is posted, so it takes no
     * new posts until a new review round opens it again. Everything written stays readable.
     */
    DISCUSSION_CLOSED("discussion-closed", "Discussion closed"),

    /**
     * The topic was already promoted to a proposal; the {@code proposal} member names its number. A topic becomes at
     * most one proposal.
     */
    ALREADY_PROMOTED("already-promoted", "Already promoted"),

    /**
     * The quoted passage is not in the named section of the named version; the client quotes the text as that version
     * holds it.
     */
    QUOTE_NOT_FOUND("quote-not-found", "Quote not found"),

    /**
     * The proposal exists but has no published version with the named number; the client reads the proposal for
     * its newest version and asks for one up to that.
     */
    VERSION_NOT_FOUND("version-not-found", "Version not found"),

    /**
     * A decision leaves open concerns unanswered; the {@code posts} member lists the numbers of their posts. Every
     * concern open at the moment of the decision is answered in it, by the decider or by an author's mark that a
     * version answers it.
     */
    CONCERNS_UNANSWERED("concerns-unanswered", "Concerns unanswered"),

    /**
     * The post is hidden by a moderator; it can be restored, but not edited or acted on while hidden.
     */
    POST_HIDDEN("post-hidden", "Post hidden"),

    /**
     * Only the person who wrote the post (or raised the concern) may do this, or an agent acting for them.
     */
    NOT_THE_AUTHOR("not-the-author", "Not the author"),

    /**
     * The proposal is not in a state of kind review, so no review round can be opened or changed now.
     */
    NOT_IN_REVIEW("not-in-review", "Not in review"),

    /**
     * The agent token is missing, unknown, revoked or expired, or its person can no longer sign in; the agent needs
     * a new token from its person.
     */
    AGENT_TOKEN_INVALID("agent-token-invalid", "Agent token invalid"),

    /**
     * The agent token may only read; a change needs a token its person created with the write scope.
     */
    AGENT_READ_ONLY("agent-read-only", "Read-only agent token"),

    /**
     * The person already has a token of this name that is not revoked; names tell agents apart in the trail.
     */
    AGENT_TOKEN_NAME_TAKEN("agent-token-name-taken", "Agent token name taken"),

    /**
     * A search query names an unknown key, gives a key no value or a value of the wrong form, or is too long; the
     * document names the key at fault, if one is, and where in the query the fault lies.
     */
    QUERY_INVALID("query-invalid", "Invalid search query"),

    /**
     * The person already has a saved view of this name in the project; names tell views apart.
     */
    VIEW_NAME_TAKEN("view-name-taken", "View name taken"),

    /**
     * The person has as many saved views in the project as one may have.
     */
    VIEW_LIMIT_REACHED("view-limit-reached", "View limit reached");

    /**
     * The part every type URI starts with.
     */
    @NotNull
    private static final String PREFIX = "urn:aether-proposals:problem:";

    /**
     * The name after {@link #PREFIX}.
     */
    @NotNull
    private final String suffix;

    /**
     * The problem document's title.
     */
    @NotNull
    private final String title;

    /**
     * Creates a constant.
     *
     * @param suffix the name after {@link #PREFIX}
     * @param title  the problem document's title
     */
    ProblemType(@NotNull final String suffix, @NotNull final String title) {
        this.suffix = Objects.requireNonNull(suffix, "suffix");
        this.title = Objects.requireNonNull(title, "title");
    }

    /**
     * Returns the type URI the problem document carries.
     *
     * @return for example {@code urn:aether-proposals:problem:version-conflict}
     */
    @NotNull
    public URI uri() {
        return URI.create(PREFIX + this.suffix);
    }

    /**
     * Returns the short summary of the kind of problem, the same for every occurrence.
     *
     * @return for example {@code Version conflict}
     */
    @NotNull
    public String title() {
        return this.title;
    }
}
