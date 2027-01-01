# Selling prices in `worth.yml`

`worth.yml` is the price list behind `/sell` (single items, bulk lists and `/sell blocks`)
and `/worth`. The file is loaded from `plugins/Essence/worth.yml` with the jar's copy as
fallback, and `/setworth` writes new entries into it. An item with no price cannot be sold;
the command fails with `itemCannotBeSold`.

This page describes the rules the loader actually implements
(`Essence/src/main/java/dev/essence/core/Worth.java`).

## How a key is matched to an item

A key is normalised before it is compared with a material: lowercased, trimmed, with every
underscore removed (`Worth.java:354`). Every top-level entry under `worth:` is indexed under
that form when the file is loaded (`Worth.java:290`), so all of these spellings address the
same item:

| Key in the file | Item it prices |
|---|---|
| `diamond_pickaxe: 650.0` | `DIAMOND_PICKAXE` |
| `diamondpickaxe: 650.0` | `DIAMOND_PICKAXE` |
| `DIAMOND_PICKAXE: 650.0` | `DIAMOND_PICKAXE` |
| `Diamond_PickAxe: 650.0` | `DIAMOND_PICKAXE` |

The file is never rewritten, so an operator's spelling stays exactly as they wrote it.
`/setworth` updates the key the file already uses for that item and only writes the
normalised spelling when the item has no entry yet (`Worth.java:230-253`).

If two keys normalise to the same item (`oak_log` and also `OAKLOG`), the first one in the
file wins and the duplicate is named in the load-time report below.

## Precedence when a name is matched

Each candidate is tried in order; the first one that yields a non-negative number wins.

1. `worth.<name>.<durability>` — data value of the stack, **pre-1.13 servers only**
   (`Worth.java:70-73`; the gate is `VersionUtil.PRE_FLATTENING` at
   `Essence/src/main/java/dev/essence/core/utils/VersionUtil.java:57`).
2. `worth.<name>.0` — but only when `worth.<name>` is a section holding exactly one key
   (`Worth.java:75-78`).
3. `worth.<name>.*` — the wildcard of a section (`Worth.java:80-83`).
4. A scalar `worth.<name>` (`Worth.java:84-87`).
5. Otherwise there is no price and `getPrice` returns `null` (`Worth.java:89-91`).

Two further rules:

- **A negative value means "unset".** The lookup starts at `-1` and treats any negative
  result as a miss (`Worth.java:67,76,81,89`). `-1` is not a price of minus one; it is
  "this item cannot be sold". `0` is a real price — items sell for free.
- **The price is per item.** `getPrice` never looks at the stack amount; `/sell` multiplies
  by the amount sold (`Commandsell.java:110`) and by the server's sell multiplier
  (`Commandsell.java:97`).

## Examples

With the item `OAK_LEAVES`:

```yml
worth:
  oak_leaves: 1.5           # 1.5  — scalar (rule 4)
```

```yml
worth:
  OAKLEAVES:
    '0': 3.25               # 3.25 — the section has one key, so it is read as data value 0 (rule 2)
```

```yml
worth:
  oak_leaves:
    '0': 2.0                # 2.5  — two keys, so rule 2 is skipped and the wildcard answers (rule 3)
    '*': 2.5
```

```yml
worth:
  oak_leaves:
    '0': 1.0                # no price — no '0' branch (two keys), no wildcard, no scalar
    '1': 1.0
```

## Load-time report

When the file is loaded — at startup and on `/essence reload` — every key is checked against
the server's own material list and anything that can never match is logged once, at WARNING,
through the plugin logger (`Worth.java:290-339`):

```
worth.yml: 3 entries name no material on this server and never price an item: log, wool, rawfish
```

Up to five keys are listed. With more than five the list is cut after five and ends with the
total, for example `log, wool, rawfish, sapling, redrose, ... (7 total)`; a second line names
keys that repeat an earlier spelling of the same item and are ignored. Config keys are operator-authored, so they
are printed as written. A file that only uses real material names logs nothing.

The report is about entries that are inert, not about prices that are merely unused: the
normalised key must name a material the server has, or no item can ever look it up.

## Why my prices are not applying

Check these in order.

1. **The item has no entry.** No entry, no price — the command fails with `itemCannotBeSold`.
   Start from the startup warning: it names every key that can never match a material.
2. **Pre-flattening names in an existing file.** A server keeps its own `worth.yml`, so a
   file written before 1.13 may still say `log`, `sapling`, `wool` or `redrose`. Those
   materials do not exist on 1.13+; the items are `OAK_LOG`, `OAK_SAPLING`, `WHITE_WOOL`,
   `POPPY` and so on, and each variant needs its own entry. Spelling is not the problem —
   `oak_log`, `oaklog` and `OAK_LOG` are equivalent — the *name itself* is.
3. **Data-value sections.** A section of data values (`'0'`, `'1'`, …) only applies to the
   name it is nested under. On 1.13+ there are no data values, so a section named for an old
   material is dead weight unless it also has a `'*'` entry under a current name.
4. **Sections with several keys and no wildcard.** They price nothing (example 4 above).
5. **Negative values.** Any negative number, not just `-1`, disables the entry. Use `0` if
   you want an item to sell for nothing.
6. **Item not listed at all** — no price, no sale.

## The shipped default file

The bundled `worth.yml` (`Essence/src/main/resources/worth.yml`) is written in 1.13+ material
names with one entry per item, so a new install prices the list out of the box on any 1.13+
server. Every key names a material that has existed since 1.13, so the shipped file never
triggers the load-time report.

Entries that the old file wrote as one pre-flattening name with data values had to be
reinterpreted, because those items are separate materials now:

| Old entry | Written as | Why |
|---|---|---|
| `log: 2.0` | the six `*_log` materials at 2.0 | `LOG` was every log |
| `wool: {'0': 20}` | the sixteen `*_wool` colours at 20 | a one-key section meant "all wool" |
| `leaves: {'0': 1.0, '1': 1.0}` | the six `*_leaves` at 1.0 | the two-key section priced nothing at all |
| `sapling: {'0': 2.0, '*': 2.5}` | `oak_sapling` 2.0, the other five at 2.5 | the `'0'` price never applied; it was meant for oak |
| `step: 1.5` | `smooth_stone_slab` | the stone slab as an item |
| `claybrick: 5.0`, `brick: 21.0` | `brick: 5.0`, `bricks: 21.0` | 1.13 renamed the item and gave the block the old name |
| `irondoor` and `irondoorblock` | `iron_door: 22.0` | one material now; the door price was the higher one |
| `sugarcane` and `sugarcaneblock` | `sugar_cane: 10.0` | one material now |
| `water`/`stationarywater`, `lava`/`stationarylava`, `redstoneore`/`glowingredstoneore` | one entry each, `lava` at 25.0 | duplicate spellings of one material |

`doublestep: 1.0` is gone: a double stone slab has no item form since 1.13, and the material
it would map to (`SMOOTH_STONE`) only arrived in 1.14, so it could never price anything on a
1.13 server.

The remaining renames follow the 1.13 flattening directly — `rawfish` → `cod`, `grilledpork`
→ `cooked_porkchop`, `workbench` → `crafting_table`, `sulphur` → `gunpowder`, `watch` →
`clock`, `diode` → `repeater`, `soil` → `farmland`, `noteblock` → `note_block`, `woodsword`
→ `wooden_sword`, `gold*` → `golden_*`, and so on.

A pre-1.13 server keeps whatever `worth.yml` it already has, and this normalisation does not
change how that file is read there: legacy names still resolve, and the data-value lookups
still apply.
