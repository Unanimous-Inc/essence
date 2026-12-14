# Selling prices in `worth.yml`

`worth.yml` is the price list behind `/sell` (single items, bulk lists and `/sell blocks`)
and `/worth`. The file is loaded from `plugins/Essence/worth.yml` with the jar's copy as
fallback, and `/setworth` writes new entries into it. An item with no price cannot be sold;
the command fails with `itemCannotBeSold`.

This page describes the rules the loader actually implements
(`Essence/src/main/java/dev/essence/core/Worth.java`), because they are narrower than the
comments in the shipped file suggest.

## How the lookup key is built

The key is derived from the material name alone: lowercased, with every underscore removed
(`Worth.java:35`).

| Item | Lookup key |
|---|---|
| `DIAMOND_PICKAXE` | `diamondpickaxe` |
| `OAK_LOG` | `oaklog` |
| `BREAD` | `bread` |

Nothing else is normalised. `diamond_pickaxe`, `DIAMOND_PICKAXE` and `DiamondPickaxe` are
three different YAML keys and none of them is ever read; only a key spelled exactly
`diamondpickaxe` matches. `/setworth` is the safe way to create keys, since it writes this
form (`Worth.java:142`).

## Precedence when a name is matched

Each candidate is tried in order; the first one that yields a non-negative number wins.

1. `worth.<name>.<durability>` — data value of the stack, **pre-1.13 servers only**
   (`Worth.java:37-41`; the gate is `VersionUtil.PRE_FLATTENING` at
   `Essence/src/main/java/dev/essence/core/utils/VersionUtil.java:57`).
2. `worth.<name>.0` — but only when `worth.<name>` is a section holding exactly one key
   (`Worth.java:44-49`).
3. `worth.<name>.*` — the wildcard of a section (`Worth.java:52-54`).
4. A scalar `worth.<name>` (`Worth.java:57-59`).
5. Otherwise there is no price and `getPrice` returns `null` (`Worth.java:61-63`).

Two further rules:

- **A negative value means "unset".** The lookup starts at `-1` and treats any negative
  result as a miss (`Worth.java:33,44,52,57,61`). `-1` is not a price of minus one; it is
  "this item cannot be sold". `0` is a real price — items sell for free.
- **The price is per item.** `getPrice` never looks at the stack amount; `/sell` multiplies
  by the amount sold (`Commandsell.java:110`) and by the server's sell multiplier
  (`Commandsell.java:97`).

## Examples

With the item `OAK_LEAVES`, whose key is `oakleaves`:

```yml
worth:
  oakleaves: 1.5            # 1.5  — scalar (rule 4)
```

```yml
worth:
  oakleaves:
    '0': 3.25               # 3.25 — the section has one key, so it is read as data value 0 (rule 2)
```

```yml
worth:
  oaksapling:
    '0': 2.0                # 2.5  — two keys, so rule 2 is skipped and the wildcard answers (rule 3)
    '*': 2.5
```

```yml
worth:
  oakleaves:
    '0': 1.0                # no price — no '0' branch (two keys), no wildcard, no scalar
    '1': 1.0
```

## Why my prices are not applying

Check these in order.

1. **Name form.** The key must be the lowercase, underscore-free material name. Delete the
   underscores from a key that has them, or set the price with `/setworth`.
2. **Pre-1.13 names.** The shipped default file still uses names from before the flattening
   (see below). `log`, `sapling`, `wool` and `leaves` match no item on a 1.13+ server, since
   the items are now `OAK_LOG`, `OAK_SAPLING`, `WHITE_WOOL`, `OAK_LEAVES` and so on. Each
   flattened variant needs its own entry.
3. **Data-value sections.** A section of data values (`'0'`, `'1'`, …) only applies to the
   name it is nested under. On 1.13+ there are no data values, so a section named for an old
   material is dead weight unless it also has a `'*'` entry under a current name.
4. **Sections with several keys and no wildcard.** They price nothing (example 4 above).
5. **Negative values.** Any negative number, not just `-1`, disables the entry. Use `0` if
   you want an item to sell for nothing.
6. **Item not listed at all** — no price, no sale.

## The shipped default file is pre-flattening

The bundled `worth.yml` (`Essence/src/main/resources/worth.yml`) was written for the
pre-1.13 id/metadata model, so a large part of it does not apply on a flattened (1.13+)
server. Entries whose names survived flattening still work — `diamondpickaxe: 650.0` at
line 28 prices `DIAMOND_PICKAXE` and `bread: 30.0` at line 36 prices `BREAD` — but the
stale names are inert: `log: 2.0` (line 8) never matches `OAK_LOG`, and the `sapling`
section (lines 20-22) never matches `OAK_SAPLING`, because the lookup builds `oaklog` and
`oaksapling`. Of the 166 top-level entries in the file, 62 name nothing in the bundled item
database (`Essence/src/main/resources/items.json`, 1658 materials); most of those are old
names such as `log`, `wool`, `workbench`, `grilledpork`, `redrose` and `step`, though a few
(`water`, `lava`, `sign`) are still real block materials. Fixing the default file is tracked
separately; this page only documents the current behaviour.
