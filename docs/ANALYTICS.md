# Anonymous analytics

Essence reports a small set of **aggregate numbers** through
[bStats](https://bstats.org). The goal is to understand how the plugin is deployed and
which features are actually used, never to identify a server, a player or a message.

The bStats plugin id for this project is `36040`, the EssenceMC dashboard on bstats.org.
The addons still carry an upstream EssentialsX id of zero, meaning "never transmit", so
nothing is reported under an upstream dashboard.

## Consent and identity

- Metrics are enabled by default, following the bStats ecosystem norm. Startup prints a
  notice with both opt-out paths.
- There are two independent opt-outs: Essence's `metrics.enabled` in
  `plugins/Essence/config.yml`, and the global `enabled` flag in
  `plugins/bStats/config.yml`. Either one stops Essence's charts.
- The **only install identity sent to bStats is the bStats server UUID**. Essence adds
  no second identifier to any chart key or value.
- To rotate the bStats UUID, stop the server, delete `plugins/bStats/config.yml`, and
  start it again. bStats generates a new UUID.
- `/essence metrics preview` prints the exact chart values before anything is sent.
  `--json` also writes them to `plugins/Essence/metrics-preview.json`.
- `/essence metrics status` shows whether metrics are enabled, whether the global bStats
  opt-out is readable, and when the last main-thread sample ran.
- `/essence metrics disable` and `/essence metrics enable` persist `metrics.enabled`.
  Custom charts stop immediately; bStats base data stops after the next restart.

## What is collected

Every value is a fixed enum, a boolean, an integer counter or a coarse bucket. Counts are
bucketed with the shared ladder in `Buckets`:

`0`, `1`, `2-5`, `6-10`, `11-25`, `26-50`, `51-100`, `101-250`, `251-500`,
`501-1000`, `1001-5000`, `5000+` (negative values use `negative`).

### Deployment shape

| Chart id | Type | Meaning |
|---|---|---|
| `modules` | SimplePie | Which addons are installed: core, core+discord, core+xmpp, core+discord+xmpp |
| `features` | DrilldownPie | homes, warps, kits, economy, chat, protect, antibuild, geoip, spawn, trade, bounty, discord-link -> enabled/disabled |
| `integrations` | DrilldownPie | Vault, LuckPerms, PlaceholderAPI -> present/absent |
| `economyBackend` | DrilldownPie | economy plugin -> backend name, both from a fixed allowlist; anything else becomes `Other` |
| `permsBackend` | DrilldownPie | permissions plugin -> backend name, both from a fixed allowlist; anything else becomes `Other` |

### Scale

| Chart id | Type | Source |
|---|---|---|
| `accounts` | SimplePie | in-memory user cache size |
| `knownPlayers` | SimplePie | `getOfflinePlayers().length`, sampled once on the main thread by the first scheduled sample (never during startup) |
| `peakPlayers` | SimplePie | highest concurrent player count since start |
| `avgPlayers` | SimplePie | average concurrent players over 30-second samples |
| `homesTotal` | SimplePie | homes across loaded users |
| `warpsTotal` | SimplePie | warp count |
| `kitsTotal` | SimplePie | kit count |
| `economyTotal` | SimplePie | total Essence-managed balance across loaded users |

### Activity

These are monotonic session counters. They increment where the feature already runs and
never receive text.

| Chart id | Type | Counts |
|---|---|---|
| `commandFamilies` | DrilldownPie | home, warp, kit, economy, moderation, chat, teleport, misc -> used/not-used |
| `homesSet` | SimplePie | `/sethome` successes |
| `warpsUsed` | SimplePie | warp teleports |
| `kitsClaimed` | SimplePie | kit claims |
| `teleports` | DrilldownPie | home, warp, spawn, back, tp, other -> bucket |
| `chatMessages` | SimplePie | player chat messages |
| `mailSent` | SimplePie | mails sent |
| `discordMessages` | DrilldownPie | mc-to-discord, discord-to-mc -> bucket |
| `discordLinks` | SimplePie | linked and unlinked account buckets |
| `xmppMessages` | DrilldownPie | mc-to-xmpp, xmpp-to-mc -> bucket |
| `tradesCompleted` | SimplePie | completed trades |
| `bountiesPosted` | SimplePie | bounties posted |
| `moderationActions` | DrilldownPie | ban, kick, mute, jail, other -> bucket |
| `selectorsUsed` | DrilldownPie | @a, @p, @r, @s -> bucket |
| `guiOpens` | SimplePie | command GUI opens |
| `afkSessions` | SimplePie | AFK sessions |
| `economyTransactions` | SimplePie | economy writes |

### Reliability

| Chart id | Type | Meaning |
|---|---|---|
| `errorsSinceStart` | SimplePie | number of SEVERE log records since this server start, bucketed |
| `errorCategories` | DrilldownPie | storage, commands, economy, chat, hooks, other -> bucket |
| `startupTimeMs` | SimplePie | plugin startup time, bucketed |
| `tpsBand` | SimplePie | `<15`, `15-18`, `18-19.5`, `19.5+` from the in-memory tick timer |

## What is never collected

- Player names, UUIDs, IPs, hostnames or any per-player record.
- Chat, Discord, XMPP, mail, command contents or command arguments.
- World names, file paths or exception messages.
- Exact economy balances, or anything derived from free-form user input.

The error handler inspects only the log level, the logger name and the exception class
name. It keeps a category counter and discards the message.

## bStats data handling

bStats stores aggregate chart data on its own servers and publishes it on bstats.org.
Essence keeps values only in memory for the current session; `/essence metrics preview
--json` writes the payload the operator explicitly asked for. bStats' current retention
and deletion policy is documented at <https://bstats.org/privacy-policy>.

## Engineering rules

- bStats asks for chart data asynchronously. Chart suppliers read only atomics and
  immutable maps filled by `MetricsSampler` on the main thread; they never call Bukkit.
- Every supplier is wrapped so a failure is logged once per chart and the chart is
  skipped instead of breaking the payload.
- Maps handed to bStats are immutable copies.
- The `TESTING` flag keeps unit tests away from the network.
- The sampler uses only APIs available on 1.8.8 (the internal tick timer, online player
  collection and the user cache).
- Chart ids and labels are public forever. Add new ones; never rename or reuse them.

## Phase B identity (optional self-hosted collector)

Phase B is **not implemented** in this build. If it is ever enabled, it may use a separate
`metrics.install-id`: a random UUID v4 generated at first start, stored in config.yml,
never derived from IP, port, hostname, hardware or player data, shown by
`/essence metrics status`, and rotatable with `/essence metrics rotate-id`. That id must
never appear in a bStats chart key or value. The collector is disabled while
`metrics.endpoint` is empty and only accepts HTTPS (plain HTTP for localhost).
