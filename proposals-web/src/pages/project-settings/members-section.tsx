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

/**
 * The members of a project: who reads it and who writes in it, added by username or e-mail, and the people invited
 * into it who have not signed up yet.
 *
 * @packageDocumentation
 */

import { MailX, Send, UserMinus } from "lucide-react";
import { useCallback, useEffect, useMemo, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ApiError, type ApiClient } from "@/api/client.ts";
import { settingsOf, type Invitation, type SentInvitation, type SetUpLink } from "@/api/settings.ts";
import type { Member, MemberRole, SettingsClient, Visibility } from "@/api/settings-client.ts";
import { Link } from "@/app/router.tsx";
import { formatMoment } from "@/lib/time.ts";
import { Labeled, Problems, SELECT, Saved, SectionFrame } from "@/pages/project-settings/settings-ui.tsx";
import { ConfirmationDeclined, ShownOnce, useRecentConfirmation } from "@/pages/settings/settings-kit.tsx";
import { Button } from "@/ui/button.tsx";
import { FIELD, TEXT_LINK } from "@/ui/plain-page.tsx";
import { Toast } from "@/ui/toast.tsx";

/** The props of {@link MembersSection}. */
export interface MembersSectionProps {
  /** The project management client. */
  readonly client: SettingsClient;
  /** The project key. */
  readonly project: string;
  /** The owner, who is the signed-in person here, and whether they administer the instance, so they can invite. */
  readonly owner: { readonly id: string; readonly displayName: string; readonly administrator?: boolean } | null;
  /** Who can read the project, which decides what the roles mean. */
  readonly visibility: Visibility;
  /**
   * The server's client, given only when the viewer administers the instance: it lets them create the account of a
   * person who has none yet and add it at once, or invite the person into the project by e-mail.
   */
  readonly instance?: ApiClient;
}

/**
 * The members section.
 *
 * @param props - the client and the project
 * @returns the section
 */
export function MembersSection({ client, project, owner, visibility, instance }: MembersSectionProps): ReactElement {
  const { t, i18n } = useTranslation();
  const [members, setMembers] = useState<readonly Member[] | null>(null);
  const [login, setLogin] = useState("");
  const [role, setRole] = useState<MemberRole>("member");
  const [error, setError] = useState<unknown>(null);
  const [saved, setSaved] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [removed, setRemoved] = useState<Member | null>(null);
  const [made, setMade] = useState<SetUpLink | null>(null);
  const [invited, setInvited] = useState<readonly Invitation[] | null>(null);
  const [link, setLink] = useState<SentInvitation | null>(null);
  const forget = useCallback(() => setRemoved(null), []);

  useEffect(() => {
    let live = true;
    client.members(project).then(
      (found) => {
        if (live) setMembers(found);
      },
      (failure: unknown) => {
        if (live) setError(failure);
      },
    );
    client.invitations(project).then(
      (found) => {
        if (live) setInvited(found);
      },
      (failure: unknown) => {
        if (live) setError(failure);
      },
    );
    return () => {
      live = false;
    };
  }, [client, project]);

  const nameOf = (member: Member) => member.displayName ?? member.username ?? t("members.gone");
  const act = <Result,>(call: Promise<Result>, apply: (result: Result) => void, done: string | ((result: Result) => string)) => {
    setBusy(true);
    setError(null);
    setSaved(null);
    call.then(
      (result) => {
        setBusy(false);
        apply(result);
        const text = typeof done === "function" ? done(result) : done;
        setSaved(text === "" ? null : text);
      },
      (failure: unknown) => {
        setBusy(false);
        if (!(failure instanceof ConfirmationDeclined)) setError(failure);
      },
    );
  };
  const add = (event: FormEvent) => {
    event.preventDefault();
    if (login.trim() === "") return;
    act(
      client.addMember(project, login.trim(), role),
      (member) => {
        setMembers((list) => [...(list ?? []).filter((item) => item.person !== member.person), member]);
        setLogin("");
      },
      (member) => t("members.added", { name: nameOf(member) }),
    );
  };
  const created = (link: SetUpLink, member: Member) => {
    setMembers((list) => [...(list ?? []).filter((item) => item.person !== member.person), member]);
    setMade(link);
    setLogin("");
    setError(null);
    setSaved(t("members.created", { name: nameOf(member) }));
  };
  const sentText = (letter: SentInvitation) =>
    t(`members.${letter.mailed ? "invitationMailed" : "invitationNotMailed"}_${letter.invitation.project?.role ?? "member"}`, {
      email: letter.invitation.email,
    });
  const keep = (letter: SentInvitation) => {
    const { invitation } = letter;
    setInvited((list) => [invitation, ...(list ?? []).filter((item) => item.id !== invitation.id && item.email !== invitation.email)]);
    setLink(letter.link === null || letter.link === "" ? null : letter);
  };
  const sent = (letter: SentInvitation) => {
    keep(letter);
    setLogin("");
    setError(null);
    setSaved(sentText(letter));
  };
  const withdraw = (invitation: Invitation, guard: Guard = (run) => run()) =>
    act(
      guard(() => client.withdrawInvitation(project, invitation.id)),
      () => setInvited((list) => (list ?? []).filter((item) => item.id !== invitation.id)),
      t("members.invitationWithdrawn", { email: invitation.email }),
    );
  const resend = (invitation: Invitation, guard: Guard) =>
    act(guard(() => client.invite(project, invitation.email, invitation.project?.role ?? "member")), keep, sentText);
  const unknown = error instanceof ApiError && error.problem === "account-unknown";

  return (
    <SectionFrame title={t("projectSettings.section_members")} lead={t("members.lead")}>
      <form onSubmit={add} className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_10rem_auto] sm:items-end" noValidate>
        <Labeled label={t("members.login")} hint={t("members.loginHint")}>
          {(id, hint) => (
            <input
              id={id}
              aria-describedby={hint}
              className={FIELD}
              value={login}
              autoComplete="off"
              spellCheck={false}
              onChange={(event) => setLogin(event.target.value)}
            />
          )}
        </Labeled>
        <Labeled label={t("members.role")}>
          {(id) => (
            <select id={id} className={SELECT} value={role} onChange={(event) => setRole(event.target.value as MemberRole)}>
              <option value="member">{t("members.role_member")}</option>
              <option value="reader">{t("members.role_reader")}</option>
            </select>
          )}
        </Labeled>
        <Button type="submit" variant="primary" disabled={busy || login.trim() === ""} className="h-10 sm:mb-[22px]">
          {t("members.add")}
        </Button>
      </form>
      <p className="-mt-2 text-caption text-text-secondary">{t(`members.rolesExplained_${visibility}`)}</p>
      {unknown && instance !== undefined && login.trim() !== "" ? (
        <CreateAndAdd instance={instance} client={client} project={project} login={login.trim()} role={role} onDone={created} onInvited={sent} />
      ) : (
        <>
          <Problems error={error} />
          {unknown ? <InviteInstead login={login.trim()} administrator={owner?.administrator === true} /> : null}
        </>
      )}
      <Saved text={saved} />
      {made === null ? null : (
        <ShownOnce
          label={t("admin.setUpLinkFor", { name: made.account.displayName })}
          values={[made.link]}
          hint={t(made.mailed ? "members.linkMailed" : "members.linkNotMailed", { name: made.account.displayName })}
          onDone={() => setMade(null)}
        />
      )}
      {link === null || link.link === null ? null : (
        <ShownOnce
          label={t("members.invitationLinkFor", { email: link.invitation.email })}
          values={[link.link]}
          hint={t("members.invitationLinkHint", { until: formatMoment(link.invitation.expiresAt, i18n.language) })}
          onDone={() => setLink(null)}
        />
      )}
      <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
        {owner === null ? null : (
          <li className="flex min-h-14 items-center gap-3 px-3 py-2">
            <span className="min-w-0 flex-1">
              <span className="block truncate text-ui font-semibold">{owner.displayName}</span>
              <span className="block text-caption text-text-secondary">{t("members.you")}</span>
            </span>
            <span className="text-ui text-text-secondary">{t("members.owner")}</span>
          </li>
        )}
        {members === null ? (
          <li className="px-3 py-3 text-ui text-text-secondary">{t("members.loading")}</li>
        ) : members.length === 0 ? (
          <li className="px-3 py-3 text-ui text-text-secondary">{t("members.empty")}</li>
        ) : (
          members.map((member) => (
            <li key={member.person} className="flex min-h-14 flex-wrap items-center gap-3 px-3 py-2">
              <span className="min-w-0 flex-1">
                <span className="block truncate text-ui font-semibold">{nameOf(member)}</span>
                {member.username === null ? null : <span className="block truncate text-caption text-text-secondary">@{member.username}</span>}
              </span>
              <select
                aria-label={t("members.roleOf", { name: nameOf(member) })}
                className={`${SELECT} h-9 w-auto`}
                value={member.role}
                disabled={busy}
                onChange={(event) => {
                  const next = event.target.value as MemberRole;
                  act(
                    client.changeRole(project, member.person, next),
                    (changed) => setMembers((list) => (list ?? []).map((item) => (item.person === changed.person ? changed : item))),
                    (changed) => t(`members.roleChanged_${changed.role}`, { name: nameOf(changed) }),
                  );
                }}
              >
                <option value="member">{t("members.role_member")}</option>
                <option value="reader">{t("members.role_reader")}</option>
              </select>
              <Button
                variant="ghost"
                disabled={busy}
                aria-label={t("members.removeNamed", { name: nameOf(member) })}
                onClick={() =>
                  act(
                    client.removeMember(project, member.person),
                    () => {
                      setMembers((list) => (list ?? []).filter((item) => item.person !== member.person));
                      setRemoved(member);
                    },
                    "",
                  )
                }
              >
                <UserMinus className="size-4" aria-hidden="true" />
                <span className="max-sm:sr-only">{t("members.remove")}</span>
              </Button>
            </li>
          ))
        )}
      </ul>
      {invited === null || invited.length === 0 ? null : instance === undefined ? (
        <OpenInvitations invitations={invited} busy={busy} onWithdraw={(invitation) => withdraw(invitation)} />
      ) : (
        <GuardedInvitations instance={instance} invitations={invited} busy={busy} onWithdraw={withdraw} onResend={resend} />
      )}
      {removed === null ? null : (
        <Toast
          message={t("members.removed", { name: nameOf(removed) })}
          actionLabel={removed.username === null ? null : t("settings.undo")}
          onAction={() => {
            const back = removed;
            setRemoved(null);
            if (back.username === null) return;
            act(
              client.addMember(project, back.username, back.role),
              (member) => setMembers((list) => [...(list ?? []).filter((item) => item.person !== member.person), member]),
              t("members.restored", { name: nameOf(back) }),
            );
          }}
          dismissLabel={t("settings.dismiss")}
          onDismiss={forget}
        />
      )}
    </SectionFrame>
  );
}

/** Runs a change, asking for a fresh confirmation first when the server wants one. */
type Guard = <Result>(run: () => Promise<Result>) => Promise<Result>;

/**
 * The people invited into the project who have not signed up yet: the address, the role they get, when and by whom it
 * went out, and how long its link works. The owner can withdraw an invitation; resending it takes an administrator of
 * the instance, so the button appears only where `onResend` is given.
 *
 * @param props - the open invitations, whether a change is running, and what withdrawing and resending do
 * @returns the list
 */
function OpenInvitations({
  invitations,
  busy,
  onWithdraw,
  onResend,
}: {
  readonly invitations: readonly Invitation[];
  readonly busy: boolean;
  readonly onWithdraw: (invitation: Invitation) => void;
  readonly onResend?: (invitation: Invitation) => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  return (
    <section aria-labelledby="members-invited" className="flex flex-col gap-2">
      <h3 id="members-invited" className="text-ui font-semibold">
        {t("members.invitedTitle")}
      </h3>
      <ul className="flex flex-col divide-y divide-border rounded-[12px] border border-border">
        {invitations.map((invitation) => {
          const role = t(`members.role_${invitation.project?.role ?? "member"}`);
          const when = formatMoment(invitation.createdAt, i18n.language);
          return (
            <li key={invitation.id} className="flex min-h-14 flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2">
              <span className="min-w-0 flex-1">
                <span className="block truncate text-ui font-semibold">{invitation.email}</span>
                <span className="block text-caption text-text-secondary text-pretty">
                  {invitation.createdByName === null
                    ? t("members.invitedLine", { role, when })
                    : t("members.invitedLineBy", { role, when, name: invitation.createdByName })}{" "}
                  {t("members.invitedUntil", { until: formatMoment(invitation.expiresAt, i18n.language) })}
                </span>
              </span>
              {onResend === undefined ? null : (
                <Button variant="ghost" disabled={busy} aria-label={t("members.resendNamed", { email: invitation.email })} onClick={() => onResend(invitation)}>
                  <Send className="size-4" aria-hidden="true" />
                  <span className="max-sm:sr-only">{t("members.resend")}</span>
                </Button>
              )}
              <Button variant="ghost" disabled={busy} aria-label={t("members.withdrawNamed", { email: invitation.email })} onClick={() => onWithdraw(invitation)}>
                <MailX className="size-4" aria-hidden="true" />
                <span className="max-sm:sr-only">{t("members.withdraw")}</span>
              </Button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/**
 * The open invitations for an administrator of the instance, who may also resend them: both changes go through the
 * fresh confirmation the server asks for.
 *
 * @param props - the server's client, the open invitations, whether a change is running, and what the buttons do
 * @returns the list and the confirmation dialog
 */
function GuardedInvitations({
  instance,
  invitations,
  busy,
  onWithdraw,
  onResend,
}: {
  readonly instance: ApiClient;
  readonly invitations: readonly Invitation[];
  readonly busy: boolean;
  readonly onWithdraw: (invitation: Invitation, guard: Guard) => void;
  readonly onResend: (invitation: Invitation, guard: Guard) => void;
}): ReactElement {
  const settings = useMemo(() => settingsOf(instance), [instance]);
  const { guard, dialog } = useRecentConfirmation(settings);
  return (
    <>
      <OpenInvitations invitations={invitations} busy={busy} onWithdraw={(invitation) => onWithdraw(invitation, guard)} onResend={(invitation) => onResend(invitation, guard)} />
      {dialog}
    </>
  );
}

/**
 * Suggests a username from what was typed: the part before the at sign of an address, in the letters a username allows.
 *
 * @param login - what was typed into the members field
 * @returns the suggestion, possibly empty
 */
export function usernameFrom(login: string): string {
  const base = login.includes("@") ? login.slice(0, login.indexOf("@")) : login;
  return base
    .toLowerCase()
    .replace(/[^a-z0-9._-]+/gu, "")
    .replace(/^[^a-z0-9]+/u, "")
    .slice(0, 32);
}

/**
 * For an instance administrator who typed someone without an account: creates the account with a set-up link and
 * adds it to the project in the chosen role, in one step. Creating an account needs a recent confirmation, which the
 * same dialog as everywhere else asks for. Inviting by e-mail stays offered for a person who should pick their own
 * username: the invitation brings them into this project with the chosen role once they sign up.
 *
 * @param props - the server's client, the project, what was typed, the role, what happens once the person is in, and
 *   what happens once an invitation went out
 * @returns the form
 */
function CreateAndAdd({
  instance,
  client,
  project,
  login,
  role,
  onDone,
  onInvited,
}: {
  readonly instance: ApiClient;
  readonly client: SettingsClient;
  readonly project: string;
  readonly login: string;
  readonly role: MemberRole;
  readonly onDone: (link: SetUpLink, member: Member) => void;
  readonly onInvited: (sent: SentInvitation) => void;
}): ReactElement {
  const { t } = useTranslation();
  const settings = useMemo(() => settingsOf(instance), [instance]);
  const { guard, dialog } = useRecentConfirmation(settings);
  const typedAddress = login.includes("@");
  const [username, setUsername] = useState(() => usernameFrom(login));
  const [email, setEmail] = useState(() => (typedAddress ? login : ""));
  const [displayName, setDisplayName] = useState("");
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);

  const invite = () => {
    setBusy(true);
    setFailure(null);
    guard(() => client.invite(project, email.trim(), role)).then(
      (sent) => {
        setBusy(false);
        onInvited(sent);
      },
      (refused: unknown) => {
        setBusy(false);
        if (refused instanceof ConfirmationDeclined) return;
        setFailure(refused);
      },
    );
  };

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setFailure(null);
    guard(() =>
      settings.createAccount({
        username: username.trim(),
        displayName: displayName.trim() === "" ? username.trim() : displayName.trim(),
        email: email.trim(),
        role: "MEMBER",
      }),
    )
      .then((link) => client.addMember(project, link.account.username, role).then((member) => ({ link, member })))
      .then(
        ({ link, member }) => {
          setBusy(false);
          onDone(link, member);
        },
        (refused: unknown) => {
          setBusy(false);
          if (refused instanceof ConfirmationDeclined) return;
          setFailure(refused);
        },
      );
  };

  // The confirmation dialog brings its own form, so it stays beside this one, never inside it.
  return (
    <>
      <form onSubmit={submit} className="flex flex-col gap-3 rounded-[12px] border border-border bg-card/70 p-3" noValidate>
        <p className="text-ui text-pretty">{t("members.createLead", { login })}</p>
        <div className="grid gap-3 sm:grid-cols-3">
          <Labeled label={t("admin.displayName")}>
            {(id) => <input id={id} className={FIELD} value={displayName} autoComplete="off" onChange={(event) => setDisplayName(event.target.value)} />}
          </Labeled>
          <Labeled label={t("admin.username")}>
            {(id) => (
              <input
                id={id}
                className={FIELD}
                value={username}
                autoComplete="off"
                spellCheck={false}
                onChange={(event) => setUsername(event.target.value.toLowerCase())}
              />
            )}
          </Labeled>
          <Labeled label={t("admin.email")} hint={t("members.createEmailHint")}>
            {(id, hint) => (
              <input
                id={id}
                aria-describedby={hint}
                type="email"
                className={FIELD}
                value={email}
                autoComplete="off"
                spellCheck={false}
                onChange={(event) => setEmail(event.target.value)}
              />
            )}
          </Labeled>
        </div>
        <Problems error={failure} />
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" variant="primary" disabled={busy || username.trim() === "" || email.trim() === ""}>
            {t("members.createAndAdd")}
          </Button>
          <span className="text-ui text-text-secondary">{t("members.inviteInstead")}</span>
          <Button disabled={busy || !email.includes("@")} onClick={invite}>
            <Send className="size-4" aria-hidden="true" />
            {t(`members.inviteAs_${role}`)}
          </Button>
        </div>
      </form>
      {dialog}
    </>
  );
}

/**
 * The next step when the person to add has no account yet: an administrator gets the invitation form, with the address
 * filled in when one was typed; anyone else learns whom to ask.
 *
 * @param props - what was typed, and whether the viewer administers the instance
 * @returns the line
 */
function InviteInstead({ login, administrator }: { readonly login: string; readonly administrator: boolean }): ReactElement {
  const { t } = useTranslation();
  if (!administrator) return <p className="text-ui text-text-secondary">{t("members.askToInvite")}</p>;
  const address = login.includes("@") ? `?email=${encodeURIComponent(login)}` : "";
  return (
    <p className="text-ui text-text-secondary">
      {t("members.inviteFirst")}{" "}
      <Link to={`/admin/invitations${address}`} className={TEXT_LINK}>
        {t("members.inviteByMail")}
      </Link>
    </p>
  );
}
