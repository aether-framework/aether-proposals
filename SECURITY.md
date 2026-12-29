# 🔒 Security Policy

Aether Proposals is published by Splatgames.de Software. This policy covers Aether Proposals itself: the original
software as Splatgames.de Software publishes it in this repository and its releases.

Aether Proposals is a server that a community or a company runs for its projects. It holds accounts with their
passwords, second factors and passkeys, private projects with their proposals and discussions, the client secrets of
sign-in providers, and the tokens of AI agents that read and write on behalf of the people who created them. A
vulnerability in it is a risk to that data, and we treat every report that way.

---

## 📅 Supported Versions

| Version | Support status   | End of support |
|---------|------------------|----------------|
| 0.1.x   | ✅ Active support | -              |

Security fixes are released for the latest minor line. If you are on an older one, **upgrade before reporting**: the
fix will be published for the current line only. A newer server migrates the database of an older one forward.

---

## 🚨 Reporting a Vulnerability

Report privately. Please do **not** open a public issue for a vulnerability.

- **GitHub Security Advisories**: https://github.com/aether-framework/aether-proposals/security/advisories/new
- **Email**: `security@splatgames.de`

A useful report names:

- the Aether Proposals version (the image tag, or the version in the name of the jar);
- what you found and what an attacker could do with it;
- how to reproduce it, as short as you can make it;
- whether the vulnerability is already known to others.

Reports in English or German are welcome.

### ⏱️ Response times

| Severity                 | Acknowledgment | Fix timeline |
|--------------------------|----------------|--------------|
| Critical (CVSS 9.0-10.0) | 24 hours       | 72 hours     |
| High (CVSS 7.0-8.9)      | 48 hours       | 14 days      |
| Medium (CVSS 4.0-6.9)    | 48 hours       | 30 days      |
| Low (CVSS 0.1-3.9)       | 72 hours       | Next release |

### 🤝 Disclosure process

1. You report privately.
2. We acknowledge within the window above.
3. We confirm the issue and agree a fix timeline with you.
4. The fix is released, and an advisory is published.
5. Public disclosure follows the release, crediting you if you want to be credited.

We follow coordinated disclosure and will not publish before a fix is available, unless the issue is already public.

---

## 🎯 What this policy covers

- Vulnerabilities in the server, its browser application, its MCP endpoint and the Docker image published with it.
- Vulnerabilities in a third-party library as Aether Proposals uses it. A vulnerability in the library itself also
  belongs with its maintainers.

It does not cover a particular server: questions about its accounts, its data or how it is run go to the people who
run it.

These are documented behavior rather than vulnerabilities:

- An administrator of a server reading or changing what is stored on it.
- Anybody reading a public project, its proposals and its discussions, signed in or not.
- An AI agent doing what its token allows: what the person who created the token may do, and only reading if the
  token was created for reading.
- A fresh server being set up by whoever can read its log: without `PROPOSALS_SETUP_TOKEN` the server writes the setup
  token it draws there. Keep the log as private as the token.

A way around a permission the server checks (a project's visibility, a role, a decider's right, an agent token's
scope), a way to read another person's data or a private project, or a way to take over an account or a session
**is** in scope.

---

## 📦 Supply chain

### Release artifacts

Every release is built from its tag by the release workflow of this repository, never on a person's machine.

- **GitHub Releases** carry the server jar, `SHA256SUMS` and CycloneDX bills of materials (SBOM) of the Java and the
  browser side. Every file is **GPG signed** (an `.asc` beside it) and has a build provenance attestation, which ties
  it to the workflow run and the commit it was built from:

  ```bash
  sha256sum --check --ignore-missing SHA256SUMS
  gpg --verify proposals-server-0.1.0.jar.asc proposals-server-0.1.0.jar
  gh attestation verify proposals-server-0.1.0.jar --repo aether-framework/aether-proposals
  ```

- **The Docker image** `ghcr.io/aether-framework/aether-proposals` holds exactly that jar: the image workflow takes it
  from the GitHub Release and checks it against `SHA256SUMS` and its attestation before it builds. The image carries
  an attestation of its own:

  ```bash
  gh attestation verify oci://ghcr.io/aether-framework/aether-proposals:0.1.0 --repo aether-framework/aether-proposals
  ```

An unsigned or unverifiable artifact claiming to be an official release **must not be trusted**.

### 🔑 Signing keys

The public key is in [`KEYS`](KEYS) at the root of this repository. It is the release key of the Aether family.

| | |
|---|---|
| Owner | `Splatgames.de Software CI Release Signing <release@splatgames.de>` |
| Fingerprint | `C6BE 25BF 2A46 39A6 7A49  1EBD 37B5 9B93 DC75 6EE8` |
| Key ID | `37B59B93DC756EE8` |
| Type | RSA 4096, created 2026-01-11, no expiry |

```bash
gpg --import KEYS
gpg --fingerprint 37B59B93DC756EE8
```

**Check the fingerprint against a source that is not this repository.** A `KEYS` file and the signatures it validates
can be replaced by the same person in the same push, so importing it and verifying against it proves only that the two
agree. The same key is published on `keyserver.ubuntu.com`:

```bash
gpg --keyserver keyserver.ubuntu.com --recv-keys 37B59B93DC756EE8
```

- Releases are signed by a key that belongs to the release pipeline rather than to a person. The address on it is a
  role, not a mailbox a human reads; vulnerability reports go to `security@splatgames.de`.
- Private key material is never committed to this repository. It is held as a secret and reaches the build only as an
  environment variable. `KEYS` carries the public half alone.

### 🔍 Automated checks

- **Dependency Review**: flags a dependency change in a pull request that brings in a known vulnerability.
- **OWASP Dependency-Check**: once a week, every Java library of the build against the National Vulnerability
  Database.
- **Dependabot**: Maven, npm and GitHub Actions updates, each at least two weeks old before it is proposed.

---

## 🍴 Modified versions

This policy and the contact above apply to the original software only. Whoever distributes a modified version (a
fork) is responsible for its security, its notices and its contact, and must keep the obligations of the Apache
License, Version 2.0.

---

## 🔬 Security Audits

Audits are welcome.

- Write to `security@splatgames.de` before you start.
- Follow responsible disclosure.
- Researchers are credited with their permission.

---

Thank you for helping keep **Aether Proposals** and the people who rely on it safe. 💜
