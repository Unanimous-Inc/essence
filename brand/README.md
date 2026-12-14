# Essence brand assets

Original vector artwork for Essence, shipped under the same GPL-3.0-only licence as
the rest of this repository. Every letterform is outlined into paths, so nothing here
depends on an installed font; there are no external references, no raster images and
no effects that a sanitising renderer can strip.

## Palette

| Name | Hex | Role |
|---|---|---|
| Essence Teal | `#0D9488` | The only colour in the artwork: every mark, every letterform |
| Ink | `#0F172A` | Neutral for documentation text around the logo |
| Paper | `#F8FAFC` | Neutral for light surfaces and previews |

The artwork is a single flat colour on a transparent background, so it inherits
whatever it is placed on. `#0D9488` keeps roughly 3.6:1 contrast on white and 5.2:1 on
GitHub's dark background (`#0D1117`), which is what lets one file serve both themes
without a second colour variant.

## The mark

A chamfered block with a gem knocked out of its centre: the suite (the block, the
Minecraft unit) around the precious thing at its core (the gem, the *essence*).

Construction, if it ever needs to be redrawn: a 128-unit grid, a block inset 8 units
from the edge with 16-unit 45° corner chamfers, and a diamond core with a 27-unit
half-diagonal. The 45° chamfers on the block echo the corners of the gem, and the same
45° language runs through the wordmark's flat terminals.

The wordmark is geometric caps on a 100-unit cap height at one 18-unit weight, and every
letter is a closed filled outline — `fill="none"`, `stroke` and `<text>` appear nowhere in
these files, so nothing depends on a font being installed:

- **E** (62 wide) and **N** (76) are single closed polygons; the N's diagonal is solved so
  its perpendicular weight matches the stems exactly.
- **S** (66) is two 300° elliptical annular sectors — 33×30 outer, 15×12 inner — whose cut
  ends fall inside the other bowl, so the bands fuse into one continuous stroke and the two
  counters stay open instead of nearly closing.
- **C** (60 ink) is one elliptical annular sector, 35×50 outer, cut at ±44°.

All terminals are flat cuts — square on E and N, horizontal on S, radial on C. The seven
gaps are set per pair rather than from one tracking value (`ES 23, SS 25, SE 23, EN 23,
NC 21, CE 22` at cap 100), tuned against the rendered word at 64, 128 and 256px until the
rhythm reads evenly; they are not mechanically equal, and should not be made so.

## Files

| File | What it is |
|---|---|
| `essence-mark.svg` | Square mark alone: GitHub avatar, org logo, Discord icon, favicon |
| `essence-logo.svg` | Primary horizontal lockup: mark plus `ESSENCE` |
| `essence-logo-stacked.svg` | Stacked lockup, for places too narrow for the horizontal one |
| `png/essence-mark-1024.png` | 1024×1024 export of the mark |
| `png/essence-mark-256.png` | 256×256 export of the mark |
| `png/essence-mark-64.png` | 64×64 export of the mark |
| `png/essence-logo-1024.png` | 1024px-wide export of the horizontal lockup |
| `variants/direction-{a,b,c}.svg` / `.png` | The three directions from the pick sheet |

The mark inside the lockups is the same path data as `essence-mark.svg`, not a redraw.

## Directions

**Direction A — block and gem (chosen).** A chamfered block with a diamond cut out of
its centre: the plugin suite around the essence at its core. It signals "Minecraft
block, refined" without borrowing anyone's block, and it holds its shape from 1024px
down to a 16px favicon because it is two masses and no thin detail; the only place it
does not work is where the mark needs a filled silhouette with no knockout at all,
such as a single-colour stencil or an embroidery file.

**Direction B — distillate.** A teardrop, the literal reading of essence as something
distilled out of a larger whole, so it signals refinement and inheritance from
EssentialsX more directly than A does. It reads instantly at avatar size and would suit
the releases page, but a drop is a common brand shape, it says nothing about Minecraft
or commands, and its narrow spine turns to a spike below about 24px.

**Direction C — orbit.** A solid core with a ring breaking behind it: the core plugin
with the Discord and XMPP addons circling it. It signals a platform with satellites
rather than a suite of commands, it is the most "developer tool" of the three and the
least tied to the server metaphor, and its thin ring and open gap are the first things
to disappear at favicon size, where it degrades into a smudge.

**Why A.** It is the only direction that survives 16px unchanged, it is the only one
whose geometry repeats in the wordmark, and "the core inside the block" describes what
Essence actually is — a block-world plugin suite with an independent core — rather than
what it is made from. B is the better story for a launch post and C is the better story
for an API, but the avatar, the README header and the favicon all have to work, and A
is the one that does.

## Using it

- Keep the palette: `#0D9488` on any background, nothing else, no gradients or shadows.
- Leave clear space of at least a quarter of the mark's width on every side.
- Minimum size: 24px for the horizontal lockup, 16px for the square mark.
- Do not re-typeset the wordmark: the text is outlined, so any new wording is a new drawing.
- Do not stretch, rotate or add an outline, and do not place the mark on a photograph.

Re-rendering after an edit to the SVGs:

```sh
rsvg-convert -w 1024 -h 1024 brand/essence-mark.svg -o brand/png/essence-mark-1024.png
rsvg-convert -w 256 brand/essence-mark.svg -o brand/png/essence-mark-256.png
rsvg-convert -w 64  brand/essence-mark.svg -o brand/png/essence-mark-64.png
rsvg-convert -w 1024 brand/essence-logo.svg -o brand/png/essence-logo-1024.png
for d in a b c; do rsvg-convert -w 1024 brand/variants/direction-$d.svg -o brand/variants/direction-$d.png; done
```
