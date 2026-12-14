# Upgrading Essence

Operator notes for changes that an existing server can notice after an update. Each
section says what changed and what to do about it; a server that is happy with the new
behaviour has nothing to change.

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
