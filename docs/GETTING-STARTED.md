# Getting started

This page takes a server from nothing to a working Essence install, then lists the
handful of things a new administrator usually gets wrong. It assumes no prior
experience with Essence or with EssentialsX.

## What Essence is

Essence is a server plugin for Paper, Spigot and CraftBukkit. It supplies the everyday
commands a Minecraft server needs — homes, warps, kits, an economy, moderation, chat,
items and world utilities — and none of its own commands need another plugin to work.

It is a rebranded, extended fork of
[EssentialsX](https://github.com/EssentialsX/Essentials). If you have run EssentialsX
before, most commands behave the way you remember, but three things are different from
the start: the plugin is called `Essence`, its data folder is `plugins/Essence/`, and
every permission node starts with `essence.` instead of `essentials.`. See
[NOTICE](../NOTICE) for the attribution, and [UPGRADING.md](UPGRADING.md) if you are
coming from an existing EssentialsX install.

### The jars

Essence ships as three jars. Only the first one is required.

| Jar | Required | What it does |
| --- | --- | --- |
| `Essence-<version>.jar` | Yes | The core plugin: every command, permission, menu and configuration file described on this page. |
| `EssenceDiscord-<version>.jar` | No | Discord bridge. Sends chat and server events to Discord channels, and adds account linking: `/link` gives the player a code to connect their Minecraft and Discord accounts, `/unlink` removes the connection, `/discord` sends the player the invite link, and `/discordbroadcast <channel> <message>` posts to a channel. |
| `EssenceXMPP-<version>.jar` | No | XMPP bridge. Relays chat to and from an XMPP (Jabber) account, and adds `/setxmpp <address>`, `/xmpp <player> <message>` and `/xmppspy <player>`. |

Both addons declare `depend: [Essence]`, so an addon jar without the core jar next to it
is simply not loaded by the server. Each addon keeps its own settings in its own folder:
`plugins/EssenceDiscord/` and `plugins/EssenceXMPP/`.

## Installing

1. Stop the server.
2. Copy `Essence-<version>.jar` into the server's `plugins/` folder, and copy
   `EssenceDiscord-<version>.jar` and/or `EssenceXMPP-<version>.jar` there as well if you
   want those addons.
3. Start the server.

Requirements, as stated in the project [README](../README.md#supported-servers):

- **Java 8 or newer** at runtime. The jars are compiled to run on Java 8 even though the
  project is built with a newer JDK toolchain.
- **Paper is the recommended server.** Spigot and CraftBukkit work where their API allows
  it. **Folia is not supported** — Essence assumes the ordinary Bukkit scheduler.
- **[Vault](https://github.com/MilkBowl/Vault) is optional**, and only matters for two
  things: sharing your economy with other plugins (see the money step below), and
  prefixes, suffixes and group lookups through a permissions plugin. LuckPerms is the
  recommended permissions plugin.
- **[PlaceholderAPI](https://modrinth.com/plugin/placeholderapi) is strongly
  recommended** and should be installed alongside Essence. It unlocks Essence's
  `%essence_*%` placeholders — balance, homes, warps, kits, AFK, vanish, jails, mutes,
  warnings and more — for scoreboards, chat and any other plugin that reads
  PlaceholderAPI, and lets holograms and the Discord addon render placeholders from
  every installed PlaceholderAPI expansion. Install it from its official Modrinth
  page (placeholderapi.com links there).

Each release jar is on the [GitHub releases page](https://github.com/Unanimous-Inc/essence/releases).
The `latest` release is a rolling build of `main`; use a `v*` release for a tested one.

## The first-server-shape walkthrough

The goal of this walkthrough is one of each of the four things a server is unusable
without — a spawn, a warp, a kit and a way to have money — so that you can see the files
they live in.

### 1. Start the server once and look in `plugins/Essence/`

Start the server, let it finish loading, then look at the plugin folder it created. Every
file below is written on first start with the jar's defaults inside, and every one of
them is read again at startup.

| Path | What lives there |
| --- | --- |
| `config.yml` | The main settings: economy, chat formatting, teleport timers, per-command costs and options, command overrides. |
| `worth.yml` | Sell prices for `/sell` and `/worth`, one entry per item. Rules are in [WORTH.md](WORTH.md). |
| `kits.yml` | Kits: items, cooldowns and kit-granted commands. |
| `gui.yml` | Titles, icon materials, row and button labels, hints and messages for the built-in menus (`/essence menu`). See [GUI-STRINGS.md](GUI-STRINGS.md). |
| `tpr.yml` | Limits for `/tpr`, the random teleport. |
| `jail.yml` | Jail locations, written by `/setjail` and `/deljail`. |
| `warn.yml` | Warnings written by `/warn`. |
| `bounties.yml` | Bounties written by `/bounty`. |
| `bossbars.yml` | Boss bar definitions managed with `/bossbar`. |
| `custom_items.yml` | Extra item aliases for custom or plugin-provided items. |
| `geoip.yml` | GeoIP settings. Filling in a MaxMind licence key lets Essence download the database that backs the location lines on login and in `/whois`; with no key, no database is fetched. |
| `hud.yml` | HUD layouts for the scoreboard sidebar, boss bar and tab list header/footer, plus each player's `/hud` toggle. |
| `quests.yml` | Quest and achievement definitions for `/quests`; per-player progress is kept in `quest-data.yml`. |
| `crates.yml` | Crate definitions and loot tables for `/crates`. |
| `enchants.yml` | Custom enchantment definitions for `/customenchants`. |
| `events.yml` | Random event definitions and the auto-roll settings for `/events`. |
| `items.yml` | Named item templates written by `/itemfactory`. |
| `perworld.yml` | Per-world spawn points written by `/worldspawn`. |
| `timedranks.yml` | Timed rank definitions and the grants with their expiry. |
| `deaths.yml` | Stored death corpses claimed with `/death claim`. |
| `cmdstats.yml` | Command usage counts for `/cmdstats`, written on the flush schedule. |
| `pvp.yml` | The default PvP state and per-world overrides, managed with `/pvp`. |
| `taxing.yml` | The record of the last scheduled tax and payout run. |
| `tickets.yml` | The staff help queue opened with `/ticket`. |
| `worlds.yml` | The default world and the per-world settings Essence applies (see [UPGRADING.md](UPGRADING.md)). |
| `warps/` | One file per warp. Empty until you create the first one. |
| `userdata/` | One file per player, created when that player first joins. Holds homes, balances, mail and the rest of their per-player state. |
| `messages/` | Empty. Drop `messages_<locale>.properties` in here to override any line the jar ships; the defaults live inside the jar. |

Other modules create their file the first time one of their commands stores something:
`holograms.yml`, `npcs.yml`, `claims.yml`, `market.yml`, `auction-house.yml`,
`chest-shops.yml`, `reports.yml`, `rewards.yml`, `stats.yml`, `blocklog.yml`,
`punishments.yml`, `tickets.yml`, `banks.yml`, `pvp.yml`, `spawners.yml` and
`cmdstats.yml`. The status API has no file of its own: it reads the `statusapi` section of
`config.yml`.

You do not have to edit any of these files to finish the walkthrough; the commands below
write them for you.

### 2. Set the spawn

Stand where players should arrive and run, in game:

```
/setspawn
```

`/setspawn` is shorthand for `/setwarp spawn`; it ignores arguments so it cannot create an
unrelated warp. It writes `plugins/Essence/warps/spawn.yml` and answers
`Warp spawn set.`

Then test it:

```
/spawn
```

`/spawn` teleports to the warp named `spawn` — there is no separate spawn store to keep in
sync. On a fresh server, before the warp exists, `/spawn` fails with
`Spawn has not been set or defined. Set it with /setwarp spawn.`

Both commands are gated by permissions that default to op: `essence.setspawn` and
`essence.spawn`.

### 3. Add a warp

Stand where the warp should lead and run:

```
/setwarp market
```

That writes `plugins/Essence/warps/market.yml`. List and use it with:

```
/warp
/warp market
```

Listing the warps needs `essence.warp.list`, using one needs `essence.warp`, and
creating one needs `essence.setwarp`. By default every player who can use `/warp` can use every warp. Set
`per-warp-permission: true` in `config.yml` if you would rather grant warps one at a time
through nodes such as `essence.warps.market`.

### 4. Make a kit

Put the items you want in your inventory, then run:

```
/createkit starter 0
```

The arguments are the kit name and its cooldown in seconds (`0` for no cooldown, `-1` for
a one-time kit). The command copies your inventory into `plugins/Essence/kits.yml` and
answers `Created kit starter with <n> entries and delay 0`.

Give yourself the kit to check it:

```
/kit starter
```

`/kit` with no arguments lists the kits you may use. Permissions: `essence.createkit` and
`essence.kit`.

A player's home cap and kit waits can be overridden with permission nodes instead of
editing the files. `essence.homes.limit.<n>` sets that player's home limit directly (the
highest held value wins), and `essence.homes.limit.unlimited` removes the cap.
`essence.kits.cooldown.<seconds>` replaces every kit's configured delay for that player
(the smallest held value wins, and `0` allows immediate reuse), while
`essence.kits.cooldown.bypass` skips cooldowns. The older
`essence.sethome.multiple.unlimited` and `essence.kit.exemptdelay` nodes still work.

### 5. Give yourself an economy balance

New players start with the `starting-balance` from `config.yml`, which is `0` by default,
so give yourself money explicitly:

```
/eco give <your-name> 500
/balance
```

`/eco` also takes `take`, `set` and `reset`. The permissions are `essence.eco` and
`essence.balance`, both default to op.

This step needs no other plugin: balances are part of each player's userdata file, so
`/balance`, `/pay`, `/sell`, `/worth` and kit costs all work on a bare install. **Install
Vault only if other plugins need to see or spend the same money** — with Vault present,
Essence registers itself as a Vault economy provider, and plugins that talk to Vault use
these balances. If a different Vault economy plugin is installed as well, Essence uses
that plugin's accounts instead of its own.

### Broader permission nodes also grant their narrower children

A few command permissions cover a narrower node as well: `essence.tax` grants
`essence.tax.admin` and `essence.pvp` grants `essence.pvp.admin`. Those pairs are
declared as `children` in `plugin.yml` and listed in the README's Permissions table; a
holder of the broader node passes the narrower gate, while a holder of neither is refused.

## Things a new admin gets wrong

### Target selectors are staff-only by default

Essence supports the vanilla-style target selectors `@a`, `@p`, `@r` and `@s`, so staff
can run `/mute @a <reason>` or `/gamemode creative @a`. Selector filters such as
`[distance=..8,tag=example]` need Minecraft 1.13 or newer and are refused with an error on
older servers rather than silently ignored.

All five selector permission nodes default to **op**. Ordinary players therefore cannot
use a selector until you grant it, and a permission line like `lp group default permission
set essence.selectors.use true` on its own grants nothing — `essence.selectors.use` is the
main switch and each individual selector needs its own node on top of it. Granting
`essence.selectors.all` lets the holder fan one command out to every online player.
A selector expands to the players the sender can see, so a vanished or hidden player is
not included and the count is smaller than the server's player list.

The five nodes and the grant commands are in [UPGRADING.md](UPGRADING.md#target-selectors-are-now-staff-only).

### `worth.yml` is matched by normalised name, not by what you typed

`/sell` prices an item by looking its material up in `worth.yml` after lowercasing the key
and stripping underscores, so `oak_log`, `oaklog` and `OAK_LOG` are the same entry. Items
with no entry cannot be sold at all, a negative price means "not sellable" rather than a
negative price, and a pre-1.13 key such as `log` or `wool` names a material that no longer
exists, so it prices nothing. When the file is loaded, every key that can never match a
material on your server is listed once as a warning in the console.

The full rules — precedence between scalar, data-value and wildcard entries, and how to
read the load-time report — are in [WORTH.md](WORTH.md).

### `/essence reload` reloads settings, not the plugin

```
/essence reload
```

re-reads the configuration files Essence loaded at startup, reloads the message bundles,
re-registers its listeners and refreshes command descriptions. It is the right tool after
editing `config.yml`, `kits.yml`, `worth.yml`, `gui.yml`, `warps/` or the messages.

It is not a plugin restart, and it will not apply:

- a new or replaced jar — the code running is the code that was loaded at startup;
- a changed `plugin.yml`, including added or removed commands;
- the addon plugins' own settings in `plugins/EssenceDiscord/` and `plugins/EssenceXMPP/`
  — those are separate plugins;
- player data that is already loaded: editing a file in `userdata/` under a player who is
  online does not change what that player sees until they rejoin or the server restarts.

`/essence reload <file>` re-reads one file by name, for example `/essence reload hud.yml`
or `/essence reload quests.yml`; adding the name to `watched-config-files` in `config.yml`
makes `/essence reload` pick up an edit to that file once it stops changing. Reloading
`config.yml` also applies its module toggles and module settings: listeners are rebuilt and
module tasks start or stop without a restart. The module toggles on the **Modules** screen
use the same reload path.

No module toggle or module setting in `config.yml` is restart-only. A reload rebinds the
voting listener and the status API to a changed host or port, reschedules the status API's
`sample-seconds`, the taxing interval and the anti-cheat freeze repeat, and redraws holograms
with a changed `line-spacing` or `refresh-seconds`; reports, tickets, spawner rules and NPC
settings are read live from the reloaded file.

`/essence reload` also checks its own `essence.essence.reload` node on top of
`essence.essence`, the node for `/essence` itself; both default to op.
