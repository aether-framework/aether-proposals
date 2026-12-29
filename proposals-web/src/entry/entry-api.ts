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
 * The ways into an account the server offers: what the instance allows, registration, invitations, external
 * providers, password reset and the set-up of an account an administrator created.
 *
 * @packageDocumentation
 */

import type { Account } from "@/api/types.ts";

/** How new accounts come about on the instance: anybody, only invited addresses, or nobody. */
export type RegistrationMode = "OPEN" | "INVITATION" | "CLOSED";

/** The rules every new username and password meets, as the server checks them. */
export interface AccountRules {
  /** The fewest characters of a username. */
  readonly usernameMinLength: number;
  /** The most characters of a username. */
  readonly usernameMaxLength: number;
  /** The fewest characters of a password. */
  readonly passwordMinLength: number;
  /** The most characters of a password. */
  readonly passwordMaxLength: number;
}

/** The rules a server tells when it does not say otherwise. */
export const DEFAULT_RULES: AccountRules = {
  usernameMinLength: 3,
  usernameMaxLength: 32,
  passwordMinLength: 12,
  passwordMaxLength: 256,
};

/** What the instance says about new accounts, readable without signing in. */
export interface RegistrationStatus {
  /** How new accounts come about. */
  readonly mode: RegistrationMode;
  /** Whether the instance can send e-mail; self-registration and password reset need it. */
  readonly mailAvailable: boolean;
  /** The rules of usernames and passwords. */
  readonly rules: AccountRules;
}

/** An external provider a person can sign in with. */
export interface SignInOption {
  /** The provider's key in addresses. */
  readonly key: string;
  /** The label the administrator gave it. */
  readonly label: string;
  /** How the server talks to it. */
  readonly type: "OIDC" | "GITHUB";
}

/** What an invitation link invites. */
export interface Invited {
  /** The invited address; the new account gets it. */
  readonly email: string;
  /** Until when the link works, as an ISO date and time. */
  readonly expiresAt: string;
  /** The display name of whoever sent it, or null when that account is gone. */
  readonly invitedBy: string | null;
  /** The project the account joins on accepting, or null for an invitation that only creates the account. */
  readonly project: InvitedProject | null;
  /** The name of this server, or null when the administrator gave it none. */
  readonly server: string | null;
}

/** The project an invitation brings its person into. */
export interface InvitedProject {
  /** The project's key in addresses. */
  readonly key: string;
  /** The project's name. */
  readonly name: string;
  /** The role the person gets there. */
  readonly role: "reader" | "member";
}

/** A new account as a person enters it. */
export interface NewAccountForm {
  /** The username. */
  readonly username: string;
  /** The name shown to others; the username if empty. */
  readonly displayName: string;
  /** The password. */
  readonly password: string;
}

/** Whether a fresh instance still waits for its first administrator. */
export interface SetupStatus {
  /** True while the instance has no account at all. */
  readonly required: boolean;
  /** True if the setup needs the token the server was started with. */
  readonly tokenRequired: boolean;
  /** True if the server drew the token at start and wrote it to its log, because none was configured. */
  readonly tokenInLog: boolean;
  /** The public address the server's configuration names already, or `null` if the setup should ask for one. */
  readonly publicAddress: string | null;
}

/** What the first-run setup sends: the instance, its first administrator, and how new accounts come about. */
export interface SetupForm {
  /** The instance's name; blank leaves it unnamed. */
  readonly instanceName: string;
  /** The administrator's display name; blank uses the username. */
  readonly displayName: string;
  /** The administrator's username. */
  readonly username: string;
  /** The administrator's e-mail address; blank for none. */
  readonly email: string;
  /** The administrator's password. */
  readonly password: string;
  /** How new accounts come about. */
  readonly registrationMode: RegistrationMode;
  /** The setup token, when the server asks for one; blank otherwise. */
  readonly token: string;
  /** The address people reach the instance at, for the links in mails; blank keeps what the server knows. */
  readonly publicAddress: string;
}

/** Sends a request and reads its JSON answer; throws `ApiError` on a failed answer. */
export type Requester = <Result>(method: string, path: string, body?: unknown) => Promise<Result>;

/**
 * The ways into an account. Every method throws `ApiError` with the server's problem name when the server refuses.
 *
 * @example
 * ```ts
 * const status = await api.entry.registrationStatus();
 * if (status.mode === "OPEN") showCreateAccount(status.rules);
 * ```
 */
export interface EntryApi {
  /** Reads how new accounts come about and the rules they meet. */
  registrationStatus(): Promise<RegistrationStatus>;
  /** Lists the turned-on external providers in label order. */
  providers(): Promise<readonly SignInOption[]>;
  /**
   * Starts signing in through a provider.
   *
   * @param key - the provider's key
   * @returns the provider's address to send the browser to
   */
  startProvider(key: string): Promise<string>;
  /**
   * Starts accepting an invitation through a provider.
   *
   * @param key - the provider's key
   * @param token - the invitation's token
   * @returns the provider's address to send the browser to
   */
  startProviderInvitation(key: string, token: string): Promise<string>;
  /**
   * Registers; the server mails a confirmation link to the address.
   *
   * @param email - the address
   * @param account - the username, display name and password
   */
  register(email: string, account: NewAccountForm): Promise<void>;
  /**
   * Confirms a registration with its link and the password chosen at the registration, which signs the browser in.
   *
   * @param token - the link's token
   * @param password - the password chosen at the registration
   * @param username - another username, if the registered one was taken meanwhile
   * @returns the new account
   */
  confirmRegistration(token: string, password: string, username?: string): Promise<Account>;
  /**
   * Tells which address an invitation link invites.
   *
   * @param token - the link's token
   * @returns the invited address and the link's expiry
   */
  invitation(token: string): Promise<Invited>;
  /**
   * Accepts an invitation with a new account, which signs the browser in.
   *
   * @param token - the link's token
   * @param account - the username, display name and password
   * @returns the new account
   */
  acceptInvitation(token: string, account: NewAccountForm): Promise<Account>;
  /**
   * Asks for a password reset link; the answer is the same whether the address has an account or not.
   *
   * @param email - the address
   */
  requestReset(email: string): Promise<void>;
  /**
   * Sets a new password with a reset link.
   *
   * @param token - the link's token
   * @param password - the new password
   */
  resetPassword(token: string, password: string): Promise<void>;
  /**
   * Signs in with the set-up link of an account an administrator created; the account must then choose a password.
   *
   * @param token - the link's token
   * @returns the signed-in account
   */
  signInWithSetUpLink(token: string): Promise<Account>;
  /**
   * Gives the signed-in account its first password.
   *
   * @param password - the new password
   */
  setFirstPassword(password: string): Promise<void>;
  /** Asks whether the instance still waits for its first administrator; also sets the XSRF cookie. */
  setupStatus(): Promise<SetupStatus>;
  /**
   * Sets up a fresh instance: creates the first administrator, names the instance, chooses the registration mode, and
   * signs the browser in.
   *
   * @param form - what the person chose
   * @returns the new administrator
   */
  setUp(form: SetupForm): Promise<Account>;
}

/**
 * Makes the entry API over a client's request function, so it shares the client's CSRF handling and error reading.
 *
 * @param request - sends a request and reads its JSON answer
 * @returns the entry API
 */
export function createEntryApi(request: Requester): EntryApi {
  const provider = (key: string) => `/api/v1/sign-in/providers/${encodeURIComponent(key)}`;
  const name = (account: NewAccountForm) => (account.displayName.trim() === "" ? null : account.displayName.trim());
  return {
    registrationStatus: async () => {
      const status = await request<Partial<RegistrationStatus> & { readonly mode: RegistrationMode }>("GET", "/api/v1/registration");
      return {
        mode: status.mode,
        mailAvailable: status.mailAvailable === true,
        rules: status.rules ?? DEFAULT_RULES,
      };
    },
    providers: () => request<readonly SignInOption[]>("GET", "/api/v1/sign-in/providers"),
    startProvider: async (key) => (await request<{ readonly location: string }>("POST", provider(key))).location,
    startProviderInvitation: async (key, token) => (await request<{ readonly location: string }>("POST", `${provider(key)}/invitation`, { token })).location,
    register: async (email, account) => {
      await request<unknown>("POST", "/api/v1/registration", {
        email: email.trim(),
        username: account.username.trim(),
        displayName: name(account),
        password: account.password,
      });
    },
    confirmRegistration: (token, password, username) =>
      request<Account>("POST", "/api/v1/registration/confirmation", {
        token,
        password,
        username: username?.trim() || null,
      }),
    invitation: (token) => request<Invited>("POST", "/api/v1/registration/invitation", { token }),
    acceptInvitation: (token, account) =>
      request<Account>("POST", "/api/v1/registration/invitation/acceptance", {
        token,
        username: account.username.trim(),
        displayName: name(account),
        password: account.password,
      }),
    requestReset: async (email) => {
      await request<unknown>("POST", "/api/v1/password-reset", {
        email: email.trim(),
      });
    },
    resetPassword: async (token, password) => {
      await request<unknown>("POST", "/api/v1/password-reset/confirmation", {
        token,
        password,
      });
    },
    setupStatus: async () => {
      const status = await request<Partial<SetupStatus>>("GET", "/api/v1/setup");
      return {
        required: status.required === true,
        tokenRequired: status.tokenRequired === true,
        tokenInLog: status.tokenInLog === true,
        publicAddress: typeof status.publicAddress === "string" ? status.publicAddress : null,
      };
    },
    setUp: (form) =>
      request<Account>("POST", "/api/v1/setup", {
        instanceName: form.instanceName.trim() === "" ? null : form.instanceName.trim(),
        displayName: form.displayName.trim() === "" ? null : form.displayName.trim(),
        username: form.username.trim(),
        email: form.email.trim() === "" ? null : form.email.trim(),
        password: form.password,
        registrationMode: form.registrationMode,
        token: form.token.trim() === "" ? null : form.token.trim(),
        publicAddress: form.publicAddress.trim() === "" ? null : form.publicAddress.trim(),
      }),
    signInWithSetUpLink: (token) => request<Account>("POST", "/api/v1/sign-in/set-up-link", { token }),
    setFirstPassword: async (password) => {
      await request<unknown>("PUT", "/api/v1/account/password", {
        currentPassword: null,
        newPassword: password,
      });
    },
  };
}

/**
 * Reads the token of a link the server mailed: the part after `#`, which never reaches a server's log.
 *
 * @param hash - the address's fragment, with or without its `#`
 * @returns the token, or `null` when there is none
 */
export function tokenOf(hash: string): string | null {
  const token = hash.startsWith("#") ? hash.slice(1) : hash;
  return /^[A-Za-z0-9_-]{8,}$/u.test(token) ? token : null;
}
