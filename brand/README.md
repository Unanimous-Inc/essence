# Essence brand assets

Original vector artwork for Essence, shipped under the same GPL-3.0-only licence as the
rest of this repository. Every letterform is a closed filled outline, so nothing depends on
an installed font; there are no external references, no raster images, no filters and no
blur.

**The emerald set is retired.** Directions A, B and C (`variants/direction-{a,b,c}`) and the
teal-on-transparency palette are kept on disk as history and are not referenced anywhere.
The reason is simple: the maintainer wanted a dark, horizon-led identity rather than a flat
emerald icon, and a mark that carries its own dark ground instead of relying on whatever
surface it lands on.

## Palette

Dark-first: the artwork is built to sit on a deep near-black field, and the mark carries
that field with it so it also holds on white.

| Name | Hex | Where it is allowed |
|---|---|---|
| Midnight | `#080D1A` | The mark's ground. The rounded tile, nothing else |
| Deep | `#04070F` | The horizon cut and the shadow inside the mark |
| Lift | `#0D1526` | The near side of a curved horizon (direction E only) |
| Ice | `#A9E4FF` | The light: the gradient's top stop, hairline glow |
| Ice deep | `#6FB4D8` | The light: the gradient's bottom stop |
| Haze | `#6E86A6` | The wordmark — 3.7:1 on `#FFFFFF`, 5.1:1 on `#0D1117` |
| Frost | `#CFE6F7` | Optional dark-surface wordmark swap (11:1 on `#0D1117`), never on white |

The shipped lockup uses Haze so one file is honest in both GitHub themes. On a surface that
is always dark — a release page, a Discord banner, a launcher — swap the wordmark fill to
Frost for a brighter lockup; Frost on white is 1.3:1 and must not be used there. There is at
most one gradient in any file, always `Ice → Ice deep`, always a `linearGradient` with
`gradientUnits="objectBoundingBox"`.

## The mark

**Clearing.** The gem from the retired identity, half-risen: the upper half of the diamond
clears a horizon line and the lower half is its reflection under that line. The story is the
one word the maintainer used — horizon — without drawing a sun, and the shape is the same
diamond that has meant Essence since the first mark, so nothing about the identity restarts.

Construction, if it ever needs to be redrawn: 128-unit grid; rounded tile inset 4 with a
26-unit corner radius in Midnight; a diamond whose horizontal axis sits exactly on the
horizon at y=78, half-diagonal 48, apex at y=30; a 3-unit Deep cut on the horizon with a
1-unit Ice glow at 0.16 below it; the reflection mirrored about the horizon at 0.13 with an
inner 0.35 Midnight shadow so it reads as depth rather than a second shape.

The wordmark is unchanged from the previous identity and is the part that is finished: seven
closed filled outlines on a 100-unit cap height at one 18-unit weight (E and N are polygons,
S is two 300° elliptical annular sectors, C is an elliptical annular sector), with per-pair
advances `ES 23, SS 25, SE 23, EN 23, NC 21, CE 22` at cap 100.

## Files

| File | What it is |
|---|---|
| `essence-mark.svg` | Square mark alone: GitHub avatar, org logo, Discord icon, favicon |
| `essence-logo.svg` | Primary horizontal lockup: mark plus `ESSENCE` |
| `essence-logo-stacked.svg` | Stacked lockup for narrow placements |
| `png/essence-mark-{1024,256,64}.png` | Square mark exports |
| `png/essence-logo-1024.png` | Horizontal lockup, 1024px wide |
| `variants/direction-d.svg` + `.png` | Rising disc |
| `variants/direction-e.svg` + `.png` | Curved horizon with strata |
| `variants/direction-f.svg` + `.png` | Clearing (chosen) |
| `variants/direction-a,b,c` | **Retired** emerald directions, kept as history |

The mark inside the lockups is the same path data as `essence-mark.svg`, not a redraw.

## Directions

**D — rising disc.** A disc with an ice gradient clears a horizon line, with a glow under
the cut: the most literal reading of the brief and the warmest of the three. It is also the
most borrowed shape in software, and beside a wordmark it reads closer to a weather icon
than to a plugin suite, which is the risk that kept it out of the primary.

**E — curved horizon.** A wide arc cut by a lighter field below it, with two hairlines above
standing in for atmosphere: abstract, quiet, and the least literal of the three. It is the
most elegant at 1024 and the weakest at 32, where the hairlines fill in and it collapses
into a smudge of bands — the one thing a mark cannot afford.

**F — clearing (chosen).** The diamond half-risen over a horizon with its reflection beneath
it. It keeps the gem that already meant Essence, gives the horizon story without a sun, and
holds at 32px because it is one bright triangle on a dark ground with no thin detail to lose.

**Why F.** It is the only one of the three that is still a recognisable shape at 32px, the
only one that connects to the identity it replaces, and the only one whose silhouette is not
borrowed from every sunrise icon in existence. D is the better illustration and E the better
poster; F is the better mark.

## Using it

- The mark is dark-first: always on its own Midnight tile, never knocked out to transparency.
  That is what lets the same file work on `#FFFFFF`, `#0D1117`, Discord and a launcher.
- Keep the light in the Ice range: no other accent, no third colour, no recolouring the gem.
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
for d in d e f; do rsvg-convert -w 1024 brand/variants/direction-$d.svg -o brand/variants/direction-$d.png; done
```
