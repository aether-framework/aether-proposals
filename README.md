<div align="center">

<img src="proposals-web/public/favicon.svg" width="88" alt="Aether Proposals">

<h1>Aether Proposals</h1>

<p><strong>A self-hosted workshop for the proposal process of software projects.</strong></p>

<p>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue.svg" alt="License: Apache 2.0"></a>
  <a href="https://openjdk.org/projects/jdk/25/"><img src="https://img.shields.io/badge/Java-25%2B-orange" alt="Java 25+"></a>
  <a href="https://github.com/aether-framework/aether-proposals/actions/workflows/build.yml"><img src="https://github.com/aether-framework/aether-proposals/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  <a href="https://github.com/aether-framework/aether-proposals/releases/latest"><img src="https://img.shields.io/github/v/release/aether-framework/aether-proposals?include_prereleases&label=release&color=3685FF" alt="Latest release"></a>
</p>

</div>

## Overview

Aether Proposals is where a software project's larger changes are proposed, discussed and decided: JEP, PEP and
RFC-style proposals, the discussion around each, and the decision at the end, in one place instead of spread over a
repository, a mailing list and an issue tracker. A community or a company runs it on its own server; one server
carries many projects, public or private, and each project sets its own template, states and decision rules.

It is made for the people who write proposals, the people who review them, and the maintainers who decide, and for
the AI agents those people work with: every agent connects through MCP with exactly the rights of the person who let
it in.

<p align="center"><img src="docs/images/proposal.png" width="800" alt="A proposal with its state, positions and discussion"></p>

<details>
<summary>🖼️ More screenshots</summary>

| | |
|---|---|
| <img src="docs/images/project.png" alt="A project's proposals with search, saved views and a preview"> | <img src="docs/images/proposal-dark.png" alt="The proposal page in the dark theme"> |
| The proposals of a project: search, saved views and a preview | The same proposal in the dark theme |
| <img src="docs/images/history.png" alt="The version history of a proposal"> | <img src="docs/images/proposal-de.png" alt="The proposal page in German"> |
| The versions of a proposal | The interface in German |
| <img src="docs/images/discussions.png" alt="A project's discussions"> | <img src="docs/images/proposal-phone.png" width="260" alt="A proposal on a phone"> |
| Discussions next to the proposals | On a phone |

</details>

## 📋 Table of Contents

- [What Ships in 0.1.0](#-what-ships-in-010)
- [Requirements](#-requirements)
- [Running](#-running)
- [First Start](#-first-start)
- [Configuration](#-configuration)
- [Backup, Restore and Upgrade](#-backup-restore-and-upgrade)
- [AI Agents (MCP)](#-ai-agents-mcp)
- [Development](#-development)
- [Repository Layout](#-repository-layout)
- [Project Status](#-project-status)
- [Contributing](#-contributing)
- [Security](#-security)
- [License](#-license)

## 📦 What Ships in 0.1.0

| Area | What it does |
|---|---|
| Proposals | Drafts and published versions with a word-level diff, sections and fields from the project's template |
| Review | Positions (support, concern, objection), concerns that only their author resolves, review rounds, decisions with their reasons |
| Process | Per-project templates with states, transitions and groups, from a preset (simple, reviewed, staged) |
| Discussions | Topics next to the proposals, resolved or turned into a proposal |
| Staying informed | Inbox, watches, mail right away or as a daily digest, Atom feeds |
| Finding | Search across a project, saved views |
| Exchange | Import a folder of Markdown proposal files and export it back, in a format each project sets |
| Accounts | Open, invitation-only or closed registration; passwords, authenticator apps, passkeys; sign-in with OpenID Connect, GitLab, Gitea, Forgejo, Codeberg or GitHub |
| Agents | An MCP endpoint, with tokens that read, or read and change, for the person who created them |

The interface is in English and German. Everything the browser application shows comes from the server itself: no
CDN, web font host, tracker or embed.

## 🧰 Requirements

- **Docker with Compose**: the image brings Java, and [compose.yaml](compose.yaml) brings PostgreSQL.
- Or, without Docker: **Java 25** and **PostgreSQL** (tested with 18).
- To build from source: Maven 3.9.9 or newer and Node.js 22.18 or newer with npm.

## 🚀 Running

### 🐳 With Docker Compose

The image `ghcr.io/aether-framework/aether-proposals` runs on amd64 and arm64. [compose.yaml](compose.yaml) runs it
together with PostgreSQL:

```bash
mkdir aether-proposals && cd aether-proposals
curl -fsSLO https://raw.githubusercontent.com/aether-framework/aether-proposals/v0.1.2/compose.yaml
curl -fsSL https://raw.githubusercontent.com/aether-framework/aether-proposals/v0.1.2/.env.example -o .env
# in .env set POSTGRES_PASSWORD (openssl rand -hex 32), PROPOSALS_SECRET_KEY (openssl rand -base64 32)
# and, if you like, PROPOSALS_SETUP_TOKEN (else the server writes one to its log), then
docker compose up -d --wait
```

Aether Proposals then answers on `http://localhost:8080/`, **from this machine only**, so that nobody else can set it
up before you. `/actuator/health` answers `{"status":"UP"}` once the server and its database are ready.

The container runs as an unprivileged user on a read-only file system without capabilities; the database sits on a
network of its own and is not published. Everything stored lives in the named volume `database`.

To make it reachable for others, put a reverse proxy with HTTPS in front of it and set three values in `.env`:
`PROPOSALS_PUBLIC_ADDRESS` (the `https://` address people type), `PROPOSALS_TRUSTED_PROXIES` (the proxy's address
range, so the throttles of password guesses see the real client) and, if the proxy runs on another machine,
`PROPOSALS_BIND`. Leave `/api/v1/feeds/` out of the proxy's access log: private feed addresses carry a personal key.

A proxy that is itself a container on the same host (Caddy, Traefik, nginx in their own Compose project) cannot reach
the port bound to `127.0.0.1`, which is the container's own loopback there. Join it to this project's network instead
and leave `PROPOSALS_BIND` alone:

```yaml
# in the proxy's compose.yaml
services:
  proxy:
    networks: [aether-proposals]
networks:
  aether-proposals:
    name: aether-proposals_front
    external: true
```

The network takes the name of the Compose project, here `aether-proposals` after the folder of the checkout; in
Portainer it is the stack's name. The proxy then forwards to `http://app:8080`. Set `PROPOSALS_TRUSTED_PROXIES` to that network's range, which
`docker network inspect aether-proposals_front --format '{{(index .IPAM.Config 0).Subnet}}'` prints.

In **Portainer**, create a stack from `compose.yaml` (paste it, or point the stack at this repository) and set
`POSTGRES_PASSWORD`, `PROPOSALS_SECRET_KEY` and `PROPOSALS_SETUP_TOKEN` as its environment variables. The file names
Compose format 2.4, which the older Compose of Portainer reads as well as today's `docker compose` does. If Portainer
answers `unsupported options: map[mem_limit:…]`, its environment runs Docker Swarm: take
[compose.swarm.yaml](compose.swarm.yaml) instead, as the next section describes.

Mail (address confirmations at registration, notifications and daily digests) goes out once an SMTP server is set
in `.env`: `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` (default `587`, always STARTTLS), `SPRING_MAIL_USERNAME`,
`SPRING_MAIL_PASSWORD` and `PROPOSALS_MAIL_FROM`, the sender. These are the settings **Administration > Mail** means
when it says the mail server "is set in the server's environment"; after a change, `docker compose up -d` restarts the
server with them. Until a host is set, mails wait and the server works without them.

### 🐝 As a Docker Swarm stack

A Swarm, and Portainer on a Swarm environment, deploys stacks with `docker stack deploy`, which refuses parts of
`compose.yaml`. [compose.swarm.yaml](compose.swarm.yaml) runs the same image, database and settings as a stack:

```bash
curl -fsSLO https://raw.githubusercontent.com/aether-framework/aether-proposals/v0.1.2/compose.swarm.yaml
export POSTGRES_PASSWORD="$(openssl rand -hex 32)" PROPOSALS_SECRET_KEY="$(openssl rand -base64 32)"
docker stack deploy -c compose.swarm.yaml aether-proposals
```

Keep both values: the database keeps the password, and the server refuses to start with another secret key. In
Portainer, paste the file into a new stack (or point the stack at this repository with the compose path
`compose.swarm.yaml`) and set the same variables as for `compose.yaml` as the stack's environment variables.

What is different from `compose.yaml`:

- **The port is open on every address of the machine.** A stack cannot bind a port to `127.0.0.1`, so the server
  answers on port `PROPOSALS_PORT` (default `8080`) of the machine its task runs on. The port is published in host
  mode: let a reverse proxy forward to it (Caddy: `reverse_proxy <the machine's address>:8080`) and keep it closed to
  the internet in the machine's firewall. Run the first-run setup right after the first start, or set
  `PROPOSALS_SETUP_TOKEN`, so nobody else takes the fresh instance.
- **The proxy's address range.** Host mode keeps the address a connection comes from. A proxy that runs as a container
  reaches the port from a Docker network, usually inside `172.16.0.0/12`: set `PROPOSALS_TRUSTED_PROXIES` to that
  range (or the proxy's exact network) so the throttles of password guesses and the security log see the real client.
- **No waiting for the database.** A stack does not wait for a healthy database: on the first start the server fails
  a few times while PostgreSQL sets itself up, and Swarm starts it again until it comes up, usually within a minute
  or two.
- **One machine for the data.** The database keeps everything in the volume `aether-proposals_database` on the machine
  its task runs on. On a Swarm with several machines, pin both services to one of them with
  `deploy.placement.constraints` (for example `node.hostname == myhost`), or a restart elsewhere starts empty.

Updates work as with `compose.yaml`: the image tag `0.1` follows the fixes of 0.1, and **Pull and redeploy** in
Portainer (or `docker service update --image ghcr.io/aether-framework/aether-proposals:0.1 aether-proposals_app`)
brings a new one.

### ☕ Without Docker

Every [release](https://github.com/aether-framework/aether-proposals/releases) carries the server jar
(`proposals-server-<version>.jar`), `SHA256SUMS`, CycloneDX bills of materials, and a signature (`.asc`) beside every
file. Check what you downloaded before you run it:

```bash
sha256sum --check --ignore-missing SHA256SUMS
gh attestation verify proposals-server-0.1.0.jar --repo aether-framework/aether-proposals
gpg --import KEYS && gpg --verify proposals-server-0.1.0.jar.asc proposals-server-0.1.0.jar
```

Create an empty PostgreSQL database and a user that owns it; the server creates and updates the schema itself:

```bash
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/proposals \
SPRING_DATASOURCE_USERNAME=proposals SPRING_DATASOURCE_PASSWORD=secret \
PROPOSALS_SECRET_KEY="$(cat secret-key)" PROPOSALS_SETUP_TOKEN=choose-one \
java -jar proposals-server-0.1.0.jar
```

Stop it with Ctrl+C or SIGTERM; it closes the database cleanly.

## 🏁 First Start

A fresh server has no accounts. The browser opens **Set up this server**: you enter the setup token, name the server,
confirm the address people reach it at, create your administrator account and choose who may create an account
(only administrators, people you invite, or anybody). The setup token is the value of `PROPOSALS_SETUP_TOKEN`; without
one, the server draws a token at each start until the setup is done and writes it to its log, in the line "This
instance waits for its setup" (`docker compose logs app`).

Then create a project, pick a preset for its process, and invite the people who write, review and decide.

## ⚙️ Configuration

With Compose, settings go into `.env`; [.env.example](.env.example) explains each one. Without Compose, set them as
environment variables.

| Variable | Default | What it sets |
|---|---|---|
| `POSTGRES_PASSWORD` | (required) | The database password; with Compose stored in the database at the first start |
| `PROPOSALS_SECRET_KEY` | (required) | 32 random bytes or more in Base64. Encrypts waiting mails, authenticator secrets and provider client secrets; the server refuses to start with a different key than the database knows |
| `PROPOSALS_OLD_SECRET_KEYS` | empty | Earlier secret keys, comma-separated, still read after a change of key |
| `PROPOSALS_SETUP_TOKEN` | empty | The token the first-run setup must carry; empty: the server draws one at start and writes it to its log |
| `PROPOSALS_PUBLIC_ADDRESS` | empty | The address people type, such as `https://proposals.example.org`; links in mails start with it. An administrator can change it in the instance settings |
| `PROPOSALS_TRUSTED_PROXIES` | empty | Reverse proxies whose `X-Forwarded-For` the server believes, in CIDR notation |
| `PROPOSALS_NOTIFICATIONS_RETENTION` | `180d` | How long read inbox entries are kept; unread ones are always kept |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` | empty, `587` | The SMTP server, always with STARTTLS. Without a host no mail is sent; mails wait |
| `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | empty | The SMTP account |
| `PROPOSALS_MAIL_FROM` | the user name | The sender, such as `Aether Proposals <proposals@example.org>`. Required when a host is set, unless the user name is itself a mail address (with `apikey` and the like, set it); without one the server refuses to start and says so |
| `PROPOSALS_VERSION` | `0.1` | Compose only: the image tag. `0.1` follows the fixes of 0.1, `0.1.0` stays on that release |
| `PROPOSALS_BIND`, `PROPOSALS_PORT` | `127.0.0.1`, `8080` | Compose only: the address and port the server is published on |
| `PROPOSALS_MEMORY`, `POSTGRES_MEMORY` | `768m`, `512m` | Compose only: the memory limits of the two containers |

Rarely needed, and set the same way (in Compose, add them under `environment:` of the `app` service):

| Variable | Default | What it sets |
|---|---|---|
| `PROPOSALS_NOTIFICATIONS_DIGEST_HOUR` | `7` | The hour of the day (UTC) from which the daily digests go out |
| `PROPOSALS_MAIL_DIGEST_INTERVAL` | `1d` | A digest is sent once the oldest waiting notification is this old |
| `PROPOSALS_MAIL_MAX_TRIES` | `10` | How often a mail is tried before it counts as failed (10 tries take about 27 hours) |
| `PROPOSALS_MAIL_LIFETIME` | `3d` | How long a mail is worth sending; after it, it counts as failed unsent |
| `PROPOSALS_MAIL_RETENTION` | `30d` | How long sent and failed mails stay listed (without their text) |
| `SERVER_SERVLET_SESSION_TIMEOUT` | `8h` | A browser session ends after this long without use |
| `PROPOSALS_SESSION_MAX_LIFETIME` | `30d` | A browser session ends after this long, however busy |
| `PROPOSALS_SESSION_RECENT_CONFIRMATION` | `15m` | How long a sign-in counts as recent for changes that ask for a fresh confirmation |
| `PROPOSALS_PROVIDERS_ALLOW_LOOPBACK` | `false` | Allows sign-in providers on this machine |
| `PROPOSALS_PROVIDERS_ALLOW_PRIVATE_ADDRESSES` | `true` | Allows sign-in providers in private networks, such as a Keycloak beside the server |

## 💾 Backup, Restore and Upgrade

Everything Aether Proposals stores is in PostgreSQL. Keep a copy of `.env` as well: without the same
`PROPOSALS_SECRET_KEY` a restored database does not start.

```bash
# Backup, while the server runs
docker compose exec -T db pg_dump -U proposals -Fc proposals > proposals.dump

# Restore into an empty volume
docker compose down --volumes
docker compose up -d --wait db
docker compose exec -T db pg_restore -U proposals -d proposals --exit-on-error < proposals.dump
docker compose up -d --wait
```

`down --volumes` deletes the stored data; run it only with a backup at hand.

To upgrade, back up, then pull the new image and start it. The server migrates the database forward when it starts.
Going back to an older version on a migrated database is not supported: the way back is the backup.

```bash
docker compose pull
docker compose up -d --wait
```

With the default `PROPOSALS_VERSION=0.1` this brings the latest fixes of 0.1. For a new minor version, set it in
`.env` and read its section of [CHANGELOG.md](CHANGELOG.md) first.

## 🤖 AI Agents (MCP)

Aether Proposals is an MCP server at `<server address>/mcp` (Streamable HTTP). Each person creates tokens for their
own agents under **Agent tokens** in their account settings, for reading or for reading and changing, with a lifetime
an administrator can limit. The page shows the address and a ready command, for Claude Code for example:

```bash
claude mcp add --transport http aether-proposals https://proposals.example.org/mcp \
  --header "Authorization: Bearer <token>"
```

An agent acts with exactly the rights of the person who created its token: it reads what they may read and changes
what they may change. Everything it does is recorded as done by the agent for that person, and revoking the token
cuts it off at once. Its tools cover the work in the browser: projects, proposals, drafts and versions, positions,
reviews, state changes and decisions, discussions, members and invitations, the inbox, watches, saved views, search
and the exchange of files.

The REST API the browser application uses is described at `/api/openapi` on every server.

## 🔨 Development

Java 25, Maven 3.9.9 or newer and Node.js 22.18 or newer.

| What | Command |
|---|---|
| Everything, before a pull request | `mvn -B clean verify` |
| Checks of what you changed | `node scripts/check-changed.mjs --base develop` |
| Server without the web build | `mvn -B verify -pl proposals-server -am -Dproposals.web.skip` |
| The image from your checkout | `docker compose -f compose.yaml -f compose.build.yaml up -d --build --wait` |

`mvn -B clean verify` builds the browser application and the server, runs every check and test, and leaves the
server jar in `proposals-server/target/proposals-server-<version>.jar`. The tests start a real PostgreSQL from
binaries the build downloads (Linux or macOS); no database or container is needed. [CONTRIBUTING.md](CONTRIBUTING.md)
has the switches.

### The browser application against a real server

To work on the pages with hot reload and sample data:

```sh
mvn -B package -DskipTests                     # builds the jar the dev server starts
node scripts/dev-server.mjs                    # PostgreSQL and the server on 127.0.0.1:8080, until Ctrl+C
node scripts/dev-seed.mjs                      # in a second shell: account dev / dev-password-1234, project xini
cd proposals-web && npm run dev                # http://localhost:5173/p/xini
```

`dev-server.mjs` takes `--port` and `--database-port` to run beside other servers. With
`node scripts/dev-server.mjs --port 8091`, point the browser application at it with
`PROPOSALS_SERVER=http://127.0.0.1:8091 npm run dev`, and the seed with `--server`. The seed reads its
proposals from the test resources of the repository. Without any server, `/demo` shows a proposal with an invented
discussion.

The dev server keeps its PostgreSQL in `.dev/postgres` at the repository's root (ignored by git), so `mvn clean`
keeps your development data; delete that folder to start empty, or choose another with `--data <folder>`.
`--database <jdbc url>` (with `--user` and `--password`) uses a PostgreSQL of your own instead. The PostgreSQL
binaries come from `proposals-server/target/postgres`, which a server test run fills and `mvn clean` empties; the
script says how to get them back when they are missing.

### Before a release tag

The Docker workflow runs on pull requests and on pushes to `develop`, not on `main`; the image is published by the
run the Release workflow starts after the GitHub Release exists. So the Docker path must be green before a tag,
above all before the first one:

1. Push `develop` (or open a pull request) with the release commit and wait for the **Docker** workflow: **Jar**,
   both **Smoke test** jobs (amd64 and arm64) and **Image from the sources** green.
2. Start **Release** by hand with `dry_run` on: it builds and checks everything and publishes nothing.
3. Date the version's section in `CHANGELOG.md`, then push the tag `v<version>`.

## 📁 Repository Layout

| Path | Contents |
|---|---|
| `proposals-server` | The Spring Boot server: REST API, OpenAPI description, MCP endpoint, database migrations |
| `proposals-web` | The browser application (React, TypeScript, Vite), built into the server jar |
| `build-config` | Checkstyle and the license header |
| `deploy` | The health check of the Docker image |
| `scripts` | The checks of a change, the dev server and seed, the smoke tests of the image with Compose and Swarm |

## 🧭 Project Status

Aether Proposals is at 0.1.0: complete for what is listed above, and young. Semantic versioning applies from 0.1.0
onward; until 1.0 a minor release may change the REST API, the MCP tools or the configuration, and
[CHANGELOG.md](CHANGELOG.md) names every such change with the step to take. The database is always carried forward:
a new version migrates it when it starts.

## 🤝 Contributing

Contributions are welcome: code, tests, documentation, a translation, or a reproducer that turns a vague report into
a fixable one.

Start with **[CONTRIBUTING.md](CONTRIBUTING.md)**: what to install, the one command that has to stay green, and how a
change gets reviewed. Commits are signed off under the [DCO](DCO), and AI-assisted work is welcome under
[AI_USAGE.md](AI_USAGE.md). Everyone taking part follows the [Code of Conduct](CODE_OF_CONDUCT.md).

## 🔒 Security

Aether Proposals holds accounts, private projects and the tokens of agents. The [security policy](SECURITY.md) says
what is in scope, how fast we answer, and what stays the administrator's responsibility.

Report vulnerabilities **privately**:
[GitHub Security Advisories](https://github.com/aether-framework/aether-proposals/security/advisories/new) or
`security@splatgames.de`. Never in a public issue.

Release files are GPG signed. The public key is in [`KEYS`](KEYS), and its fingerprint is
`C6BE 25BF 2A46 39A6 7A49  1EBD 37B5 9B93 DC75 6EE8`.

## 📄 License

Released under the [Apache License 2.0](LICENSE); see [NOTICE](NOTICE).

Copyright 2026 [Splatgames.de Software](https://software.splatgames.de) and Contributors.
