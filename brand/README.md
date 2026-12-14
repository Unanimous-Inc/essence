# Essence brand assets

Original vector artwork for Essence, shipped under the same GPL-3.0-only licence as the
rest of this repository. Every letterform is a closed filled outline, so nothing depends on
an installed font; there are no external references, no raster images, no filters and no
blur.

## The mark

**The sigil** — a cut-stone rhombus, bisected by a cross, on its own dark ground. It is one
of ten shape languages drawn in `brand/exploration/`, where it was the strongest silhouette
at 32px and the only one that reads as a glyph rather than an icon; that is what stops the
mark looking like a mod that drew a picture.

Construction, if it ever needs to be redrawn: 128-unit grid; rounded tile inset 4 with a
26-unit corner radius in Midnight; rhombus with half-diagonals 44 × 54 and a 19-unit band;
a 12-unit stem (y 22–106) and 12-unit bar (x 26–102) through the centre, both stopping
inside the band so the rhombus keeps its points; one vertical `linearGradient` from Ice to
Ice deep across the whole glyph.

**Alternate: the letterform S.** `brand/exploration/marks/01-letterform-s.svg` (framed:
`brand/exploration/framed/01-letterform-s-*`) is the safest of the ten — a monogram taken
from the word itself, legible at any size. It is the fallback if the sigil is rejected: it
is a one-line swap of the mark body, with the wordmark, palette and layout unchanged.

## Palette

Dark-first: the mark carries its own near-black ground, so the same file holds on white, on
GitHub dark, on a Discord rail and on a release page.

| Name | Hex | Where it is allowed |
|---|---|---|
| Midnight | `#080D1A` | The mark's tile. Nothing else |
| Deep | `#04070F` | Reserved inside the mark — shadow only |
| Ice | `#A9E4FF` | The glyph, light end of the one gradient |
| Ice deep | `#6FB4D8` | The glyph, deep end of the one gradient |
| Haze | `#6E86A6` | The wordmark — 3.7:1 on `#FFFFFF`, 5.1:1 on `#0D1117` |
| Frost | `#CFE6F7` | Optional dark-surface wordmark (11:1 on `#0D1117`), never on white |

One accent, one gradient, no third colour. The wordmark is Haze so the shipped lockup is
honest in both GitHub themes; on a surface that is always dark, swap the fill to Frost.

## Decision record

- **Emerald set (directions A, B, C): retired.** The maintainer asked for something darker
  than a flat emerald icon.
- **Horizon set (directions D, E, F): retired.** Rejected outright on sight.
- **Exploration of ten shape languages: kept** in `brand/exploration/` as the record of how
  the sigil was chosen. Nothing in it ships.
- The wordmark has not changed through any of these pivots: seven closed filled outlines on a
  100-unit cap height at one 18-unit weight, with per-pair advances `ES 23, SS 25, SE 23,
  EN 23, NC 21, CE 22` at cap 100.

## Files

| File | What it is |
|---|---|
| `essence-mark.svg` | Square mark alone: GitHub avatar, org logo, Discord icon, favicon |
| `essence-logo.svg` | Primary horizontal lockup: mark plus `ESSENCE` |
| `essence-logo-stacked.svg` | Stacked lockup for narrow placements |
| `png/essence-mark-{1024,256,64}.png` | Square mark exports |
| `png/essence-logo-1024.png` | Horizontal lockup, 1024px wide |
| `exploration/` | The ten-mark contact sheet and the shortlist renders, kept as history |
| `variants/direction-a…f` | **Retired** emerald and horizon directions |

The mark inside both lockups is the same path data as `essence-mark.svg`, not a redraw.

## Using it

- Always on its own Midnight tile, never knocked out to transparency. That is what lets one
  file work on light and dark surfaces.
- Keep the light in the Ice range: no second accent, no recolouring the glyph.
- Leave clear space of at least a quarter of the mark's width on every side.
- Minimum size: 24px for the horizontal lockup, 16px for the square mark.
- Do not re-typeset the wordmark: the text is outlined, so any new wording is a new drawing.
- Do not stretch, rotate, outline or add a shadow, and do not place the mark on a photograph.

Re-rendering after an edit to the SVGs:

```sh
rsvg-convert -w 1024 -h 1024 brand/essence-mark.svg -o brand/png/essence-mark-1024.png
rsvg-convert -w 256 brand/essence-mark.svg -o brand/png/essence-mark-256.png
rsvg-convert -w 64  brand/essence-mark.svg -o brand/png/essence-mark-64.png
rsvg-convert -w 1024 brand/essence-logo.svg -o brand/png/essence-logo-1024.png
```
