# Changelog

All notable changes to Aether Proposals are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and Aether Proposals adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.1.2] - 2026-12-30

### ✨ Added

- 🐝 `compose.swarm.yaml` runs Aether Proposals as a Docker Swarm stack, such as a stack in Portainer on a Swarm
  environment, where `compose.yaml` is refused for its `mem_limit`. The README explains the differences.

### 🐛 Fixed

- The preview of a new template version no longer hides problems behind "more problems have no text in this
  language": every problem of the template's changes is said in English and German, and a problem without a text of
  its own shows the server's sentence instead of disappearing.
- Removing a section, header field, group or step in the template editor and adding it again under the same name
  brings the published part back, with its text in every proposal, instead of retiring it and refusing the new
  version as a contradiction.
- A malformed secret key says what is wrong with it (its length, a space, quotes, an invisible or URL-safe character
  and where), without showing any of its characters. Surrounding quotes are dropped.
- The first-run setup says where the setup token is found: in the compose file, the Portainer stack or the
  environment, or in the server's log when none was set.

## [0.1.1] - 2026-12-30

### 🔒 Security

- Aether Datafixers 1.0.0-rc.2, which fixes the security advisories
  [GHSA-gx87-5wwq-25c4](https://github.com/aether-framework/aether-datafixers/security/advisories/GHSA-gx87-5wwq-25c4) and
  [GHSA-hr4x-mqh2-ggcv](https://github.com/aether-framework/aether-datafixers/security/advisories/GHSA-hr4x-mqh2-ggcv):
  data whose lists and maps occur in many places or are nested very deeply could exhaust the memory or the stack of
  the server. Everyone running 0.1.0 should update.

## [0.1.0] - 2026-12-29

The first public release.

### ✨ Added

🖥️ **Server and installation**

- One executable jar that serves the browser application, the REST API and the MCP endpoint; Java 25 and PostgreSQL.
  The schema is created and updated at start-up.
- A Docker image, `ghcr.io/aether-framework/aether-proposals`, for amd64 and arm64, running as a user without rights,
  and a `compose.yaml` that runs it with PostgreSQL 18, a read-only file system and the database on a network of its
  own.
- A first-run setup in the browser that creates the administrator and names the instance, protected by a setup token.
- Mail through any SMTP server, with an outbox that survives restarts and retries.
- An OpenAPI description of the whole REST API at `/api/openapi`, and a health check at `/actuator/health`.
- A security log of everything that touches the security of an account or of the instance, for administrators, and
  each person's own part of it.
- The interface in English and German.

📝 **Proposals**

- Projects, public or private, with members as readers or members, an owner and the deciders who take the decisions.
- Templates per project with sections, fields, states, transitions and groups, starting from a preset (simple,
  reviewed or staged) written in English or German, in the language of the person who creates the project;
  changing a template shows which proposals it affects before it is published.
- Proposals written as drafts and published as versions, with a word-level diff between any two versions; drafts and
  proposals not yet published are visible to the project's members only.
- Public projects readable without JavaScript: the server writes the pages of projects, proposals, versions and
  discussions, with link previews.
- Positions on a proposal (support, concern, objection), and concerns raised in the discussion that only the person
  who raised them resolves, or a decision overrules with a reason.
- A review round that opens whenever a proposal enters review and can be extended, state changes, asks for a state change, and decisions with their
  reasons.
- Discussions next to the proposals, which can be resolved or turned into a proposal.
- Search across a project with saved views.
- Import of a folder of Markdown proposal files into a project and export back, in a format each project sets; an
  import never overwrites a proposal changed since its file was last imported.

🔔 **Staying informed**

- An inbox, watches on projects and proposals, and mail per event or as a digest, with an unsubscribe link in every
  mail.
- Atom feeds of projects and proposals: public ones at fixed addresses, private ones under a personal feed key that
  can be revoked.

🔐 **Accounts and access**

- Accounts with registration open, by invitation or closed.
- Sign-in with a password, a second factor by authenticator app with recovery codes, and passkeys.
- Sign-in through providers: any OpenID Connect provider, GitLab, Gitea, Forgejo, Codeberg and GitHub.

🤖 **AI agents**

- An MCP endpoint at `/mcp` for AI agents. Each agent signs in with a token a person creates for it, for reading or
  for reading and changing, and acts with exactly that person's rights; every change is recorded as made by the agent
  for that person.

[Unreleased]: https://github.com/aether-framework/aether-proposals/compare/v0.1.2...HEAD
[0.1.2]: https://github.com/aether-framework/aether-proposals/compare/v0.1.1...v0.1.2
[0.1.1]: https://github.com/aether-framework/aether-proposals/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/aether-framework/aether-proposals/releases/tag/v0.1.0
