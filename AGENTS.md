# AGENTS.md

Essence — a rebranded, extended fork of the EssentialsX plugin suite for Paper and Spigot
servers (160+ commands, homes, warps, kits, economy, moderation, chat, spawn control),
plus a built-in command GUI and native target selectors. GPL-3.0-only.

Full codebase map: [`docs/CODEBASE_INDEX.md`](docs/CODEBASE_INDEX.md). Read it before
touching anything outside the file you were pointed at.

## Setup commands

Gradle wrapper, no local Gradle needed. JDK 25 toolchain is auto-provisioned by the
foojay resolver; produced jars target Java 8.

- Build all jars: `./gradlew build` → jars land in `jars/`
- Unit tests:      `./gradlew test` (or `./gradlew :Essence:test`)
- Dev server:      `./gradlew :runServer` (note the leading colon; run dir is `run/`)
- Dev server with addons: `./gradlew :runServer -PrunModules=chat,protect`
- Dev server, every module: `./gradlew runAll`
- Regenerate command/permission/version data: `./gradlew commandData versionData` → `generated/`
- Clean: `./gradlew clean` (also removes `bin/`, `jars/`, `test-tmp/`, `generated/`)

## Project layout

- `Essence/` — core plugin. Main class `dev.essence.core.Essence`; ~427 Java files,
  154 commands and 466 permissions declared in `Essence/src/main/resources/plugin.yml`.
- `EssenceAntiBuild/`, `EssenceChat/`, `EssenceDiscord/`, `EssenceDiscordLink/`,
  `EssenceGeoIP/`, `EssenceProtect/`, `EssenceXMPP/` — addon plugins, each
  `depend: [Essence]` (Protect is `softdepend`) and each `api-version: "1.13"`.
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
- 13 test classes / 46 tests, all in `Essence/src/test/java/dev/essence/core/`.
  Add tests next to the existing ones in that tree.
- Tests run against paper-api `1.21.8-R0.1-SNAPSHOT` even though compilation targets
  `26.3-pre-2`; the substitution is deliberate.
- There are **no** tests for the 8 addon modules or the 5 provider modules, and 151 of
  154 commands are untested. Legacy servers (1.8.8 / 1.12.2) are untested — validate
  there by hand when touching providers or version gates.
- `StorageTest` asserts nothing (timing only); do not treat a green run as proof that
  userdata persistence works.
- All tests must pass before opening a PR.

## PR & commit conventions

- Default branch is `main`; branch from it and never push to it directly.
- Conventional Commits (`feat:`, `fix:`, `docs:`, `refactor:`, `chore:`, `ci:`).
- Open PRs with `gh pr create` and fill the `bug-fix` / `new-feature` template
  (closes-#nnnn, OS, Java version, demo). Keep one feature per PR; features need a
  prior issue or discussion, bug fixes need a filed report (`CONTRIBUTING.md`).
- **Known gap:** every workflow in `.github/workflows/` gates on `2.x` / `mc/*` /
  `dev/*`, but only `main` exists — CI does not run on this repo's branches. Run
  `./gradlew build` locally and do not assume a green PR check.

## Security & licensing

- Never commit secrets; CI secrets (`ESSENCE_DEPLOY_*`, `NETLIFY_*`, `R2_*`,
  `GIST_TOKEN`) are referenced only from workflow env.
- Contributions are licensed GPL-3.0-only. Essence is a derivative of EssentialsX:
  keep upstream attribution intact and update `NOTICE` when adding upstream-derived
  code. It cannot be relicensed.
- Placeholder domains are still present in shipped config
  (`repo.example.com`, `example.com/essence`, `translate.example.com`) — do not
  propagate them into new files; replace them if you touch those lines.
