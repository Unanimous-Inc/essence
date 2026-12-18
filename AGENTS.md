# AGENTS.md

Essence — a rebranded, extended fork of the EssentialsX plugin suite for Paper and Spigot
servers (160+ commands, homes, warps, kits, economy, moderation, chat, spawn control),
plus a built-in command GUI and native target selectors. GPL-3.0-or-later.

Full codebase map: [`docs/CODEBASE_INDEX.md`](docs/CODEBASE_INDEX.md). Read it before
touching anything outside the file you were pointed at.

## Setup commands

Gradle wrapper, no local Gradle needed. JDK 25 toolchain is auto-provisioned by the
foojay resolver; produced jars target Java 8.

- Build all jars: `./gradlew build` → jars land in `jars/`
- Unit tests:      `./gradlew test` (or `./gradlew :Essence:test`)
- Dev server:      `./gradlew :runServer` (note the leading colon; run dir is `run/`)
- Dev server with addons: `./gradlew :runServer -PrunModules=discord,xmpp`
- Dev server, every module: `./gradlew runAll`
- Regenerate command/permission/version data: `./gradlew commandData versionData` → `generated/`
- Clean: `./gradlew clean` (also removes `bin/`, `jars/`, `test-tmp/`, `generated/`)

## Project layout

- `Essence/` — core plugin. Main class `dev.essence.core.Essence`; every command, listener and
  store lives in `Essence/src/main/java/dev/essence/core/`. The commands and every permission node
  they or the listeners check are declared in `Essence/src/main/resources/plugin.yml` — count them
  there, not here: numbers copied into this file went stale twice, and both lists grow with every
  feature.
- `EssenceDiscord/`, `EssenceXMPP/` — addon plugins, each `depend: [Essence]` and each
  `api-version: "1.13"`. Discord account linking lives inside `EssenceDiscord/`. AntiBuild, Chat, GeoIP and
  Protect are no longer separate plugins; they live in `Essence/` under
  `dev.essence.core.antibuild`, `core.chat`, `core.geoip` and `core.protect`.
  There is no spawn module: spawn handling lives in `Essence/src/main/java/dev/essence/core/spawn/`.
  `/spawn` teleports to the warp named `spawn`, `/setspawn` is shorthand for `/setwarp spawn`,
  and respawn / spawn-on-join / first-join logic resolves spawn points from warps.
- `providers/` — `BaseProviders` (interfaces + modern/Bukkit impls), `PaperProvider`,
  `NMSReflectionProvider`, `1_8Provider`, `1_12Provider`. All five are shaded into the
  core jar; they are compile-time modules, not runtime jars.
- `build-logic/` — Kotlin DSL convention plugins (`essence.base-conventions`,
  `essence.module-conventions`, `essence.shadow-module`, `essence.parent-build-logic`)
  and custom tasks. Build behaviour lives here, not in module build files.
- `.claude/skills/mc-update/SKILL.md` — required reading before any Minecraft/Paper
  version bump or new vanilla content (mobs, items, enchantments, API changes).
- `docs/CODEBASE_INDEX.md` — package map, bootstrap sequence, feature walkthroughs, risks.

## Code style

Checkstyle 8.36.2 runs as part of `build` with `severity=error`
(`.checkstyle/checkstyle.xml`, suppressions in `.checkstyle/suppressions.xml`).
Rules that fail builds: `FinalLocalVariable`, `RequireThis`, `UnusedImports`,
`AvoidStarImport`, `EmptyLineSeparator` (no double blank lines), `Indentation`,
`NewlineAtEndOfFile`, no tab characters, `FinalClass`, `HideUtilityClassConstructor`,
`UnnecessaryParentheses`, no `sun.*`/`jdk.*`/`com.sun.*` imports, and Javadoc on
everything under `dev/essence/api/**` (suppressed everywhere else).

- No star imports; prefer `final` on locals and parameters; use `this.` for fields.
- New files need the GPL header — copy the block at the top of
  `Essence/src/main/java/dev/essence/core/gui/GuiCommandRegistry.java`.
- Comments explain *why*; upstream-derived files keep their original state.

## Testing instructions

- JUnit 5 + Mockito + MockBukkit (`mockbukkit-v1.21`), configured in
  `build-logic/src/main/kotlin/essence.base-conventions.gradle.kts`.
- The suite lives in `Essence/src/test/java/dev/essence/core/`, in subpackages that
  mirror the code they cover — `bossbar/`, `commands/`, `config/`, `gui/`, `metrics/`,
  `perm/`, `selectors/`, `spawn/`, `textreader/`, `trade/`, `updatecheck/`, `utils/` —
  plus the root package for economy, users, storage, worth, warnings, mail, paging and
  reply routing. Add a test next to the code it covers in the same subpackage.
- Record no tally in this file or any other document that outlives a merge: a test class
  lands most days, so a literal number is wrong within hours. The JUnit report
  `build-pr.yml` publishes is the authority for how many classes and methods ran at a
  given head. A count in a PR body or a review comment is fine when it names the commit
  and the command that produced it.
- Tests run against paper-api `1.21.8-R0.1-SNAPSHOT` even though compilation targets
  `26.4.build.66-alpha`; the substitution is deliberate.
- Coverage is deep over core's pure logic and thin wherever a live server is needed.
  There are **no** tests for the 2 addon modules (`EssenceDiscord`, `EssenceXMPP`) or the
  5 `providers/` modules, and all but a handful of the ~160 commands in `plugin.yml` are
  untested. Signs, items/crafting, placeholders, geoip lookups, teleport warmups and the
  legacy API events are likewise uncovered. Legacy servers (1.8.8 / 1.12.2) are untested
  — validate there by hand when touching providers or version gates.
- `User.isAuthorized` returns false whenever `Essence.TESTING` is set, whatever
  attachments the mock player holds, so permission gates (`essence.trade.exempt`,
  `essence.bounty.exempt`, the command gate itself) cannot be exercised as permitted
  while it is set. Drive a permission-gated command from the console
  (`new CommandSource(ess, server.getConsoleSender())`) or through the command's `run`
  overload; `server.dispatchCommand` as a player can only ever prove the denial. For an
  allowed path, clear `Essence.TESTING` around the case and restore it afterwards.
- `op()` is not a shortcut to "permitted": an operator mock player holds every
  `default: op` node, including `essence.sell.multiplier.<multiplier>`, so a test that
  ops a player and asserts a number can pass with the wrong number. Grant the exact node
  the case needs with `player.addAttachment(ess, node, true)` instead.
- `sendTl` formats a boxed number with thousands separators, so passing an `int` into a
  translated message renders `107,374,182`. Do not assert prose that contains a number,
  and pass text when the number must read as typed.
- An entity added while the server holds no world gets a null-world `Location`, so a
  command touching `user.getWorld()` needs `server.addSimpleWorld(...)` in `@BeforeAll`.
- `PlayerKickEvent#getReason()` is not the text the command set. MockBukkit's
  `PlayerMock#kickPlayer(String)` builds the event with its own `Plugin` component as the
  reason and the text you passed as the leave message, so a test that asserts the reason
  reads `Plugin` and fails. Assert `leaveMessage()`, or the reason only after checking
  which of the two fields holds your text.
- `broadcastTl(sender, permission, tlKey, ...)` reaches nobody in a test, not even a
  player holding the node: that overload excludes every user for whom
  `!isAuthorized(permission)` holds, and while `Essence.TESTING` is set `isAuthorized`
  answers false for every node, so the notice the command really does send never arrives.
  The ban commands build the same predicate by hand and behave the same way. Clear
  `Essence.TESTING` around the case and restore it afterwards; unlike the permission trap
  above, driving from the console does not help, because the gate that fails here belongs
  to the recipients rather than the sender.
- `StorageTest` asserts a real disk round-trip for homes and balance, but only for one
  user file; it is not proof that every userdata field persists.
- A test that has never been seen to fail is a claim, not evidence: push the test alone,
  or revert the production change over a green head, and record the failing run before
  the fix. The red run only counts with the test present and the production change
  absent: opening a PR from a working tree stages the test and the fix together, so the
  first run comes out green and proves nothing. Stage the test by itself, or revert only
  the production file over a green head, record that run, then put the file back.
- PR checks build the merge ref (`refs/pull/<n>/merge`), not your head: the checkout is
  `Merge <your head> into <main at that moment>`, so a run before and a run after
  another PR lands are not comparable by their totals. Compare the failing test
  **names**, not the counts.
- A green build can still carry a note. `build-pr.yml` runs `./gradlew build`, which
  runs the checkstyle tasks, and `.checkstyle/checkstyle.xml` declares
  `AvoidEscapedUnicodeCharacters` at `info` severity: that violation logs an INFO line
  and `Checkstyle violations by severity: [info:1]` in the build log without failing
  the job. Grep the build log for `violation` before calling a diff clean.
- All tests must pass before opening a PR.

## PR & commit conventions

- Default branch is `main`; branch from it and never push to it directly.
- Conventional Commits (`feat:`, `fix:`, `docs:`, `refactor:`, `chore:`, `ci:`).
- Open PRs with `gh pr create` and fill the `bug-fix` / `new-feature` template
  (closes-#nnnn, OS, Java version, demo). Keep one feature per PR; features need a
  prior issue or discussion, bug fixes need a filed report (`CONTRIBUTING.md`).
- **CI coverage:** `build-pr.yml` runs on pull requests to `main`, and `release.yml`
  runs on pushes to `main` and on `v*` tags. `build-master.yml` still gates on `2.x` /
  `dev/*` and never runs on this repository. Run `./gradlew build` locally as well.

## Security & licensing

- Never commit secrets; CI secrets (`ESSENCE_DEPLOY_*`, `NETLIFY_*`, `R2_*`) are
  referenced only from workflow env.
- Contributions are licensed GPL-3.0-or-later. Essence is a derivative of EssentialsX:
  keep upstream attribution intact and update `NOTICE` when adding upstream-derived
  code. It cannot be relicensed under a more permissive license.
- Shipped config, messages and docs link to `github.com/Unanimous-Inc/essence`. The
  placeholders that remain are the Maven publish URLs in `build-logic` (the `publish`
  task is gated off) and the `example.com` sentinel in the XMPP config — leave both,
  and do not add new placeholder domains.
