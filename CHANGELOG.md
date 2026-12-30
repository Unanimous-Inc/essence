# Changelog

Notable changes to Essence, newest first. Each release is tagged `v<version>` on `main`;
the GitHub release body is generated from the merged pull requests, while this file is
the operator's record of what actually changes on a server. Entries carry the pull
request they came from.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the
project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.18-SNAPSHOT] - 2026-12-21

### Upgrade notes

- **`protect.prevent.water-bucket-flow` now does something.** It was read by a
  `BlockFromToEvent` branch that asked the flowing block whether it was air, which
  a fluid source never is, so the key could not change anything on any server.
  It now answers a bucket being emptied: water only, since lava has its own keys
  in the same block. Servers with the key at its shipped `false` are unaffected
  (#516).
- **`payUser` is now atomic:** it restores the payer itself when the receiver's credit is
  refused, and callers must not compensate on `MaxMoneyException` (#402).
- **Fire is now prevented on obsidian surfaces when fire spread is switched off.** Every
  ignition on obsidian, or on a block standing on obsidian, used to be answered by
  `protect.prevent.portal-creation` alone, so with that key at its shipped `false` a fire
  spread across an obsidian floor even though `prevent.fire-spread`,
  `prevent.lava-fire-spread` and `prevent.lightning-fire-spread` were all `true`. Those
  three keys now cover obsidian like any other block, so a fresh server behaves
  differently in that one way. Portal creation still wins while
  `protect.prevent.portal-creation` is `true`; an admin who wants fire on obsidian back
  sets the three spread keys to `false` and leaves portal creation as the only rule for
  obsidian. Note that on a server that prevents lava fire spread and allows portals, a
  lava-lit portal is now prevented (#512).

### Changed

- The chat format says what {WORLDNAME} actually is (#521).
- Delete the unread rail key (#518).
- Say what a selector expands to for a hidden player (#513).
- State what bot-command-relay opens (#482).

### Fixed

- Turning a module off releases its already-loaded command class, disables its command aliases with it, and keeps the jails module's listener off when jail.yml reloads (#900).
- A cancelled /tpaccept is not announced as accepted, and /tpaccept * counts only what happened (#632).
- Refuse a shout toggle the sender's node cannot serve (#538).
- Tell a local speaker that nobody was close enough to hear them (#536).
- Answer a slash command that threw with the internal-error sentence (#534).
- /eco take names the player the floor skipped (#533).
- A refused takeMoney is not reported as taken (#530).
- The console relay survives the restart a reload gives it (#528).
- An NPC account is announced only once its file holds it (#525).
- Stamp a userdata conversion only when the files were written (#526).
- A database download is moved into place only when it is complete (#524).
- Answer a lapsed trade request from the clock, not the stale map (#523).
- One User per UUID across the user map's two doors (#522).
- Tell a player when their trade request is withdrawn (#517).
- Fireball and wither skull damage asks the damager, not the victim (#515).
- Water bucket flow answers a bucket, not a source fluid (#516).
- Answer a lapsed trade request as expired, not as a refusal (#514).
- Fire spread on obsidian is stopped by the spread keys (#512).
- A role sync with no Discord id is refused before it reaches Discord (#506).
- A role sync the manager could not start is reported, not dropped (#505).
- /execute answers a command that threw instead of only logging it (#504).
- The /link and /unlink interactions answer a link store that refused the write (#503).
- /unlink answers a link store that refused the removal (#502).
- The tpr conversion is marked done only when the file took it (#500).
- A join, quit or chat copy a spy never got is reported (#499).
- /settpr answers a tpr.yml that refused the write (#498).
- A refused cell is not left in the node the next write saves (#496).
- A refused overwrite leaves the warp where the file has it (#495).
- Pay a kit's money line before its items land (#494).
- A fan-out says how many mailboxes refused (#493).
- /tpa tells the sender when an auto-accept teleport was refused (#492).
- /tpaccept keeps the request when the teleport is refused (#491).
- The webhook exemption list forgets a replaced webhook (#490).
- Report a spawn-on-join teleport the server refused (#488).
- The sender is told when their mail could not be announced (#489).
- A queued save marshals on one thread with a write-through (#483).
- /xmpp echoes a message only once it was sent (#487).
- Report the XMPP spy copies that never left (#486).
- /xmppspy only announces a spy the file has written (#485).
- /setxmpp only announces an address the file has written (#484).
- A refused repair charge puts the item's damage back (#479).
- Answer a relayed command the server could not dispatch (#481).
- The Essence chat path keeps a local line local (#480).
- Mail whose member lookup failed is reported, not dropped (#478).
- /repair all says the items were refused, not that nothing needed repairing (#477).
- A member lookup Discord refused is not 'they left the guild' (#476).
- /repair all says why it skipped an enchanted item (#473).
- The role-sync manager starts and stops as one thing (#475).
- A console line its own queue drops is logged, not whispered (#474).
- A relay message the queue drops is not answered as sent (#472).
- /editsign on a waxed sign answers the player it refused (#470).
- A role sync grants nothing for a link that is already gone (#471).
- An XMPP message from an unlinked address is answered, not thrown (#469).
- A broadcast Discord refuses is reported, not claimed as sent (#468).
- A GeoIP answer the database cannot give is announced as unknown, not as an empty country (#467).

### Tests

- A global async-leak guard that fails the leaking class under its own name (#532).
- Settle the async work before an addon unmocks (#531).
- Bound the configuration write queue in the async settle (#529).
- Settle async work in every core test class that never did (#527).
- Shrink the merge race case so it stops OOMing other runs (#519).
- Pin that a selector line nothing ran answers instead of falling silent (#508).
- Refuse the payer's reversal with a save hook, not a directory (#510).
- Check that the payer's file really became a directory (#509).
- Pin that a payment nothing keeps is reported as money lost (#497).
- Settle every class's async work before it unmocks (#507).
- Pin that a write's snapshot never races a reload's merge (#501).

## [1.0.4] - 2026-12-14

### Upgrade notes

- **Target selectors are staff-only by default.** All five `essence.selectors.*` nodes
  were `default: true`, so any player holding a command's own permission could fan it
  out to the whole server with `@a` (`/mute @a`, `/kick @a`). They are now
  `default: op`. Operators keep them; every other group needs an explicit grant from a
  permission plugin. The node table, what each selector reaches, and the LuckPerms lines
  that restore the old behaviour are in [docs/UPGRADING.md](docs/UPGRADING.md) (#60).
- **Five addon plugins no longer exist as jars.** AntiBuild, Chat, GeoIP and Protect are
  inside the core plugin now (#10), and Discord account linking is inside
  `EssenceDiscord` (#11). Delete `EssenceAntiBuild`, `EssenceChat`, `EssenceGeoIP`,
  `EssenceProtect` and `EssenceDiscordLink` before starting this build. Existing data is
  migrated on first start: `plugins/EssenceGeoIP/config.yml` becomes
  `plugins/Essence/geoip.yml` and `GeoIP2-City.mmdb` / `GeoIP2-Country.mmdb` move into
  `plugins/Essence/`; `plugins/EssenceDiscordLink/config.yml` becomes
  `plugins/EssenceDiscord/discordlink.yml` and its `accounts.json` moves there too.
  Permission node names are unchanged, so existing grants keep working.
- **`worth.yml` keys are matched case- and underscore-insensitively.** `DIAMOND_SWORD`,
  `diamond_sword` and `diamondsword` now all price the same item, where a spelling the
  loader did not expect used to price nothing, and two keys that normalise to one item
  keep the first and are named in the load-time warning. The shipped default file was
  rewritten as one entry per 1.13+ material, so a server that never edited it now sees
  the prices that used to be written as data-value sections (`wool: {'0': 20}` is now
  sixteen `*_wool` entries at 20), and the pre-flattening names that no longer match a
  material on 1.13+ (`log`, `leaves`, `sapling`, `claybrick`) are gone. A server with its
  own file keeps its prices. Lookup rules: [docs/WORTH.md](docs/WORTH.md) (#26, #23).
- **Permission nodes that the code checked are now declared.** 46 nodes were checked in
  code but missing from `plugin.yml`, so they could not be listed or discovered and fell
  back to operator-only. They are declared next to their siblings with no explicit
  `default:`, so nothing changes hands at runtime, but the assembled families
  (`essence.warps.<warp-name>`, `essence.itemspawn.item-<item>`,
  `essence.sell.multiplier.<multiplier>`, the `essence.build.break.*` fallback and the
  `/book`, `/mail`, `/itemlore` formatting nodes) are now grantable on purpose (#35).
  The per-potion node is checked as `essence.potion.<name>`, the singular spelling
  `plugin.yml` declares, so a grant written against the manifest finally takes effect;
  the plural `essence.potions.<name>` is still accepted so existing grants keep working
  (#36).

### Added

- A numbers-only analytics layer on top of bStats, plugin id `36040`. Every value is a
  fixed enum, a boolean, a counter or a coarse bucket — no player name, world, command
  argument, message or third-party string reaches a chart. Counted from commands, chat,
  trade and the Discord/XMPP addons; the backend names come from an allowlist.
  `/essence metrics preview|status|enable|disable|rotate-id` (permission
  `essence.metrics`, default op) prints the exact values that would be sent, and two
  opt-outs stop everything: `metrics.enabled` in `config.yml` or the global bStats
  config. `metrics.include-command-usage` and `metrics.include-scale-metrics` default to
  true. Details and the never-collected list: [docs/ANALYTICS.md](docs/ANALYTICS.md)
  (#13).

### Changed

- Documentation only, no runtime effect: `worth.yml`'s matching rules and the
  pre-flattening trap are written down in [docs/WORTH.md](docs/WORTH.md) (#23), source
  comments and `CONTRIBUTING.md` no longer point at the upstream project for links that
  should reach this repository (#33), the wiki comments in shipped commands point at
  `wiki.mc-ess.net` and the contribution docs name issue labels that exist (#39).
- Repository housekeeping, no runtime effect: the issue templates use labels that exist
  in this repository and no longer route bug reports upstream (#40).

### Fixed

- GeoIP leaked an mmdb reader on every `/essence reload` and never closed it on disable;
  on Windows the old database file also stayed locked, so the update path rewrote a file
  that was still open. The previous reader is released before the file is rewritten or
  reopened, and a failed reopen falls back to "database unavailable" instead of a closed
  reader that throws on every join (#14).
- `/time set` (and `/ptime`) silently wrapped out-of-range input: `25:00` set `01:00`,
  `12:99` set `13:39`, `13pm` set `01:00`. Hours are now 0-23 (24:00 stays the end-of-day
  alias), minutes 0-59, 12-hour input 1-12, and anything else fails with the usage
  message. A single-digit hour (`0:00`) is accepted, a bare `130` is not (#20).
- `/warn` mangled reasons: `griefing; stole diamonds` was stored and listed as
  `griefing/ stole diamonds`, because `;` is the record separator. Reasons and issuers
  are backslash-escaped on write and unescaped on read; records written before this
  change contain no backslash and parse to the same text as before (#19).
- A missing message key threw `MissingResourceException`, so one absent line failed the
  command or printed a stack trace. It renders a bracketed `[key]` placeholder and logs
  one warning per key; the two chat permission keys the chat handler asks for
  (`notAllowedToSpy`, `notAllowedToQuestion`) are added (#24).
- Duration arguments were guessed rather than parsed: `-5m` was +5 minutes (so
  `/tempban p -1d` banned a day ahead), `5 apples` was 5 seconds, `1.5h` was 1 second,
  `x5m` and `5m 2d` were 5 minutes, and oversized digits raised a number-format error
  instead of the illegal-date message. A duration must now match the whole argument.
  `/tempban`, `/tempbanip` and `/togglejail` still take a bare-seconds duration before a
  reason (`60 griefing`, `3600 afk at spawn`), and `1d griefing` is untouched (#34).
- The output pager's one-page mode counted 9 lines per page while rendering 20, so every
  page number repeated page 1 and lines past 20 were unreachable. A page number that
  overflows an int fell back to page 1, a negative one was looked up as a chapter name,
  and chapter page numbers were never range-checked (#37).
- `/bossbar set` accepted a blank text and stored it, but a reload drops a definition
  with no text: the bar vanished while `bossbars.yml` still held it. It also stored
  unknown colour and style names verbatim, so the file said one thing and the screen
  showed another. Both are refused now, with a caller-facing fallback for hand-edited
  files (#45).

### Tests

- Price precedence in `worth.yml` (#22), duration parsing and formatting (#30), the
  pager's paging, chapters and one-page mode (#32), native target-selector parsing and
  resolution (#38), the trade confirmation flow and item conservation (#41), every
  persisted userdata field round-tripped through disk (#42), live per-player bossbars
  with their message edges and rainbow task (#43), and the command menu manager's pages,
  slots and clicks (#44).
- The permission guard compares every node the code checks against `plugin.yml`, so a
  node that is checked but undeclared fails the build (#35).
- The menu tests' metrics stub returned a null registry and all twelve of them died
  before the inventory was built; it now returns a real one. Production could not hit
  the null, only the mock (#55).

### CI and build

- An actionlint gate checks every workflow and the run scripts embedded in them (#31).
- Workflow runtimes are bounded and superseded pull-request builds are cancelled
  (#15); the dormant `build-master` workflow is gone (#16); the remaining workflows got
  concurrency groups, runtime caps and commit-SHA pins (#17); `build-pr.yml` actions are
  pinned to SHAs (#18); the gist mirroring step deletes only the gists it created (#21),
  and that workflow is deleted entirely — `/essence dump` still uploads to paste.dev and
  prints the link (#57).
- Dependabot opens one grouped gradle (minor and patch) and one grouped GitHub Actions
  pull request a week (#12); major action bumps are kept out of the group so they can be
  evaluated alone (#49); `org.spigotmc:spigot-api` and `org.bukkit:bukkit` are ignored,
  because the 1.8.8 provider is pinned on purpose and the bukkit coordinate is a
  POM-only snapshot whose `Achievement` class is gone since 1.13 (#58).
- Action bumps: `actions/checkout` 7.0.1 (#50), `actions/setup-java` 6.3.0 (#51),
  `gradle/actions/setup-gradle` 6.4.1 (#52), `mikepenz/action-junit-report` 6.7.1 (#54).
- `PaperProvider` compiles against paper-api `26.4.build.66-alpha` like the rest of the
  build instead of a leftover 1.21.8 pin, with the removed Adventure 5.2 `MessageType`,
  `PaperComponents.plainSerializer()` and `UnsafeValues.getBiomeKey` calls replaced. No
  behaviour change (#59).

### Dependencies

- Shadow 9.6.1, SnakeYAML 2.7, Gson 2.15.0, Gradle wrapper 9.9.4. `org.bukkit:bukkit`
  stays at its 1.12.2 pin: the 1.20.5 coordinate publishes a POM and no jar, and the
  reflection provider still imports `org.bukkit.Achievement` (#56).
- MaxMind `geoip2` 2.12.0 and Javatar 2.5 (with `maxmind-db` and Jackson) are shaded and
  relocated into the core jar for the folded-in GeoIP feature (#10).

## [1.0.3] - 2026-12-14

### Added

- Minecraft 26.4 support (#9).
- `/trade`, `/bounty` and `/bossbar`, target-selector expansion configurable per command,
  and PlaceholderAPI placeholders for last seen, god/fly mode, mail count and bounty
  (#7).

### Fixed

- The GUI menu listeners re-register on `/essence reload` (#7), the update check reads
  this repository's releases and tag refs, and `/essence dump` prints the paste it
  uploaded to.

### Tests

- The storage test asserts a real disk round-trip for userdata.

### CI and build

- Pull requests to `main` are built, with the javadoc step guarded (#7), and a release
  drops assets from earlier builds before uploading (#8).

## [1.0.2] - 2026-12-06

### Changed

- Target selectors work in every command for every player (#5).

### Fixed

- The leading slash is stripped before a rewritten command is re-dispatched (#4).

## [1.0.1] - 2026-12-04

First tagged release.

### Added

- `/x` self-sudo with a `/dupe` alias for `/more` (#1).
- Spawn handling moved into the core plugin and the `EssenceSpawn` module dropped (#1).

### Fixed

- `/x` sends plain text as chat and requires a leading slash for commands (#2).

[1.0.18-SNAPSHOT]: https://github.com/Unanimous-Inc/essence/compare/v1.0.17...v1.0.18-SNAPSHOT-1
[1.0.4]: https://github.com/Unanimous-Inc/essence/compare/v1.0.3...v1.0.4
[1.0.3]: https://github.com/Unanimous-Inc/essence/compare/v1.0.2...v1.0.3
[1.0.2]: https://github.com/Unanimous-Inc/essence/compare/v1.0.1...v1.0.2
[1.0.1]: https://github.com/Unanimous-Inc/essence/releases/tag/v1.0.1
