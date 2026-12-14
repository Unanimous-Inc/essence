# Security Policy

Essence runs with the full privileges of the server operator, and a bug in it can expose
player data or take a server down. Please report security problems privately rather than in
public.

## Reporting a vulnerability

**A public issue is not the way to report a vulnerability.** Do not open an issue, a pull
request or a discussion about it — that tells everyone about the flaw before there is a fix.

The primary route is a private security advisory on GitHub:

<https://github.com/Unanimous-Inc/essence/security/advisories/new>

That link works even when the repository's "Report a vulnerability" button is not enabled
under the Security tab. If you cannot reach it for any reason, contact the maintainers through
the [issue tracker](https://github.com/Unanimous-Inc/essence/issues) and ask for a private
channel — without describing the vulnerability in the public issue itself.

## What to include

- The Essence version you run (or the commit you built from), plus the server platform and
  Minecraft version.
- What an attacker gains and the preconditions: permission nodes, installed plugins,
  configuration options.
- The smallest sequence of steps that reproduces the problem, or a proof-of-concept command
  sequence.
- Any logs, stack traces or configuration files that matter, with player data and credentials
  removed.

## Scope

In scope:

- The core plugin in `Essence/` — commands, permissions, target selectors, the command GUI,
  economy, storage and the network endpoints it opens.
- The `EssenceDiscord/` and `EssenceXMPP/` addons, including account linking and token handling.
- The workflows in `.github/workflows/` and the release pipeline they drive: supply chain,
  artifact integrity and secret handling.

Out of scope:

- Vulnerabilities in Paper, Spigot, CraftBukkit or other plugins. Those belong with their own
  maintainers, though a rough write-up of the interaction is welcome if Essence makes them
  worse.
- Problems that require the reporter to already hold operator access on the server, unless they
  demonstrate a privilege escalation that an operator should still know about.
- Reports against a Minecraft or Java version that is not on the supported list in
  [README.md](README.md). They will be read, but a fix is not promised.

## What to expect

Essence is a small, volunteer-maintained project with no paid security team, so we cannot
promise a response time or a fix by any particular date. What we will do is real, if
unhurried:

- Acknowledge the report and say whether we can reproduce it.
- Keep you posted while a fix is worked on, and tell you plainly if we conclude it is not a
  vulnerability.
- Credit you in the advisory and the release notes, unless you would rather stay anonymous.
- Publish a fix in the next release and only then write the problem up publicly, where a public
  write-up makes sense.

There is no bug bounty.

## Supported versions

Security fixes land on the latest release only. If you run an older build, please check the
problem against the current version before reporting it.
