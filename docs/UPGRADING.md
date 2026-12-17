# Upgrading Essence

Operator notes for changes that an existing server can notice after an update. Each
section says what changed and what to do about it; a server that is happy with the new
behaviour has nothing to change.

## A reload never moves a config file, and can reload one file

`/essence reload` used to rename a file it could not parse to `<file>.broken.<epoch>` and
rebuild that file's store from an empty node. A typo in `kits.yml` plus one reload therefore
wiped every kit in memory **and** moved the file out of the path the operator was editing, so
their next save wrote a fresh file that looked correct and was empty. Nothing is renamed now,
at startup or on reload:

- **Startup:** a file that does not parse is left exactly where it is and byte-identical, the
  console names the file, the line and what the parser expected, and the plugin runs on
  built-in defaults for that file until it is fixed. If an older version already left a
  `<file>.broken.<epoch>` beside it, that copy is reported and never replaced.
- **Reload:** every requested file is parsed and checked before any store is touched. One file
  that fails refuses the whole batch - the running configuration stays exactly as it was - and
  the reply names the file, the line and the expectation. A reload that succeeds reports
  per-file counts of what was added, removed and changed.

`/essence reload [all|<file>]` now takes a file name (`config`, `kits`, `warps`, `worth`,
`jail`, ...) and tab-completes it. The permission is `essence.reload`; the older
`essence.essence.reload` is still accepted, so existing grants keep working.

## Destructive `/essence` sub-commands need their own node

`/essence cleanup`, `/essence homes delete`, `/essence reload`, `/essence debug` and
`/essence dump` used to check nothing but `essence.essence`, the node that only says
"may use `/essence`". A helper granted that node so they could read `/essence version`
could therefore run `/essence cleanup 30`, which deletes every dormant userdata file
on the server, or `/essence homes delete`, which deletes every home of every user.
Each of the five now also checks a node of its own, all `default: op`:

| Node | What it allows |
| --- | --- |
| `essence.essence.cleanup` | `/essence cleanup` — deletes dormant user data |
| `essence.essence.homes.delete` | `/essence homes delete` — deletes every home of every user |
| `essence.essence.reload` | `/essence reload` |
| `essence.essence.debug` | `/essence debug` |
| `essence.essence.dump` | `/essence dump` |

Operators keep all five. A group that was granted `essence.essence` still reaches
`/essence version`, `/essence metrics`, `/essence usermap` and the rest of the tree,
but loses these five until the specific node is granted. `essence.essence` is still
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
