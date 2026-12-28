# The vegetation of a mod's generator (R-39, step C)

The plan's step C (`docs/plans/mod-generators.md`) was to run the generator's own decoration step on the stand-in world, so the vegetation it removes disappears from the preview too. It is not built: measured first, it would change nothing in Archipelago World's default world.

## What the mod does

Read from its published jar, not seen in the game. After the game's decoration, it thins the vegetation of its small islands by its setting "Small islands' plants", then places chests on some islands.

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
- Why the mod's world is 4 points lower was not looked for. The numbers of trees agree within 2 %.
- Kelp and seagrass: 86 to 99 % of the real columns found at the mod's places with some, 77 to 100 % in the overworld.
- A sixth overworld run, savanna, is left out: it fell on the chunks the plains run had already decorated.

## Decision

The user chose on 2026-12-28 not to build step C for 1.5.0. The settings 0 and 1 are a known limit, R-47, not scheduled. No ADR: nothing is ruled out, and the approach stays in the plan.

## Review

A reviewer without the author's context found no defect in the code, and four stale or unclear points in the docs, fixed. Left: the spike asks for its real chunks from its own thread, as before this change, which would fail with C2ME; the surface spike goes through the server's thread.

## Not verified

- The trees of the preview's own tiles against the real chunks: the spike decorates copies of the real ground.

- A world with the setting at 0 or 1: the limit is read from the mod's code, not seen.
- Still open in the plan when R-39 closes: A.5 (an island over a sea, R-18), B.3 (levels 1 and 2 against the real ground) and E.6 (the reply on #43, the user's).
- Levels 1 and 2, which take their vegetation from level-0 tiles.
