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
 * The root component of the browser application.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useMemo, useState, type ReactElement } from "react";

import { createApiClient, type ApiClient } from "@/api/client.ts";
import { createSettingsClient, type SettingsClient } from "@/api/settings-client.ts";
import type { Session } from "@/api/types.ts";
import { AccountContext, AccountMenu, SignInLink } from "@/account/account-menu.tsx";
import { forgetFeed } from "@/notifications/feed-key.ts";
import { navigate, pathOf, useRoute } from "@/app/router.tsx";
import { i18n } from "@/i18n/i18n.ts";
import { AccountPage } from "@/pages/account/account-page.tsx";
import { ConfirmEmailPage } from "@/pages/account/confirm-email-page.tsx";
import { AdminPage } from "@/pages/admin/admin-page.tsx";
import { ProjectFollow, ProposalFollow, TopicWatch } from "@/notifications/follow.tsx";
import { HeaderSearch } from "@/pages/proposal/header-search.tsx";
import { InboxBell } from "@/notifications/inbox-bell.tsx";
import { InboxPage } from "@/notifications/inbox-page.tsx";
import { createNotificationsClient, type NotificationsClient } from "@/notifications/notifications-client.ts";
import { NotFoundPage } from "@/pages/home/home-page.tsx";
import { ProjectPage } from "@/pages/project/project-page.tsx";
import { createApiProposalSource } from "@/pages/proposal/api-source.ts";
import { demoProposalSource, ERIK } from "@/pages/proposal/demo/demo-source.ts";
import { ProposalPage } from "@/pages/proposal/proposal-page.tsx";
import { NewProjectPage } from "@/pages/project-settings/new-project-page.tsx";
import { SettingsPage } from "@/pages/project-settings/settings-page.tsx";
import { ForgotPasswordPage, ResetPasswordPage, SetUpAccountPage } from "@/pages/entry/password-pages.tsx";
import { AcceptInvitationPage, ConfirmRegistrationPage, RegisterPage } from "@/pages/entry/register-pages.tsx";
import { SetupPage } from "@/pages/entry/setup-page.tsx";
import { SignInPage } from "@/pages/sign-in/sign-in-page.tsx";
import { StartPage } from "@/pages/start/start-page.tsx";
import { TopicPage } from "@/pages/topic/topic-page.tsx";
import { NewTopicPage } from "@/pages/topics/new-topic-page.tsx";
import { TopicsPage } from "@/pages/topics/topics-page.tsx";
import { EditorPage } from "@/pages/write/editor-page.tsx";
import { ProposalWithWriting } from "@/pages/write/proposal-writing.tsx";
import { DisplayMenu } from "@/ui/display-choices.tsx";

/** What {@link App} can be given; tests give a client over recorded responses. */
export interface AppProps {
  /** The client to talk to the server with; one for the page's own origin by default. */
  readonly api?: ApiClient;
  /** The client of project management; one for the page's own origin by default. */
  readonly settings?: SettingsClient;
  /** The client of the inbox and of following; one for the page's own origin by default. */
  readonly notifications?: NotificationsClient;
}

/**
 * The address of the sign-in that comes back to the given address afterwards.
 *
 * @param location - the address to come back to
 * @returns the sign-in's address
 */
function signInFor(location: string): string {
  return pathOf({ page: "sign-in", next: location });
}

/**
 * The application: the start page, a project's list, a proposal, the sign-in, the pages into an account (registering,
 * invitations, password resets, set-up links), and the demo proposal that works without a server.
 *
 * @example
 * ```tsx
 * createRoot(root).render(<App />);
 * ```
 *
 * @param props - the client, for tests
 * @returns the application
 */
export function App({ api: given, notifications: givenNotifications, settings: givenSettings }: AppProps = {}): ReactElement {
  const { route, location } = useRoute();
  const api = useMemo(() => given ?? createApiClient(), [given]);
  const notifications = useMemo(() => givenNotifications ?? createNotificationsClient(), [givenNotifications]);
  const settingsClient = useMemo(() => givenSettings ?? createSettingsClient(), [givenSettings]);
  const source = useMemo(() => createApiProposalSource(api, { unknownName: (id) => i18n.t("people.unknown", { id: id.slice(0, 8) }) }), [api]);
  const [session, setSession] = useState<Session | null>(null);
  const [generation, setGeneration] = useState(0);
  const [demoViewer, setDemoViewer] = useState(ERIK.id);
  const demo = route.page === "demo";

  useEffect(() => {
    if (demo) return;
    let live = true;
    api.session().then(
      (found) => {
        if (live) setSession(found);
      },
      () => {
        if (live) setSession({ status: "signed-out" });
      },
    );
    return () => {
      live = false;
    };
  }, [api, demo, generation]);

  // A fresh server has no account to sign in with: the pages a stranger lands on lead to the first-run setup instead.
  const signedOut = session?.status === "signed-out";
  const leadsToSetup = route.page === "home" || route.page === "projects" || route.page === "sign-in" || route.page === "register";
  useEffect(() => {
    if (!signedOut || !leadsToSetup) return;
    let live = true;
    api.entry.setupStatus().then(
      (status) => {
        if (live && status.required) navigate(pathOf({ page: "setup" }), { replace: true });
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, signedOut, leadsToSetup]);

  // While anyone may register, the top bar offers it next to the sign-in, so a newcomer does not have to look for it.
  const [registrationOpen, setRegistrationOpen] = useState(false);
  useEffect(() => {
    if (!signedOut) return;
    let live = true;
    api.entry.registrationStatus().then(
      (status) => {
        if (live) setRegistrationOpen(status.mode === "OPEN");
      },
      () => undefined,
    );
    return () => {
      live = false;
    };
  }, [api, signedOut]);

  const signOut = useCallback(() => {
    // Signed out or not, the pages read again, so they show what the server now lets this browser see.
    const reread = () => setGeneration((value) => value + 1);
    // The private feed addresses this browser remembers go with the session, so the next person here never sees them.
    forgetFeed(null);
    api.signOut().then(reread, reread);
  }, [api]);

  const signedIn = session?.status === "signed-in";
  const bell = signedIn ? <InboxBell client={notifications} current={route.page === "inbox"} /> : null;
  const mentionProject = (route.page === "proposal" || route.page === "topic" || route.page === "new-topic") && signedIn ? route.project : null;
  const suggestPeople = useMemo(
    () => (mentionProject === null ? null : (prefix: string) => notifications.suggestPeople(mentionProject, prefix)),
    [notifications, mentionProject],
  );
  const changeSession = useCallback((changed: Session) => {
    setSession(changed);
    setGeneration((value) => value + 1);
  }, []);

  const account = session?.status === "signed-in" ? session.account : null;
  const end =
    account !== null ? (
      <>
        {bell}
        <AccountMenu account={account} onSignOut={signOut} />
      </>
    ) : session === null ? (
      <DisplayMenu />
    ) : (
      <>
        <DisplayMenu />
        <SignInLink to={signInFor(location)} register={registrationOpen && route.page !== "register"} />
      </>
    );

  switch (route.page) {
    case "home":
    case "projects":
      return <StartPage key={route.page} api={api} mode={route.page === "home" ? "start" : "all"} signedIn={session?.status === "signed-in"} waiting={session === null} end={end} />;
    case "account":
    case "confirm-email":
    case "admin": {
      const account = session?.status === "signed-in" ? session.account : null;
      const common = { api, account, waiting: session === null, signInHref: signInFor(location), end };
      if (route.page === "account") return <AccountPage {...common} section={route.section} onAccountChange={() => setGeneration((value) => value + 1)} />;
      if (route.page === "admin") return <AdminPage {...common} section={route.section} />;
      return <ConfirmEmailPage {...common} />;
    }
    case "demo":
      return <ProposalPage source={demoProposalSource} project="XINI" number="XIP-0004" viewerId={demoViewer} onViewerChange={setDemoViewer} />;
    case "sign-in":
      return (
        <SignInPage
          api={api}
          session={session}
          next={route.next}
          provider={route.provider}
          problem={route.problem}
          onSession={changeSession}
        />
      );
    case "project":
      return (
        <ProjectPage
          key={`${route.project}/${String(generation)}`}
          api={api}
          project={route.project}
          search={location.includes("?") ? location.slice(location.indexOf("?")) : ""}
          viewerId={session?.status === "signed-in" ? session.account.id : null}
          administrator={session?.status === "signed-in" && session.account.role === "ADMINISTRATOR"}
          end={end}
          follow={(visibility) => <ProjectFollow client={notifications} project={route.project} visibility={visibility} signedIn={signedIn} />}
        />
      );
    case "proposal":
      return (
        // The person's menu in the proposal's own bar reads the account from here.
        <AccountContext value={account}>
          <ProposalWithWriting
            key={generation}
            api={api}
            proposalNumber={route.number}
            initialHistory={route.history === true}
            source={source}
            project={route.project}
            number={String(route.number)}
            viewerId=""
            onViewerChange={() => undefined}
            projectHref={pathOf({ page: "project", project: route.project })}
            signInHref={signInFor(location)}
            onSignOut={signOut}
            inbox={bell}
            search={<HeaderSearch api={api} project={route.project} />}
            discussionTools={<ProposalFollow client={notifications} api={api} project={route.project} number={route.number} signedIn={signedIn} />}
            suggestPeople={suggestPeople}
          />
        </AccountContext>
      );
    case "inbox":
      return (
        <InboxPage
          client={notifications}
          api={api}
          signedIn={session === null ? null : signedIn}
          all={route.all}
          signInHref={signInFor(location)}
          end={end}
        />
      );
    case "new-project":
      return <NewProjectPage client={settingsClient} signedIn={session === null || session.status === "signed-in"} signInHref={signInFor(location)} end={end} />;
    case "settings":
      return (
        <SettingsPage
          key={`${route.project}/${String(generation)}`}
          client={settingsClient}
          api={api}
          project={route.project}
          section={route.section}
          viewer={
            session?.status === "signed-in"
              ? { id: session.account.id, displayName: session.account.displayName, administrator: session.account.role === "ADMINISTRATOR" }
              : null
          }
          signInHref={signInFor(location)}
          end={end}
        />
      );
    case "topics":
      return (
        <TopicsPage
          key={`${route.project}/${String(generation)}`}
          api={api}
          project={route.project}
          search={location.includes("?") ? location.slice(location.indexOf("?")) : ""}
          signedIn={session === null ? null : signedIn}
          signInHref={signInFor(location)}
          end={end}
        />
      );
    case "new-topic":
      return (
        <NewTopicPage
          key={`${route.project}/${String(generation)}`}
          api={api}
          project={route.project}
          signedIn={session === null ? null : signedIn}
          signInHref={signInFor(location)}
          suggestPeople={suggestPeople}
          end={end}
        />
      );
    case "topic":
      return (
        // A mention of the signed-in person in a post reads the account from here.
        <AccountContext value={account}>
          <TopicPage
            key={`${route.project}/${String(route.discussion)}/${String(generation)}`}
            api={api}
            project={route.project}
            discussion={route.discussion}
            signInHref={signInFor(location)}
            suggestPeople={suggestPeople}
            end={end}
            follow={signedIn ? <TopicWatch client={notifications} project={route.project} number={route.discussion} /> : null}
          />
        </AccountContext>
      );
    case "new-proposal":
      return <EditorPage key={`${route.project}/new/${String(generation)}`} api={api} project={route.project} number={null} signedOut={signedOut} writer={session?.status === "signed-in" ? session.account.displayName : null} account={session?.status === "signed-in" ? session.account.id : null} end={end} />;
    case "edit-proposal":
      return <EditorPage key={`${route.project}/${String(route.number)}/${String(generation)}`} api={api} project={route.project} number={route.number} signedOut={signedOut} writer={session?.status === "signed-in" ? session.account.displayName : null} account={session?.status === "signed-in" ? session.account.id : null} end={end} />;
    case "register":
      return <RegisterPage api={api} session={session} onSession={changeSession} end={end} />;
    case "confirm-registration":
      return <ConfirmRegistrationPage api={api} session={session} onSession={changeSession} end={end} />;
    case "accept-invitation":
      return <AcceptInvitationPage api={api} session={session} onSession={changeSession} end={end} />;
    case "forgot-password":
      return <ForgotPasswordPage api={api} session={session} onSession={changeSession} end={end} />;
    case "reset-password":
      return <ResetPasswordPage api={api} session={session} onSession={changeSession} end={end} />;
    case "set-up-account":
      return <SetUpAccountPage api={api} session={session} onSession={changeSession} end={end} />;
    case "setup":
      return <SetupPage api={api} settings={settingsClient} session={session} onSession={changeSession} end={account === null ? <DisplayMenu /> : end} />;
    case "not-found":
      return <NotFoundPage end={end} />;
  }
}
