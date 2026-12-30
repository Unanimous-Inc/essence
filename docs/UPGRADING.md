# Upgrading Essence

Operator notes for changes that an existing server can notice after an update. Each
section says what changed and what to do about it; a server that is happy with the new
behaviour has nothing to change.

## An unreadable config file is never moved aside

Starting with this version, a file Essence cannot parse at startup is left **exactly where it is and
byte-identical**. The console names the file, the line the parser stopped at and what it expected, and
the plugin runs on the built-in defaults for that file until it is fixed.

The old behaviour renamed the file to `<file>.broken.<epoch>` and started on defaults. That was worse
than it looked: the file disappeared from the path the operator was editing, so their next save wrote a
fresh file that looked correct and was empty. If an older version already left a `<file>.broken.<epoch>`
beside a file, that copy is now reported at startup and never replaced; it is safe to delete once you
have compared it.

Defaults are used in exactly one place: the first time Essence reads a file at startup. Every read after
that keeps the values of the last good load, so a reload of a file you broke while editing it - bare
`/essence reload` included - leaves the running server on what it had rather than on defaults nobody
wrote. Fix the file and reload again to apply it.

## `/world` grows management sub-commands, with nodes of their own

`/world` still switches worlds the way it did. It also takes `list`, `info`, `tp <player> <world> [x y z]`,
`load <world>`, `unload <world>`, `create <name> <NORMAL|NETHER|THE_END> [seed]`, `delete <world>` and
`settings <world> <difficulty|pvp|view-distance|keep-spawn-loaded|spawn> [value]`.

Each new one checks a node of its own, all `default: op`, on top of `essence.world`:

```
lp group admin permission set essence.world.create true
lp group admin permission set essence.world.delete true
lp group admin permission set essence.world.load true
lp group admin permission set essence.world.unload true
lp group admin permission set essence.world.settings true
lp group admin permission set essence.world.others true
```

`essence.world.others` is the one that lets `/world tp` move somebody else; without it a player can still be
moved only by themselves, and only into worlds `essence.worlds.<world>` allows when
`world-teleport-permissions` is on.

Two rules the commands hold to:

- `unload` and `delete` refuse the `default-world`, a world players are standing in, and a world a warp, jail
  cell, random-teleport group or home still points at. The refusal names the world and, for references, a count
  with up to three examples. `-f` overrides those refusals for an operator who has dealt with them.
- `delete` never removes anything: it unloads the world and moves its folder to
  `plugins/Essence/worlds-trash/<world>-<timestamp>/`, and the reply says where it went. Put the folder back
  under the world container and `/world load` it to undo a delete.

## A `worlds.yml` appears, and nothing changes

`plugins/Essence/worlds.yml` is new: it records the world this server calls its spawn world and,
for each world it lists, the settings that world is held to. The first start after the upgrade
writes it for you, with `default-world` set to the world your server already spawns players in -
the world the warp named `spawn` points at, or the first normal world - and with no world listed.

Nothing is applied from it on that upgrade: the default world is the one spawn already landed in,
and a world that is not listed is a world Essence changes nothing about. Edit it to name a
different default world, to move spawn into it, or to add a world entry.

Two states stay harmless, and both say so in one line in the log naming the file and why:

- no file at all - no default world is set and no per-world setting is applied;
- a file that does not parse - the same, and the file is left exactly as you wrote it, so the
  bytes to fix are the bytes you find. It is not renamed and not overwritten.

`/essence reload worlds.yml` reads it from a candidate and refuses a file it cannot parse
instead of swapping it in. `UNCHANGED` - the value the file documents for every setting - means
"leave the server's own value alone", so a file filled in as documented changes nothing.

## Coming from EssentialsX: one command instead of a folder copy

`plugins/Essence/` is a new data folder, so an EssentialsX install does not arrive on its own and
the README used to ask for a hand copy of it. `/essence migrate essentials` does that copy as a
merge, and says what it could not carry over instead of leaving it behind:

```
/essence migrate essentials --dry-run
/essence migrate essentials
```

The dry run writes nothing and prints, per store, the values it would create, update, leave alone
and refuse; the real run does the same work and prints the same counts. Both read
`plugins/Essentials/` unless `--from <folder>` names another folder. A folder that is not an
EssentialsX install - including one of Essence's own, which shares most of the same keys - is
refused by name rather than merged as empty.

What the real run does:

- merges the source `config.yml` into this one, keeping any value an operator already changed here
  and reporting the source value it did not take;
- adds kits, warp files, jail cells and item prices that Essence does not already have; a name that
  exists here with different data is refused, never overwritten;
- turns the source `spawn.yml` into the warps this build serves spawns from, so `/spawn` and
  respawning land where they did before the move: each group becomes a warp of the same name and
  EssentialsX's `default` group becomes the warp named `spawn`. A group whose world this server does
  not have is refused by name rather than written, because a warp into a missing world answers
  `/spawn` with another world's location;
- copies each player record into `userdata/`, adding the keys Essence lacks and keeping every value
  it already holds, and loads the record back through the user map so the last-known name resolves
  for `/pay` and `/seen` before that player has joined;
- copies the text pages the source folder holds - `motd.txt`, `rules.txt`, `help.txt`, `book.txt`, `info.txt` and the
  `_<player>` / `_<group>` variants - so the welcome, the rules and the help an operator wrote survive the move; a page
  Essence already has is never overwritten, and a `.txt` that is not one of those pages is named in the report rather
  than copied;
- copies `items.csv`, the item names an operator added, so `/give <name>` still answers for the names the
  server's staff have typed for years; a file Essence already has is never overwritten, and one that differs is
  refused by name;
- copies every file it replaces into `plugins/Essence/migration-backups/<stamp>/` first;
- writes the full list of refusals to `plugins/Essence/migration-report.txt`.

Running it twice is free: the second run reports nothing created or updated and leaves every data
file byte-identical. Every store except `config.yml` is serving the imported values when the command
returns; restart, or run `/essence reload`, to apply the config.

## Destructive `/essence` sub-commands need their own node

`/essence cleanup`, `/essence homes delete`, `/essence homes fix`, `/essence reload`,
`/essence debug` and `/essence dump` used to check nothing but `essence.essence`, the
node that only says "may use `/essence`". A helper granted that node so they could read
`/essence version` could therefore run `/essence cleanup 30`, which deletes every
dormant userdata file on the server, or `/essence homes delete`, which deletes every
home of every user.
Each of the six now also checks a node of its own, all `default: op`. `/essence migrate` is
the seventh node of that kind, added with the import below:

| Node | What it allows |
| --- | --- |
| `essence.essence.cleanup` | `/essence cleanup` — deletes dormant user data |
| `essence.essence.migrate` | `/essence migrate` — imports an EssentialsX data folder |
| `essence.essence.homes.delete` | `/essence homes delete` — deletes every home of every user |
| `essence.essence.homes.fix` | `/essence homes fix` — deletes homes whose world is gone |
| `essence.essence.reload` | `/essence reload` |
| `essence.essence.debug` | `/essence debug` |
| `essence.essence.dump` | `/essence dump` |

Operators keep all seven. A group that was granted `essence.essence` still reaches
`/essence version`, `/essence metrics`, `/essence usermap` and the rest of the tree,
but loses these seven until the specific node is granted. `essence.essence` is still
checked on its own, so both nodes are needed; the grant below assumes the group
already has `essence.essence`, which is why this section applies to it. For example,
for a group that may clean dormant accounts and nothing else:

```
lp group helper permission set essence.essence.cleanup true
```

The refusals name the missing node, so an operator can read the node to grant from
the sender's own message.

## Target selectors are now staff-only

`@a`, `@p`, `@r` and `@s` used to work for every player on a stock server: all five
selector permission nodes were `default: true`, so anyone holding the command's own
permission could run `/mute @a`, `/kick @a` and so on against the whole server. All five
nodes are now `default: op`. Operators keep them; everyone else needs an explicit grant
from a permission plugin such as LuckPerms.

The five nodes:

| Node | What it allows |
| --- | --- |
| `essence.selectors.use` | The main switch: without it no selector is expanded for that sender, and tab completion stops offering them |
| `essence.selectors.all` | `@a` |
| `essence.selectors.random` | `@r` |
| `essence.selectors.closest` | `@p` |
| `essence.selectors.self` | `@s` |

`essence.selectors.use` is required on top of the per-selector node, so a working grant
sets both.

To restore the old behaviour for a group, grant the nodes to it. For example, to let
everyone use all four selectors again:

```
lp group default permission set essence.selectors.use true
lp group default permission set essence.selectors.self true
lp group default permission set essence.selectors.closest true
lp group default permission set essence.selectors.random true
lp group default permission set essence.selectors.all true
```

Grant the last two deliberately. A selector stands in for a player name, so a holder of
`essence.selectors.all` can fan a command out to every online player in one line, and
`essence.selectors.random` reaches a random online player on each run. Only the
command's own permission is checked per target, and vanished or hidden players are
skipped. Staff groups are the intended holders.

A permission plugin's own grant overrides the `default: op`, so a line like the ones
above is all that is needed; removing it returns that group to staff-only.
