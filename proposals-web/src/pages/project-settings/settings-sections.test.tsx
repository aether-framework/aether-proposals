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

import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import { ApiError, type ApiClient } from "@/api/client.ts";
import type { Invitation } from "@/api/settings.ts";
import type { Member } from "@/api/settings-client.ts";
import { DecidersSection } from "@/pages/project-settings/deciders-section.tsx";
import { GeneralSection } from "@/pages/project-settings/general-section.tsx";
import { MembersSection, usernameFrom } from "@/pages/project-settings/members-section.tsx";
import { SETTINGS, fakeClient, refused } from "@/pages/project-settings/settings-fakes.ts";
import "@/i18n/i18n.ts";

const OWNER = { id: SETTINGS.owner, displayName: "Erika" };
const XINI_INVITED = { key: "xini", name: "XINI", role: "member" as const };
const LEA_INVITED: Invitation = {
  id: "00000000-0000-0000-0000-0000000000b1",
  email: "lea@example.org",
  createdByName: "Erika",
  createdAt: "2026-12-27T09:00:00Z",
  expiresAt: "2099-01-01T00:00:00Z",
  project: XINI_INVITED,
};
const ADA: Member = { person: "00000000-0000-0000-0000-000000000002", username: "ada", displayName: "Ada", role: "member" };

describe("the general settings", () => {
  it("saves only what changed and confirms it", async () => {
    const change = vi.fn((_key: string, changed: object) => Promise.resolve({ ...SETTINGS, ...changed }));
    const onChange = vi.fn();
    render(<GeneralSection client={fakeClient({ change })} settings={SETTINGS} onChange={onChange} />);

    fireEvent.change(screen.getByLabelText("Name"), { target: { value: "XINI Language" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    await screen.findByText("Saved.");
    expect(change).toHaveBeenCalledWith("xini", { name: "XINI Language" });
    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({ name: "XINI Language" }));
  });

  it("previews the numbering with the number the next proposal really gets", () => {
    render(<GeneralSection client={fakeClient({})} settings={SETTINGS} onChange={vi.fn()} />);
    expect(screen.getByText("The next proposals look like XIP-0044.")).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Number prefix"), { target: { value: "XEP" } });
    expect(screen.getByText("The next proposals look like XEP-0044.")).toBeTruthy();
  });

  it("shows the server's problems when it refuses", async () => {
    const change = vi.fn(() => Promise.reject(refused("name must not be blank")));
    render(<GeneralSection client={fakeClient({ change })} settings={SETTINGS} onChange={vi.fn()} />);

    fireEvent.change(screen.getByLabelText("Name"), { target: { value: " " } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect((await screen.findByRole("alert")).textContent).toContain("name must not be blank");
  });

  it("deletes only after the key is typed", () => {
    const remove = vi.fn(() => Promise.resolve());
    render(<GeneralSection client={fakeClient({ remove })} settings={SETTINGS} onChange={vi.fn()} />);
    const button = screen.getByRole("button", { name: "Delete XINI" });

    expect((button as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(screen.getByLabelText("Type xini to confirm"), { target: { value: "xini" } });
    fireEvent.click(button);
    expect(remove).toHaveBeenCalledWith("xini", "xini");
  });
});

describe("the members", () => {
  it("explains the roles for the project's own visibility", async () => {
    const { unmount } = render(<MembersSection client={fakeClient({ members: () => Promise.resolve([]) })} project="xini" owner={OWNER} visibility="private" />);
    expect(await screen.findByText(/This project is private: only its members and readers can open it/u)).toBeDefined();
    expect(screen.queryByText(/everybody can read/u)).toBeNull();
    unmount();
    render(<MembersSection client={fakeClient({ members: () => Promise.resolve([]) })} project="xini" owner={OWNER} visibility="public" />);
    expect(await screen.findByText(/This project is public: everybody can read it/u)).toBeDefined();
  });

  it("lists the owner and the members, and adds one by username", async () => {
    const addMember = vi.fn(() => Promise.resolve({ ...ADA, person: "00000000-0000-0000-0000-000000000003", username: "bob", displayName: "Bob", role: "reader" as const }));
    render(<MembersSection client={fakeClient({ members: () => Promise.resolve([ADA]), addMember })} project="xini" owner={OWNER} visibility="public" />);

    await screen.findByText("Ada");
    expect(screen.getByText("Erika")).toBeDefined();
    fireEvent.change(screen.getByLabelText("Username or email"), { target: { value: "bob" } });
    fireEvent.change(screen.getByLabelText("Role"), { target: { value: "reader" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));

    // The line names the person as the list does, not by what was typed.
    await screen.findByText("Bob is now in the project.");
    expect(addMember).toHaveBeenCalledWith("xini", "bob", "reader");
    expect(screen.getByText("Bob")).toBeDefined();
  });

  it("says when the server cannot add the person and keeps the list", async () => {
    const addMember = vi.fn(() => Promise.reject(refused("no account goes by nobody")));
    render(<MembersSection client={fakeClient({ members: () => Promise.resolve([ADA]), addMember })} project="xini" owner={OWNER} visibility="public" />);

    await screen.findByText("Ada");
    fireEvent.change(screen.getByLabelText("Username or email"), { target: { value: "nobody" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));

    expect((await screen.findByRole("alert")).textContent).toContain("no account goes by nobody");
    expect(screen.getByText("Ada")).toBeDefined();
  });

  it("leads an administrator to the invitation with the address filled in when the person has no account", async () => {
    const unknown = new ApiError({ kind: "not-found", status: 404, problem: "account-unknown" });
    const addMember = vi.fn(() => Promise.reject(unknown));
    render(<MembersSection client={fakeClient({ members: () => Promise.resolve([ADA]), addMember })} project="xini" owner={{ ...OWNER, administrator: true }} visibility="public" />);

    await screen.findByText("Ada");
    fireEvent.change(screen.getByLabelText("Username or email"), { target: { value: "new@example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));

    expect((await screen.findByRole("alert")).textContent).toContain("No active account has this username or address.");
    const invite = screen.getByRole("link", { name: "Invite by e-mail" });
    expect(invite.getAttribute("href")).toBe("/admin/invitations?email=new%40example.org");
  });

  it("lets an instance administrator create the missing account and add it in one step, after a fresh confirmation", async () => {
    const unknown = new ApiError({ kind: "not-found", status: 404, problem: "account-unknown" });
    const rita: Member = { person: "00000000-0000-0000-0000-000000000004", username: "rita", displayName: "Rita Roth", role: "member" };
    const addMember = vi.fn((_project: string, login: string) => (login === "rita" ? Promise.resolve(rita) : Promise.reject(unknown)));
    let confirmed = false;
    const calls: { method: string; path: string; body: unknown }[] = [];
    const instance = {
      call: (method: string, path: string, body?: unknown) => {
        calls.push({ method, path, body });
        if (path === "/api/v1/session/confirmation") {
          confirmed = true;
          return Promise.resolve(null);
        }
        if (path === "/api/v1/accounts" && !confirmed)
          return Promise.reject(new ApiError({ kind: "forbidden", status: 403, problem: "confirmation-required" }));
        return Promise.resolve({
          account: { username: "rita", displayName: "Rita Roth" },
          link: "https://proposals.example.org/set-up#rita",
          mailed: false,
          expiresAt: "2099-01-01T00:00:00Z",
        });
      },
    } as unknown as ApiClient;
    render(
      <MembersSection
        client={fakeClient({ members: () => Promise.resolve([ADA]), addMember })}
        project="xini"
        owner={{ ...OWNER, administrator: true }}
        visibility="public"
        instance={instance}
      />,
    );

    await screen.findByText("Ada");
    fireEvent.change(screen.getByLabelText("Username or email"), { target: { value: "Rita.Roth@example.org" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));

    expect(await screen.findByText(/Nobody has the account “Rita.Roth@example.org” yet/u)).toBeTruthy();
    expect((screen.getByLabelText("Username") as HTMLInputElement).value).toBe("rita.roth");
    expect((screen.getByLabelText("E-mail address") as HTMLInputElement).value).toBe("Rita.Roth@example.org");
    expect(screen.getByRole("button", { name: "Invite by e-mail as a member" })).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "rita" } });
    fireEvent.change(screen.getByLabelText("Display name"), { target: { value: "Rita Roth" } });
    fireEvent.click(screen.getByRole("button", { name: "Create account and add" }));

    const dialog = await screen.findByRole("dialog", { name: "Confirm it is you" });
    expect(document.body.textContent).not.toContain("Confirm this step first.");
    fireEvent.change(within(dialog).getByLabelText("Password"), { target: { value: "dev-password-1234" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirm" }));

    expect(await screen.findByText("Rita Roth has an account now and is in the project.")).toBeTruthy();
    expect(screen.getByText("Set-up link for Rita Roth")).toBeTruthy();
    expect(screen.getByText("https://proposals.example.org/set-up#rita")).toBeTruthy();
    expect(addMember).toHaveBeenLastCalledWith("xini", "rita", "member");
    expect(calls.filter((call) => call.path === "/api/v1/accounts").at(-1)?.body).toEqual({
      username: "rita",
      displayName: "Rita Roth",
      email: "Rita.Roth@example.org",
      role: "MEMBER",
    });
  });

  it("suggests a username from an address in the letters a username allows", () => {
    expect(usernameFrom("Rita.Roth+x@example.org")).toBe("rita.rothx");
    expect(usernameFrom("__max")).toBe("max");
    expect(usernameFrom("Lea")).toBe("lea");
  });

  it("tells a project owner who is no administrator whom to ask", async () => {
    const addMember = vi.fn(() => Promise.reject(new ApiError({ kind: "not-found", status: 404, problem: "account-unknown" })));
    render(<MembersSection client={fakeClient({ members: () => Promise.resolve([ADA]), addMember })} project="xini" owner={OWNER} visibility="public" />);

    await screen.findByText("Ada");
    fireEvent.change(screen.getByLabelText("Username or email"), { target: { value: "nobody" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));

    expect(await screen.findByText(/Ask the administrator of this server to invite the person/u)).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Invite by e-mail" })).toBeNull();
  });

  it("changes a role and removes a member", async () => {
    const changeRole = vi.fn(() => Promise.resolve({ ...ADA, role: "reader" as const }));
    const removeMember = vi.fn(() => Promise.resolve());
    render(<MembersSection client={fakeClient({ members: () => Promise.resolve([ADA]), changeRole, removeMember })} project="xini" owner={OWNER} visibility="public" />);

    fireEvent.change(await screen.findByLabelText("Role of Ada"), { target: { value: "reader" } });
    await screen.findByText("Ada is now a reader.");
    expect(changeRole).toHaveBeenCalledWith("xini", ADA.person, "reader");
    fireEvent.click(screen.getByRole("button", { name: "Remove Ada" }));
    await screen.findByText("Ada is no longer in the project. Their proposals and posts stay.");
    expect(removeMember).toHaveBeenCalledWith("xini", ADA.person);
    expect(screen.queryByText("Ada")).toBeNull();
  });

  it("invites a person without an account into this project with the chosen role, after a fresh confirmation", async () => {
    const unknown = new ApiError({ kind: "not-found", status: 404, problem: "account-unknown" });
    let confirmed = false;
    const invite = vi.fn((_project: string, email: string, role: "reader" | "member") =>
      confirmed
        ? Promise.resolve({ invitation: { ...LEA_INVITED, email, project: { ...XINI_INVITED, role } }, link: "https://proposals.example.org/invitation#lea", mailed: false })
        : Promise.reject(new ApiError({ kind: "forbidden", status: 403, problem: "confirmation-required" })),
    );
    const instance = {
      call: (_method: string, path: string) => {
        if (path === "/api/v1/session/confirmation") confirmed = true;
        return Promise.resolve(null);
      },
    } as unknown as ApiClient;
    render(
      <MembersSection
        client={fakeClient({ members: () => Promise.resolve([ADA]), addMember: () => Promise.reject(unknown), invite })}
        project="xini"
        owner={{ ...OWNER, administrator: true }}
        visibility="private"
        instance={instance}
      />,
    );

    await screen.findByText("Ada");
    fireEvent.change(screen.getByLabelText("Username or email"), { target: { value: "lea@example.org" } });
    fireEvent.change(screen.getByLabelText("Role"), { target: { value: "reader" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    fireEvent.click(await screen.findByRole("button", { name: "Invite by e-mail as a reader" }));
    const dialog = await screen.findByRole("dialog", { name: "Confirm it is you" });
    fireEvent.change(within(dialog).getByLabelText("Password"), { target: { value: "dev-password-1234" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Confirm" }));

    expect(await screen.findByText(/No mail went out; pass the link below to lea@example.org yourself. Once they sign up, they are a reader/u)).toBeTruthy();
    expect(invite).toHaveBeenLastCalledWith("xini", "lea@example.org", "reader");
    expect(screen.getByText("https://proposals.example.org/invitation#lea")).toBeTruthy();
    const invited = screen.getByRole("region", { name: "Invited, not signed up yet" });
    expect(within(invited).getByText("lea@example.org")).toBeTruthy();
    expect(within(invited).getByText(/^Reader · sent .+ by Erika\./u)).toBeTruthy();
    // The person is not a member until they accept: the members list still holds only Ada.
    expect(screen.queryByRole("combobox", { name: "Role of lea@example.org" })).toBeNull();
  });

  it("lists the open invitations, and lets the owner withdraw one but only an administrator send it again", async () => {
    const withdrawInvitation = vi.fn(() => Promise.resolve());
    const { unmount } = render(
      <MembersSection client={fakeClient({ members: () => Promise.resolve([ADA]), invitations: () => Promise.resolve([LEA_INVITED]), withdrawInvitation })} project="xini" owner={OWNER} visibility="public" />,
    );

    const invited = await screen.findByRole("region", { name: "Invited, not signed up yet" });
    expect(within(invited).getByText(/^Member · sent .+ by Erika\. The link works until/u)).toBeTruthy();
    expect(within(invited).queryByRole("button", { name: /Send the invitation/u })).toBeNull();
    fireEvent.click(within(invited).getByRole("button", { name: "Withdraw the invitation to lea@example.org" }));
    await screen.findByText("The invitation to lea@example.org is withdrawn; its link no longer works.");
    expect(withdrawInvitation).toHaveBeenCalledWith("xini", LEA_INVITED.id);
    expect(screen.queryByRole("region", { name: "Invited, not signed up yet" })).toBeNull();
    unmount();

    const again = { ...LEA_INVITED, id: "00000000-0000-0000-0000-0000000000b2", createdAt: "2026-12-28T10:00:00Z" };
    const invite = vi.fn(() => Promise.resolve({ invitation: again, link: null, mailed: true }));
    render(
      <MembersSection
        client={fakeClient({ members: () => Promise.resolve([ADA]), invitations: () => Promise.resolve([LEA_INVITED]), invite })}
        project="xini"
        owner={{ ...OWNER, administrator: true }}
        visibility="public"
        instance={{ call: () => Promise.resolve(null) } as unknown as ApiClient}
      />,
    );
    fireEvent.click(await screen.findByRole("button", { name: "Send the invitation to lea@example.org again" }));
    await screen.findByText("The invitation went to lea@example.org by mail. Once they sign up, they are a member of the project.");
    expect(invite).toHaveBeenCalledWith("xini", "lea@example.org", "member");
    // The new invitation replaces the old one: still one line for the address.
    expect(screen.getAllByText("lea@example.org")).toHaveLength(1);
  });

  it("undoes a removal with the role the member had", async () => {
    const removeMember = vi.fn(() => Promise.resolve());
    const addMember = vi.fn(() => Promise.resolve(ADA));
    render(<MembersSection client={fakeClient({ members: () => Promise.resolve([ADA]), removeMember, addMember })} project="xini" owner={OWNER} visibility="public" />);

    fireEvent.click(await screen.findByRole("button", { name: "Remove Ada" }));
    fireEvent.click(await screen.findByRole("button", { name: "Undo" }));

    await screen.findByText("Ada");
    expect(addMember).toHaveBeenCalledWith("xini", "ada", "member");
    expect(screen.queryByRole("button", { name: "Undo" })).toBeNull();
  });
});

describe("the deciders", () => {
  const api = { people: () => Promise.resolve([{ id: SETTINGS.owner, displayName: "Erika" }]) } as unknown as ApiClient;

  it("adds a decider found by username and saves at once, with no separate save to forget", async () => {
    const lookup = vi.fn(() => Promise.resolve({ person: ADA.person, username: "ada", displayName: "Ada" }));
    const setDeciders = vi.fn(() => Promise.resolve());
    const onChange = vi.fn();
    render(<DecidersSection client={fakeClient({ members: () => Promise.resolve([]), lookup, setDeciders })} api={api} settings={SETTINGS} onChange={onChange} />);

    await screen.findByText("Erika");
    expect(screen.queryByRole("button", { name: "Save" })).toBeNull();
    fireEvent.change(screen.getByLabelText("Add a decider"), { target: { value: "ada" } });
    fireEvent.click(screen.getByRole("button", { name: "Add" }));

    await screen.findByText("Ada now decides in this project.");
    expect(setDeciders).toHaveBeenCalledWith("xini", [SETTINGS.owner, ADA.person]);
    expect(onChange).toHaveBeenCalledWith({ ...SETTINGS, deciders: [SETTINGS.owner, ADA.person] });
    expect(screen.getByText("Ada")).toBeDefined();
  });

  it("removes a decider at once and undoes it from the note", async () => {
    const setDeciders = vi.fn<(key: string, deciders: readonly string[]) => Promise<void>>(() => Promise.resolve());
    const onChange = vi.fn();
    render(<DecidersSection client={fakeClient({ members: () => Promise.resolve([]), setDeciders })} api={api} settings={SETTINGS} onChange={onChange} />);

    fireEvent.click(await screen.findByRole("button", { name: "Remove Erika from the deciders" }));
    await screen.findByText("Erika no longer decides. Proposals waiting for a decision stay where they are.");
    expect(setDeciders).toHaveBeenLastCalledWith("xini", []);
    expect(screen.getByText("Nobody decides yet. Proposals can be discussed but not decided.")).toBeDefined();

    fireEvent.click(screen.getByRole("button", { name: "Undo" }));
    await screen.findByText("Erika decides again.");
    expect(screen.getByRole("button", { name: "Remove Erika from the deciders" })).toBeDefined();
    expect(setDeciders).toHaveBeenLastCalledWith("xini", [SETTINGS.owner]);
    expect(onChange).toHaveBeenLastCalledWith({ ...SETTINGS, deciders: [SETTINGS.owner] });
  });

  it("keeps the list the server has when it refuses", async () => {
    const setDeciders = vi.fn(() => Promise.reject(refused("a decider must have an account")));
    const onChange = vi.fn();
    render(<DecidersSection client={fakeClient({ members: () => Promise.resolve([]), setDeciders })} api={api} settings={SETTINGS} onChange={onChange} />);

    fireEvent.click(await screen.findByRole("button", { name: "Remove Erika from the deciders" }));

    await waitFor(() => expect(screen.getByRole("alert").textContent).toContain("a decider must have an account"));
    expect(screen.getByRole("button", { name: "Remove Erika from the deciders" })).toBeDefined();
    expect(onChange).not.toHaveBeenCalled();
  });
});
