# The preview on a mod's own generator (R-39)

Status: accepted by the user on 2026-12-26.

Goal: in a world whose terrain comes from a mod's own generator, the preview reaches the quality it has in the overworld: the right heights, ground, vegetation and villages. Asked in issue #43 for Archipelago World (NeoForge 1.21.1). Nothing here names that mod: every step goes through methods of the game that a generator overrides.

Legend: `[ ]` todo · `[~]` in progress (the text says what remains) · `[x]` done and verified · `[-]` dropped (with the reason).

## What was found (2026-12-26)

Read from the mod's published jar (MIT licence, no public repository) and from Farfield's code. Not reproduced in the game yet.

- The mod's generator extends the game's noise generator, so `PreviewDimension.refusal` accepts it, but it fills its chunks from an algorithm of its own. The preview reads the noise router, which that generator ignores: it draws a terrain the world never has, under the mod's biomes.
- The generator answers `getBaseHeight` from its own terrain. It also changes the ground after the surface rules (`buildSurface`), and thins the vegetation after the features (`applyBiomeDecoration`).
- Its villages use a structure placement of its own. `PreviewVillages` reads the game's random spread only.
- Cost of its terrain, measured outside the game on one seed, with settings close to its defaults: 0.7 to 9 us a sample, against 25 to 42 us for the preview's own search (ADR-133). Five threads gave the same 40 tiles as one. The 4-block grid is off by 0.1 block on average.
- Water above the sea covers about 0.4 % of its land.
- It also has a sky mode, of floating islands: `getBaseHeight` gives their top only, `getBaseColumn` their underside too, and there is no sea under them. Not measured.

## Approach

A generator is "its own" when its class overrides the game's terrain fill. For such a generator the preview asks the generator instead of the noise. The game's own generator keeps today's path, unchanged.

The method names differ between loaders at run time, so the override is recognized by the shape of its parameters, as `OwnMethods` does for the surface rules. An override may also just call the game's and add to it: A.2 therefore compares the two heights on a few columns, and keeps today's path when they agree.

## Decisions

- [x] D.1 Decided 2026-12-26: A and B ship in 1.5.0, C too if its comparison with real chunks is good. Decided 2026-12-28: C is not built for 1.5.0, since the mod removes nothing in its default world; it waits as R-47.
- [x] D.2 Decided 2026-12-26: a generator that fills its own terrain but gives no usable height (not overridden, or too slow) gets no preview in that dimension, with the reason in the log, rather than a false terrain.
- [x] D.3 Decided 2026-12-26: water above the sea and stacked layers (an island over a ground) go to R-18. Both change the tile format, so it changes once. On floating islands that water can be a much larger share than the 0.4 % measured here.

## Steps

### A. The right terrain (fixes the issue)

- [x] A.1 Extraction, no behavior change: the surface search leaves `NoisePreview` (1,801 lines, in the ratchet) for a class of its own. Part of R-22.
- [x] A.2 Recognize a generator with its own terrain, time its `getBaseHeight` when the dimension opens, and log one line that says which path the dimension takes and why.
- [x] A.3 Heights from the generator at every tile level, for the tiles, the villages and the biome samples.
- [x] A.4 Tiles built from another source of terrain are built again: the preview folder records its source, and only a dimension whose source changed is dropped. No format bump, so no other world rebuilds its tiles.
- [~] A.5 (what remains is in R-18: seen right over the void, 2026-12-27; an island over a sea is still drawn as a column down to it, which needs the second layer of R-18) Floating islands: the underside of the ground read from the generator's `getBaseColumn` and stored as the End's is (ADR-159), so an island is not drawn as a column down to the bottom of the world.
- [x] A.6 The sea only where the generator lays one: today the preview fills everything under the sea level with water, which would draw a false sea under a sky world.
- [x] A.7 Villages from any structure placement, asked chunk by chunk when it is not the game's random spread.

### B. The ground

- [x] B.1 Extraction, no behavior change: the ground leaves `PreviewFeatures` (1,342 lines, now 758) for `PreviewGround`, `RulesStandIn` and `SurfaceInputs`.
- [x] B.2 For a generator with its own terrain, level-0 tiles run its `buildSurface` on the stand-in chunk, with the stand-in region and the noise chunk prepared beforehand, so nothing asks the real world for structures. Changed on 2026-12-27: the noise chunk has to estimate the preliminary surface as the game does, or the step finds nothing to change (ADR-200). A failure falls back to the rules alone and is logged once.
- [x] B.3 (levels 1 and 2 compared with the real ground on 2026-12-28: 82.9 and 76.2 % of the tops right on land, 86.9 and 81.6 % in the game's own overworld) Coarse tiles: levels 1 and 2 follow, since their ground is measured on level-0 tiles. From level 3 the rules run alone: 81.3 % of 256 cell centers match the level-0 tile at 0, 0.

### C. The vegetation

- [-] C.1 (R-47, not scheduled: with its default setting the mod removes nothing, journal 2026-12-28-mod-vegetation) When the generator overrides `applyBiomeDecoration`, call that method on the stand-in region. A mixin on the game's own method runs the preview's decoration in its place when the region is the stand-in one, so the cost guard, the excluded features and "no structures" still hold, and the mod's thinning runs after it. A block it removes already disappears from the tile.
- [-] C.2 (goes with C.1) A failure in the mod's part keeps the features already placed, and is logged once.

### E. Proof and docs

- [x] E.1 (for A) Unit tests in `core` for what can live there: the choice of the path, the recorded source of the tiles. Each seen failing once.
- [x] E.2 (done for A: heights on dev servers and views in a client, in the three modes; for B: views of the natural world before and after; C not built) The issue reproduced first on NeoForge 1.21.1, then the same views after A, B and C. A second world in the mod's sky mode for A.5 and A.6.
- [x] E.3 (for A: heights and ground on 4 x 4 chunks; for B: 8 x 8 chunks in 32 land biomes, 99.9 % on land and 97.0 % on the sea floor, held back by R-44; trees and plants on 14 places of 8 x 8 chunks, 93 % of the real trunk columns found, against 97 % in the game's own overworld; in the tiles, 77 % of the real crown columns against 75 %) Comparison with real chunks, 8 x 8 for several biomes: heights, top block (`spike surface`), trees and plants (`spike features`). Target: the overworld's level, 98 to 100 % of the top blocks right.
- [x] E.4 (for A) The game's own overworld: the same tiles before and after, beyond the difference two builds of the same code already show, and the same time a tile.
- [x] E.5 (for A, 2026-12-27) Every loader and version starts and builds its preview, since the mixin and the generator's methods differ between them. The mod itself exists on NeoForge 1.21.1 only.
- [~] E.6 (ADR-199 and the listing's line written, the reply on #43 left for the user) An ADR for the rule (the generator is asked, never a list of mods), the listing's line, the reply on #43 for the user to post.

Pull requests: A alone, then B. C is left to R-47 (D.1).

## What stays different

- As in the overworld today: no overhangs or ravines, and villages of approximate houses.
- Until R-47: small islands set to few or no plants, or a world without that setting, keep all their vegetation in the preview.
- Levels 1 and 2 are up to 6 points under the overworld's on land; from level 3, 81.3 % of the cell centers of one tile match the level-0 tile.
- Until R-18 (D.3): an island over a sea drawn as a column down to it, no lakes and rivers above the sea, and a tile holds its highest layer only, so a ground under a floating island is not drawn.
- Generators that do not extend the game's noise generator stay without preview. That is R-18's subject (milestone-2, G.4).

## Risks

- C.1 is the most fragile step: another mod may hook the same method. If it does not hold, A and B stand without it and the preview shows more trees than the world.
- A generator may not support calls from several threads. Archipelago World's terrain does; its biome source was not measured.
- A mod may let the player change its settings on an existing world. The tiles then stay as they were built until the preview is rebuilt.
- R-18 and R-22 touch the same files: A.1 and B.1 go in before either starts.
