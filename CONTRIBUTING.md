# 🤝 Contributing to Aether Proposals

Thank you for being here. This page is the short version: what you need installed, the one command that has to stay
green, the faster checks to run while you work, and how a change gets in.

The long form of the rules for code, JavaDoc, TSDoc, the REST API, tests and commits is
[CONVENTIONS.md](CONVENTIONS.md). A change is measured against it.

---

## 🔧 What you need

| | |
|---|---|
| JDK | **25 or newer** |
| Maven | **3.9.9 or newer** |
| Node.js | **22.18 or newer**, with npm, on the `PATH` (Maven builds the browser application through it) |
| PostgreSQL | nothing to install: the build downloads it for the tests (Linux or macOS, see below) |

The enforcer stops the build on an older JDK or Maven, with a message that says which rule you tripped.

---

## 🚀 Getting started

```bash
git clone https://github.com/aether-framework/aether-proposals.git
cd aether-proposals
mvn -B clean verify
```

That is **the gate**. It builds the browser application and the server and runs everything: Error Prone with Aether
Style Guard and every warning an error, javac doclint over every visibility, Checkstyle, the JavaDoc tool, the
enforcer rules, every server test on PostgreSQL, the tests of the finished jar, and for `proposals-web` the
license-header check, ESLint with the TSDoc rules, the type check, the tests and the Vite build. Every pull request
has to pass it.

`mvn install` installs nothing on purpose (the reactor builds every module itself); `-Dmaven.install.skip=false`
installs when you need it.

To run what you built, see [Running](README.md#-running) in the README: the server jar is
`proposals-server/target/proposals-server-<version>.jar`.

---

## ⚡ While you work

Run less than the gate after every change:

```bash
node scripts/check-changed.mjs --base develop
```

It finds the files you changed against `develop` (committed, staged, unstaged and untracked), maps them to the Maven
modules and the web application they belong to, and runs only their checks and the tests near the change. `--list`
prints the plan without running it, `--all` runs every test of what changed.

| What you want | What to run |
|---|---|
| The checks of what changed | `node scripts/check-changed.mjs --base develop` |
| One server test class | `mvn -B test -pl proposals-server -am -Dproposals.web.skip -Dproposals.tests=**/MigrationTest.java` |
| A backend-only build | add `-Dproposals.web.skip` |
| The browser application alone | `npm run verify --workspace @aether-proposals/web` |
| The browser application with hot reload | see [Development](README.md#-development) in the README |
| The long run before a release | `mvn -B clean verify -Dproposals.seeds=all` |

### How the server's tests run

The server's tests run on a real PostgreSQL 18. Nothing is installed: the build downloads the binaries for your
platform from Maven Central, checks their pinned SHA-256 and unpacks them under `target`. Every test JVM starts its own
server on a random loopback port, every test class gets a fresh database, and everything is removed when the JVM ends.
This needs Linux or macOS on amd64 or arm64, and a build that does not run as root. There is no test database to fall
back on, so the server's tests do not run on Windows; use WSL there.

| Switch | Effect |
|---|---|
| `-Dproposals.test.forks=N` | the number of test JVMs side by side (default 4, each with its own PostgreSQL and about 1 GB) |
| `-Dproposals.tests=<pattern>` | the test classes to run, such as `**/MigrationTest.java`; a list needs commas |
| `-Dproposals.web.skip` | builds the server alone: no npm, and a jar without the browser application |
| `-DskipTests` | skips the tests |

### Seeded tests

The model-based tests run a fixed share of their seeds, the same on every run. `-Dproposals.seeds=all` runs every seed
(the long run). A failing seed is printed with the test and fails the same way on every run.

---

## 📝 Documentation is part of the change

Code without complete documentation is unfinished, whatever its visibility:

- every Java type, field, constructor and method carries complete JavaDoc (CONVENTIONS.md section 3);
- every TypeScript export carries TSDoc (section 6);
- every REST endpoint is fully described for OpenAPI;
- a change people notice gets an entry under `Unreleased` in [CHANGELOG.md](CHANGELOG.md).

The build checks most of it. A reviewer checks the rest.

### Changes to the browser application

Keep a change consistent with the screens around it and the components in `proposals-web/src/ui`. Every word goes
through the translation files, English and German complete. Nothing is loaded from other servers: no CDN, web font host,
tracker or embed. Check a change with the keyboard, at narrow widths and in both color schemes, and attach a screenshot
to the pull request.

---

## 🌿 Branching

Aether Proposals follows the Aether family's Git Flow model.

| Branch | What it is |
|---|---|
| `main` | Released code. Protected; only release and hotfix branches merge into it |
| `develop` | The integration branch. **Open your pull request against this one** |
| `feature/<name>` | A new capability |
| `bugfix/<name>` | A fix for something on `develop` |
| `release/<version>` | Stabilizing a release |
| `hotfix/<version>` | An urgent fix on top of a release |

If you open a pull request against `main` by mistake (GitHub offers it as the default base, so it is an easy one to
make), it is moved to `develop` automatically and told why. Nothing is wrong with your change when that happens.

### Versions

Aether Proposals uses [Semantic Versioning](https://semver.org/). While the version starts with `0.`:

- a **minor** release (0.2.0) may change the REST API, the MCP tools, the exchange format or the configuration;
- a **patch** release (0.1.1) only fixes and never breaks anything;
- a pre-release is named like `0.2.0-rc.1`.

The database is always migrated forward: a newer server reads what an older one wrote. A committed migration is never
edited; a change to the schema is a new one.

---

## 🔁 How a change gets in

1. **Open an issue first** for anything larger than a fix. It is much cheaper to agree on the shape before the code
   exists.
2. **Fork and branch** from `develop`.
3. **Write the change, and the test that fails without it.** A test that passes both before and after a fix protects
   nothing. Where data can be lost, test the invariant (nothing a person wrote disappears), not only the happy path.
4. **Document it** (see above).
5. **Run the gate.** `mvn -B clean verify`.
6. **Sign off your commits**: `git commit -s`, certifying the [DCO](DCO).
7. **Open the pull request** against `develop` and fill in the template.

### Commit messages

The subject says what the change does, in the imperative, as a sentence with a closing period. The body explains
*why*; the diff already shows what. If a commit fixes an issue, name it.

```
Keep a concern open when its proposal gets a new version.

Publishing a version resolved every open concern of the old one,
so an objection nobody had answered disappeared from the review.

Fixes #123.

Signed-off-by: Your Name <you@example.com>
```

---

## 🤖 AI-assisted contributions

Aether Proposals is developed with AI assistance and says so. There are rules about it, and they are about
accountability rather than about the tool: see [AI_USAGE.md](AI_USAGE.md). The pull request template has a disclosure
checkbox; checking it tells a reviewer where to look hardest, and is never held against a change.

---

## 🚫 What a change never does

- Deletes, skips or weakens a test to make a gate pass. If a gate fails for a reason that is not your change, say so
  and stop.
- Changes code to make a comment or a documentation page correct.
- Adds a dependency, in any scope, without a reason the pull request states. Every new dependency needs a maintainer's
  approval before it is merged.
- Changes the database without a migration, or edits a migration that is already committed.

---

## 📢 Need help?

- The [README](README.md): running a server, configuration, backups, upgrades and agents.
- [Open a question issue](https://github.com/aether-framework/aether-proposals/issues/new/choose).
- Security problems go to `security@splatgames.de`, never to a public issue. See [SECURITY.md](SECURITY.md).

Everyone taking part is expected to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

💬 **Happy proposing!**
