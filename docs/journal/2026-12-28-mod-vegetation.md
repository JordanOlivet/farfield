# The vegetation of a mod's generator (R-39, step C)

The plan's step C (`docs/plans/mod-generators.md`) was to run the generator's own decoration step on the stand-in world, so the vegetation it removes disappears from the preview too. It is not built: measured first, it would change nothing in Archipelago World's default world.

## What the mod does

Read from its published jar, then seen in the game (below). After the game's decoration, it thins the vegetation of its small islands by its setting "Small islands' plants", then places chests on some islands.

| Setting | The small islands | The preview |
|---|---|---|
| 2, what its world type gives new worlds | full vegetation, nothing removed | nothing to remove |
| 1 | a third of the trees, the other plants stay | too many trees |
| 0, also what a world without the setting gets | bare | trees and plants the world does not have |

## Trees and plants against real chunks

`/farfield spike features` found no biome in such a world, as `spike surface` before it: it now takes a position too, `spike features at X Z`, over 8 x 8 chunks. It decorates copies of the real chunks taken before their features, so it judges the features and where they land, not the preview's ground, which steps A and B measured.

NeoForge 1.21.1 dev servers, 2026-12-28, new worlds, the same seed, no player. Columns with a trunk:

| World | Places | Real | In the stand-in | In both | Real ones found |
|---|---|---|---|---|---|
| Archipelago World, setting at 2 | 14 | 738 | 750 | 687 | 93 % |
| The game's own overworld | 5 | 717 | 726 | 695 | 97 % |

- No feature failed at any place, and no copied chunk already had its features.
- The lowest in the mod's world: 84 % at -2500, 480 (64 of 76, the same number on both sides), 93 % at 0, 400 and 95 % at 0, -450. The game's plains had 73 % (11 of 15). Two places have next to no tree and found none of their columns: 0 of 3 at -2600, 620 and 0 of 1 at 1000, 1000. The stand-in has no structures, which may be what these logs are; not looked at.
- Part of the difference is the game's own: a second new world of the same seed gave 288 of 288 at 0, -450, where the first gave 266 of 280, and 295 of 311 at 0, 400 against 284 of 305. The order in which chunks are decorated changes from run to run. The numbers of trees agree within 2 %.
- Kelp and seagrass: 86 to 99 % of the real columns found at the mod's places with some, 77 to 100 % in the overworld.
- A sixth overworld run, savanna, is left out: it fell on the chunks the plains run had already decorated.

## Decision

The user chose on 2026-12-28 not to build step C for 1.5.0. The settings 0 and 1 are a known limit, R-47, not scheduled. No ADR: nothing is ruled out, and the approach stays in the plan.

## Review

A reviewer without the author's context found no defect in the code, and four stale or unclear points in the docs, fixed. Left: the spike asks for its real chunks from its own thread, as before this change, which would fail with C2ME; the surface spike goes through the server's thread.

## The tiles themselves, and the settings 0 and 1

The user asked for the open checks before the merge. A temporary probe, not kept, built the tiles of levels 0, 1 and 2 over a square of 256 blocks and compared them with its real chunks: heights at the samples, the top block at each cell's center (a snowy top counts as right where the real ground has a snow layer or stands under a crown), and trees in the tiles' 2-block voxels, 16 blocks in from the edges. NeoForge 1.21.1 dev servers, 2026-12-28.

| | Archipelago World, setting at 2, 5 places | The game's own overworld, 4 places |
|---|---|---|
| Heights over 2 blocks off, levels 0, 1, 2 | 0.8, 0.8, 0.9 % | 6.2, 6.1, 6.5 % |
| Top block right on land, levels 0, 1, 2 | 95.4, 82.9, 76.2 % | 95.5, 86.9, 81.6 % |
| Top block right on the sea floor, levels 0, 1, 2 | 94.2, 72.6, 70.4 % | 94.0, 75.3, 69.0 % |
| Real crown columns found at level 0 | 77 % (7,662 of 9,939) | 75 % (7,171 of 9,499) |
| Plants on land, tile against real | 89 % | 93 % |

- So the preview of the mod's world is at the overworld's level, trees included. Levels 1 and 2 are up to 6 points lower on land.
- The share of cells under a canopy at levels 1 and 2 follows the real one, but in the densest forests: 36 % for 50 % in the mod's world, 29 to 30 % for 39 % in the overworld.
- The crowns vary much by place in the mod's world: 43 % found at -2500, 480, 95 % at 2800, 0.
- Setting at 0: at -2500, 480 and 2800, 0 the real world has 1 crown column and 50 plants, the tiles 815 and 3,914. The mod also removes sea plants around these islands: `spike features` counts 180 real columns there against 2,143 with the setting at 2 at 2800, 0, and 1,527 against 2,709 at -2500, 480.
- Setting at 1: at the same places 454 real crown columns against 601 in the tiles, 222 in both; the plants stay (4,162 against 3,940).

## Not verified

- A client view of a world at 0 or 1: the difference is counted, not looked at.
- Still open in the plan when R-39 closes: A.5 (an island over a sea, R-18) and E.6 (the reply on #43, the user's).
