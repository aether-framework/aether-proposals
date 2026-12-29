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
 * The typed calls of the instance, account and administration settings, made through {@link ApiClient.call}. They
 * live apart from the client so that the pages that use them can grow without touching it.
 *
 * @packageDocumentation
 */

import type { ApiClient } from "@/api/client.ts";
import type { ListedProject, Page, ProjectPage } from "@/api/types.ts";

/** What anyone may know about the instance. */
export interface InstanceInfo {
  /** The name an administrator gave the instance, or `null` while none is set. */
  readonly name: string | null;
  /** The key of the project the start page opens for this visitor, or `null`. */
  readonly defaultProject: string | null;
  /** Whether the start page and the sign-in offer the demo proposal; off unless an administrator turned it on. */
  readonly showDemo: boolean;
  /** Whether the instance can send mail; absent when unknown, which a view treats as "it can". */
  readonly mailAvailable?: boolean;
  /** The absolute address agents connect to, or `null` (or absent) while no public address is set. */
  readonly agentAddress?: string | null;
  /** The longest lifetime of a new agent token in days; `null` where there is no bound, absent when unknown. */
  readonly agentTokenMaxLifetimeDays?: number | null;
}

/** A project named by key and name. */
export interface ProjectRef {
  /** The project's key. */
  readonly key: string;
  /** The project's name. */
  readonly name: string;
}

/** The administrator's view of the default project. */
export interface DefaultProjectChoice {
  /** The project the start page opens, or `null` while none is chosen. */
  readonly project: ProjectRef | null;
  /** While none is chosen and the instance has exactly one project: that project. Never applied on its own. */
  readonly suggestion: ProjectRef | null;
}

/** Who may create an account. */
export type RegistrationMode = "OPEN" | "INVITATION" | "CLOSED";

/** Who must use a second factor. */
export type SecondFactorPolicy = "OFF" | "ADMINISTRATORS" | "EVERYONE";

/** The instance's settings. */
export interface InstanceSettings {
  /** The instance's name, or `null`. */
  readonly name: string | null;
  /** The address the instance is reached at, for links in mails, or `null`. */
  readonly publicAddress: string | null;
  /** Who may create an account. */
  readonly registrationMode: RegistrationMode;
  /** Whether the instance can send mail. */
  readonly mailAvailable: boolean;
  /** Who must use a second factor. */
  readonly secondFactorRequired: SecondFactorPolicy;
  /** How many days the security log keeps its events. */
  readonly securityLogRetentionDays: number;
  /** The longest lifetime of an agent token in days, or `null` for no limit. */
  readonly agentTokenMaxLifetimeDays: number | null;
  /** Whether the start page and the sign-in offer the demo proposal. */
  readonly showDemo: boolean;
}

/** A change of the instance's settings; what is left out stays. */
export interface InstanceSettingsChange {
  /** The new name; blank clears it. */
  readonly name?: string;
  /** The new public address. */
  readonly publicAddress?: string;
  /** Who may create an account. */
  readonly registrationMode?: RegistrationMode;
  /** Who must use a second factor. */
  readonly secondFactorRequired?: SecondFactorPolicy;
  /** The longest lifetime of an agent token in days. */
  readonly agentTokenMaxLifetimeDays?: number;
  /** `true` lifts the limit on the lifetime of agent tokens. */
  readonly agentTokenLifetimeUnbounded?: boolean;
  /** Whether to offer the demo proposal on the start page and the sign-in. */
  readonly showDemo?: boolean;
}

/** An account as an administrator or its owner sees it. */
export interface AccountInfo {
  /** The account's id. */
  readonly id: string;
  /** The username. */
  readonly username: string;
  /** The name shown to others. */
  readonly displayName: string;
  /** The e-mail address, or `null`. */
  readonly email: string | null;
  /** The role on the instance. */
  readonly role: "ADMINISTRATOR" | "MEMBER";
  /** Whether the account may sign in. */
  readonly state: "ACTIVE" | "DISABLED";
  /** Whether the account has a password. */
  readonly hasPassword: boolean;
  /** When the account was created. */
  readonly createdAt: string;
  /** When it last signed in, or `null`. */
  readonly lastSignInAt: string | null;
  /** The version, for changes. */
  readonly version: number;
}

/** A page of accounts, by username. */
export type AccountPage = Page<AccountInfo>;

/** A link with which a new account sets its sign-in. */
export interface SetUpLink {
  /** The account. */
  readonly account: AccountInfo;
  /** The link; the set-up answers carry it always, a reset link only when it was not mailed. */
  readonly link: string;
  /** When it stops working. */
  readonly expiresAt: string;
  /** Whether it went out by mail. */
  readonly mailed: boolean;
}

/** An invitation to register. */
export interface Invitation {
  /** The invitation's id. */
  readonly id: string;
  /** The address it went to. */
  readonly email: string;
  /** The display name of whoever sent it, or null when that account is gone. */
  readonly createdByName: string | null;
  /** When it was sent. */
  readonly createdAt: string;
  /** When it stops working. */
  readonly expiresAt: string;
  /** The project the person joins on accepting, or null for an invitation that only creates the account. */
  readonly project: InvitationProject | null;
}

/** The project an invitation brings its person into, and the role there. */
export interface InvitationProject {
  /** The project's key in addresses. */
  readonly key: string;
  /** The project's name. */
  readonly name: string;
  /** The role the person gets there. */
  readonly role: "reader" | "member";
}

/** A sent invitation with its link. */
export interface SentInvitation {
  /** The invitation. */
  readonly invitation: Invitation;
  /** The link, for passing on by hand; null when it went out by mail, so it exists in one place. */
  readonly link: string | null;
  /** Whether it went out by mail. */
  readonly mailed: boolean;
}

/** The kinds of external sign-in provider. */
export type ProviderPreset = "GENERIC_OIDC" | "GITLAB" | "GITEA" | "FORGEJO" | "CODEBERG" | "GITHUB";

/** An external sign-in provider. */
export interface Provider {
  /** The provider's key. */
  readonly key: string;
  /** Which kind it is. */
  readonly preset: ProviderPreset;
  /** The name on the sign-in button. */
  readonly label: string;
  /** Whether people can sign in with it. */
  readonly enabled: boolean;
  /** The issuer, or `null` for GitHub. */
  readonly issuer: string | null;
  /** The client id. */
  readonly clientId: string;
  /** Whether a client secret is stored. */
  readonly hasClientSecret: boolean;
  /** Whether a first sign-in creates an account. */
  readonly allowNewAccounts: boolean;
  /** The address to register at the provider. */
  readonly redirectUri: string;
  /** How many accounts are linked. */
  readonly identities: number;
  /** The version, for changes. */
  readonly version: number;
}

/** A new external sign-in provider. */
export interface NewProvider {
  /** The provider's key. */
  readonly key: string;
  /** Which kind it is. */
  readonly preset: ProviderPreset;
  /** The name on the sign-in button. */
  readonly label: string;
  /** The issuer; left out for GitHub. */
  readonly issuer?: string;
  /** The client id. */
  readonly clientId: string;
  /** The client secret. */
  readonly clientSecret: string;
  /** Whether people can sign in with it. */
  readonly enabled: boolean;
  /** Whether a first sign-in creates an account. */
  readonly allowNewAccounts: boolean;
}

/** The mail server the instance sends through. */
export interface MailServer {
  /** Whether a mail server is configured. */
  readonly available: boolean;
  /** Its host, or `null`. */
  readonly host: string | null;
  /** Its port. */
  readonly port: number;
  /** The user it signs in as, or `null`. */
  readonly username: string | null;
  /** The sender address, or `null`. */
  readonly from: string | null;
  /** Whether it must use STARTTLS. */
  readonly startTls: boolean;
}

/** A session of the own account. */
export interface ListedSession {
  /** The session's handle, to sign it out alone; no session id. */
  readonly id: string;
  /** Whether it is this browser's. */
  readonly current: boolean;
  /** When it began. */
  readonly createdAt: string;
  /** When it was last used. */
  readonly lastActiveAt: string;
  /** When it ends unless used. */
  readonly expiresAt: string;
  /** The browser's user agent at the sign-in, or `null` (absent) when it sent none. */
  readonly userAgent?: string | null;
}

/** The own second factors. */
export interface SecondFactors {
  /** Since when the authenticator app is set up, or `null`. */
  readonly totpSince: string | null;
  /** How many recovery codes are left. */
  readonly recoveryCodesLeft: number;
}

/** The start of setting up an authenticator app. */
export interface TotpSetup {
  /** The secret, for typing in by hand. */
  readonly secret: string;
  /** The `otpauth:` address the QR code shows. */
  readonly uri: string;
}

/** An agent token. */
export interface AgentToken {
  /** The token's id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** What it may do, in the server's words: `read`, or `write` for read and write. */
  readonly scope: "read" | "write";
  /** The last characters, to recognize it. */
  readonly hint: string;
  /** When it was created. */
  readonly createdAt: string;
  /** When it stops working, or `null` for never. */
  readonly expiresAt: string | null;
  /** When it was last used, or `null`. */
  readonly lastUsedAt: string | null;
  /** When it was revoked, or `null`. */
  readonly revokedAt: string | null;
  /** Whether it still works. */
  readonly live: boolean;
}

/** A new agent token with its secret, shown once. */
export interface CreatedAgentToken {
  /** The token. */
  readonly token: AgentToken;
  /** The secret; the server keeps only its hash. */
  readonly secret: string;
}

/** How the own notifications arrive. */
export interface NotificationSettings {
  /** Mail at once, once a day, or not at all. */
  readonly email: "immediate" | "daily" | "off";
  /** Whether important events come at once even with the daily digest. */
  readonly importantImmediately: boolean;
  /** The language of the mails, or `null` for the browser's. */
  readonly language: string | null;
}

/** A watch on a project or an item. */
export interface Subscription {
  /** The project's key. */
  readonly project: string;
  /** The project's name. */
  readonly projectName: string;
  /** What is watched: `project`, `proposal` or `discussion`. */
  readonly target: string;
  /** The item's number, 0 for a project. */
  readonly number: number;
  /** The proposal's label, such as `GLA-0001`; `null` for a project or a topic. */
  readonly label: string | null;
  /** The title of the proposal or topic; `null` for a project. */
  readonly title: string | null;
  /** `all`, `important` or `none` (muted). */
  readonly level: string;
  /** Why the watch exists: `chosen`, `authored`, `posted`, `mentioned` or `decided`. */
  readonly origin: string;
}

/** The own Atom feed key. */
export interface FeedKey {
  /** Whether a key exists. */
  readonly active: boolean;
  /** When it was made, or `null`. */
  readonly createdAt: string | null;
}

/** A new feed key with its addresses, shown once. */
export interface NewFeedKey {
  /** The key. */
  readonly key: string;
  /** The feed of the watched projects. */
  readonly projects: string;
  /** The feed of the watched proposals. */
  readonly proposals: string;
  /** When the key was made; absent in answers of older servers. */
  readonly createdAt?: string;
}

/** A pending change of the own address. */
export interface PendingEmail {
  /** The new address, or `null` when nothing is pending. */
  readonly email: string | null;
  /** When the link stops working, or `null`. */
  readonly expiresAt: string | null;
}

/**
 * The typed settings calls on top of one client.
 *
 * @param api - the client
 * @returns the calls
 */
export function settingsOf(api: ApiClient) {
  const call = api.call.bind(api);
  const enc = encodeURIComponent;
  return {
    instance: () => call<InstanceInfo>("GET", "/api/v1/instance"),
    defaultProject: () => call<DefaultProjectChoice>("GET", "/api/v1/instance-settings/default-project"),
    chooseDefault: (project: string) => call<DefaultProjectChoice>("PUT", "/api/v1/instance-settings/default-project", { project }),
    clearDefault: () => call<undefined>("DELETE", "/api/v1/instance-settings/default-project"),
    instanceSettings: () => call<InstanceSettings>("GET", "/api/v1/instance-settings"),
    changeInstanceSettings: (change: InstanceSettingsChange) => call<InstanceSettings>("PATCH", "/api/v1/instance-settings", change),
    confirmIdentity: (proof: { readonly password?: string; readonly code?: string }) => call<unknown>("POST", "/api/v1/session/confirmation", proof),
    accounts: (query: { readonly q?: string; readonly cursor?: string | null }) => {
      const params = new URLSearchParams({ limit: "50" });
      if (query.q !== undefined && query.q.trim() !== "") params.set("q", query.q.trim());
      if (query.cursor !== undefined && query.cursor !== null) params.set("cursor", query.cursor);
      return call<AccountPage>("GET", `/api/v1/accounts?${params.toString()}`);
    },
    createAccount: (account: { readonly username: string; readonly displayName: string; readonly email: string | null; readonly role: AccountInfo["role"] }) =>
      call<SetUpLink>("POST", "/api/v1/accounts", account),
    changeAccount: (username: string, change: { readonly role?: AccountInfo["role"]; readonly state?: AccountInfo["state"]; readonly version: number }) =>
      call<AccountInfo>("PATCH", `/api/v1/accounts/${enc(username)}`, change),
    changeAccountEmail: (username: string, change: { readonly email: string; readonly version: number }) =>
      call<AccountInfo>("PUT", `/api/v1/accounts/${enc(username)}/email`, change),
    renewSetUpLink: (username: string) => call<SetUpLink>("POST", `/api/v1/accounts/${enc(username)}/set-up-link`),
    sendPasswordReset: (email: string) => call<undefined>("POST", "/api/v1/password-reset", { email }),
    makeResetLink: (username: string) => call<SetUpLink>("POST", `/api/v1/accounts/${enc(username)}/password-reset-link`),
    invitations: () => call<readonly Invitation[]>("GET", "/api/v1/invitations"),
    invite: (email: string) => call<SentInvitation>("POST", "/api/v1/invitations", { email }),
    withdrawInvitation: (id: string) => call<undefined>("DELETE", `/api/v1/invitations/${enc(id)}`),
    providers: () => call<readonly Provider[]>("GET", "/api/v1/providers"),
    createProvider: (provider: NewProvider) => call<Provider>("POST", "/api/v1/providers", provider),
    changeProvider: (key: string, change: { readonly enabled?: boolean; readonly allowNewAccounts?: boolean; readonly version: number }) =>
      call<Provider>("PATCH", `/api/v1/providers/${enc(key)}`, change),
    deleteProvider: (key: string) => call<undefined>("DELETE", `/api/v1/providers/${enc(key)}`),
    mailServer: () => call<MailServer>("GET", "/api/v1/instance-settings/mail"),
    testMail: () => call<{ readonly recipient: string }>("POST", "/api/v1/instance-settings/mail/test"),
    ownAccount: () => call<AccountInfo>("GET", "/api/v1/account"),
    changeProfile: (displayName: string) => call<AccountInfo>("PATCH", "/api/v1/account", { displayName }),
    changePassword: (currentPassword: string, newPassword: string) => call<undefined>("PUT", "/api/v1/account/password", { currentPassword, newPassword }),
    pendingEmail: () => call<PendingEmail>("GET", "/api/v1/account/email"),
    requestEmail: (email: string) => call<PendingEmail>("POST", "/api/v1/account/email", { email }),
    cancelEmail: () => call<undefined>("DELETE", "/api/v1/account/email"),
    confirmEmail: (token: string) => call<{ readonly email: string }>("POST", "/api/v1/account/email/confirmation", { token }),
    secondFactors: () => call<SecondFactors>("GET", "/api/v1/account/second-factors"),
    startTotp: () => call<TotpSetup>("POST", "/api/v1/account/second-factors/totp"),
    enableTotp: (code: string) => call<{ readonly codes: readonly string[] }>("PUT", "/api/v1/account/second-factors/totp", { code }),
    removeTotp: () => call<undefined>("DELETE", "/api/v1/account/second-factors/totp"),
    renewRecoveryCodes: () => call<{ readonly codes: readonly string[] }>("POST", "/api/v1/account/second-factors/recovery-codes"),
    sessions: () => call<{ readonly sessions: readonly ListedSession[] }>("GET", "/api/v1/session/list"),
    endOtherSessions: () => call<undefined>("DELETE", "/api/v1/session/others"),
    endSession: (id: string) => call<undefined>("DELETE", `/api/v1/session/list/${enc(id)}`),
    agentTokens: () => call<readonly AgentToken[]>("GET", "/api/v1/agent-tokens"),
    createAgentToken: (token: { readonly name: string; readonly scope: AgentToken["scope"]; readonly expiresAt: string | null; readonly neverExpires: boolean }) =>
      call<CreatedAgentToken>("POST", "/api/v1/agent-tokens", token),
    revokeAgentToken: (id: string) => call<AgentToken>("DELETE", `/api/v1/agent-tokens/${enc(id)}`),
    notificationSettings: () => call<NotificationSettings>("GET", "/api/v1/notifications/settings"),
    changeNotificationSettings: (settings: NotificationSettings) => call<NotificationSettings>("PUT", "/api/v1/notifications/settings", settings),
    subscriptions: () => call<readonly Subscription[]>("GET", "/api/v1/notifications/subscriptions"),
    unwatch: (subscription: Subscription) =>
      call<undefined>("DELETE", `/api/v1/notifications/subscriptions/${enc(subscription.project)}/${enc(subscription.target)}/${String(subscription.number)}`),
    feedKey: () => call<FeedKey>("GET", "/api/v1/notifications/feed-key"),
    newFeedKey: () => call<NewFeedKey>("POST", "/api/v1/notifications/feed-key"),
    revokeFeedKey: () => call<undefined>("DELETE", "/api/v1/notifications/feed-key"),
    readableProjects: async () => {
      const all: ListedProject[] = [];
      let cursor: string | null = null;
      do {
        const page: ProjectPage = await call<ProjectPage>("GET", `/api/v1/projects?limit=100${cursor === null ? "" : `&cursor=${enc(cursor)}`}`);
        all.push(...page.items);
        cursor = page.nextCursor;
      } while (cursor !== null);
      return all;
    },
  };
}

/** The typed settings calls, as {@link settingsOf} makes them. */
export type SettingsApi = ReturnType<typeof settingsOf>;
