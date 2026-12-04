# Release notes — Unreleased

Changes on `main` / `feat/spawn-into-core` relative to `fa9c7c4`. No tag exists yet, so the
build version still reads `1.0.0-dev+null-<sha>`; pushing a `v*` tag gives a clean version
string and a real release.

## Highlights

### Spawn is now part of the core plugin

The separate **EssenceSpawn** plugin is gone. Everything it did now ships in the main
Essence jar, and spawn points are ordinary warps.

- `/spawn` teleports you — or another player with `essence.spawn.others` — to the warp named
  `spawn`. If that warp does not exist you get `Spawn has not been set or defined. Set it
  with /setwarp spawn.` instead of a teleport failure.
- `/setspawn` is shorthand for `/setwarp spawn`. Arguments are ignored, so it can never
  create an unrelated warp by accident.
- Respawn handling (`respawn-at-home`, bed/anchor respawn with the 1.16.1 and 1.20.4 gates,
  random respawn), spawn-on-join and the first-join announce/kit/teleport all still work.
  They resolve their location from warps: a warp named after the configured group, then the
  warp `spawn`, then the first normal world's spawn point.
- `/spawn` still fires `UserTeleportSpawnEvent`, and it still goes through the normal warp
  path (`UserWarpEvent`, command cost, per-warp permission).

### `/x` — sudo for yourself

`/x` sends chat as you, or runs commands as you, with `/sudo`'s syntax minus the target:

- `/x hii` sends "hii" as chat. Plain text is always chat, no prefix needed.
- `/x /gamemode creative` runs the command as you. A leading slash is what makes a part a command.
- `/x c:hello` (or `chat:hello`) forces chat, for messages whose first word is a command name.
- `/x hii | /spawn` runs several parts in order, separated by `|`.

`/sudo` deliberately refuses to target yourself; `/x` is the sanctioned way to do it.
Nothing is bypassed — you are the target, so your own permissions, mutes and chat plugins
apply exactly as they would for typed input. Alias `ex`, permission `essence.x`.

### `/dupe` — alias for `/more`

`/dupe [amount]` (and `/edupe`) fills the held item stack to maximum, or adds the amount you
give. It is an alias of `/more` and keeps that command's permission (`essence.more`),
oversized-stack handling and item-spawn blacklist.

### Release automation

A new workflow builds every plugin jar and publishes them as GitHub release assets:

- pushes to `main` refresh a rolling `latest` prerelease;
- `v*` tags create a real release;
- a release published by hand gets the jars attached;
- `workflow_dispatch` can target any existing tag.

## Breaking changes

1. **Delete the EssenceSpawn jar.** It no longer exists; leaving it installed alongside the
   new core will register a duplicate `/spawn` and `/setspawn`.
2. **`spawn.yml` is no longer read.** Spawn points are warps now. If you used
   `/setspawn <group>`, create a warp with the same name — for example `/setwarp newbies` for
   `newbies.spawnpoint: newbies`, and `/setwarp guests` for `spawn-on-join: guests`. Anything
   unresolved falls back to the `spawn` warp, then the world spawn.
3. **`/setspawn <group>` no longer takes a group.** It always sets the warp `spawn`.
4. **Permissions moved to the core plugin.** `essence.spawn`, `essence.spawn.others`,
   `essence.setspawn` and `essence.spawn-on-join.exempt` are now declared by Essence itself.
   Existing grants keep working; the nodes are unchanged.
5. **`IEssenceSpawn` is gone.** It extended `Plugin` and only made sense for a separate
   plugin. Use `IEssence#getWarps()` instead.
6. **The spawn module's bStats chart (id 3817) is no longer reported.** Core metrics are
   unaffected.
7. **`/x` now needs a leading slash to run a command.** `/x gamemode creative` used to run the
   command; it now sends "gamemode creative" as chat. Write `/x /gamemode creative` instead.
   `c:` / `chat:` still force chat, and `/sudo` and powertools are unchanged.

`UserTeleportSpawnEvent` keeps its fully-qualified name (`dev.essence.api.v2.events`) and now
ships in the core jar, so plugins compiled against the old module keep working.

## Verification

- `./gradlew build` passes on JDK 25: **0 checkstyle violations**, **49/49 unit tests**
  (`CommandxTest` covers the new `/x` chat/command routing).
- The core jar contains `Commandspawn`, `Commandsetspawn`, `SpawnListener`, `SpawnLocations`,
  `Commandx` and `UserTeleportSpawnEvent`; no EssenceSpawn jar is produced.
- `plugin.yml` now declares **157 commands** and **471 permissions** (was 154 and 466).

## Not verified

- **No in-game testing.** Nothing here was exercised on a running server — no Paper, Spigot,
  1.12.2 or 1.8.8 check. The spawn relocation and `/x` are verified by compilation, unit
  tests and code review only.
- **The release workflow has never run.** It was validated as YAML and with `bash -n`, not
  executed on GitHub Actions.
- **No CI runs on this repository's branches.** Every pre-existing workflow gates on `2.x`,
  `mc/*` or `dev/*`, and only `main` exists, so pull requests to `main` show no checks. The
  green results above come from a local build.

## Upgrade checklist

1. Remove `EssenceSpawn-*.jar` from `plugins/`.
2. Start the server once, then create your spawn points as warps: `/setwarp spawn`, plus one
   warp per group name you previously used with `/setspawn <group>`.
3. If you relied on `spawn.yml` group locations, delete or archive that file — it is ignored.
4. Grant `essence.x` to anyone who should be able to run commands as themselves.
