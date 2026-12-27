# The preview on a mod's own generator (R-39)

Plan: `docs/plans/mod-generators.md`. Asked in issue #43 for Archipelago World.

## Reproduced (2026-12-26)

NeoForge 1.21.1 dev server, Farfield at `9e5a6bfd`, Archipelago World 1.1.4 (the file is named 1.0.0), its world type, seed 42, no player, the spawn pregeneration off. Measured by `/farfield spike heights` and `/farfield spike surface`; not looked at in a client.

- The preview's heights against the generator's `getBaseHeight`, samples every 4 blocks, by the search the tiles use: at 0, 0, 529 of 795 checked samples off by more than 8 blocks, 22.4 blocks on average, 131 at worst; at 2800, 0, 403 of 931, 10.3 on average, 88 at worst. The checked samples are those where the preview's three searches differ and one in 64 of the others, so these shares are not those of the whole tile.
- `0 village structure sets`: the mod's villages are not seen by the preview, as the plan says.
- The ground, 4 x 4 chunks around 200, 0: on the real heights, the surface rules alone give the right top block in 100 % of their columns and 97.3 % of the cells. At that place the mod's own `buildSurface` changes almost nothing the preview shows. Step B is measured in more biomes before it is built.
- The preview's search takes 16 to 18 us a sample there.

## Ruled out on the way

- A first run sent no valid command: the script that feeds the server split its lines on a character the expected pattern also held. Nothing was measured in it.

## Step A built (2026-12-27)

The rule is ADR-199. NeoForge 1.21.1 dev server, seed 42, no player.

- Heights against the real chunks (`/farfield spike surface`, which now reports them for every generator), 4 x 4 chunks each, before the features. Natural world: off by 0.26 blocks on average at 200, 0, by 1.11 at 0, 300 and by 0.01 at 2800, 0. Sky world (`sky_world`): 0.77 at 0, 0 and 0.66 at 300, 100. Floating islands over a sea (`sky_islands`), at 0, 0: 0.00. No column off by more than 8 blocks at any of them, 5 at worst. So `getBaseHeight` matches what the mod generates.
- What the dimension says: `sea at 63` in the natural world, `no sea` in the sky world; `3 village structure sets, 3 with a placement of its own`, none before.
- The ground at those places: 100 % of the ruled columns right, but at 300, 100 of the sky world, 88.3 % (dirt drawn as grass in its river biome). That is what step B would correct.
- Time: 35 ms a coarse quarter's heights, 171 ms a level-0 quarter's in the spike, the first after the start. The median height is 43 to 62 us when the server has just started (90 to 103 us with its column, which the limit counts too), before the compiler has worked on it; 0.7 to 9 us once warm, outside the game.
- The game's own overworld (seed 42, 64 tiles of every level around 0, 0), against the commit before: of 1,065,024 samples no height differs, nor any sea, frozen cell, biome or village. 6,357 tops of 1,048,576 cells differ, and 5,658 between two builds of the old code. Both took 0.6 to 0.7 min.
- Unit tests: 14 new, each seen failing with a bug planted in the code it covers. One planted bug was not seen, the levels' bits left set after a clear: it changes no answer, only the time of a lookup.

### The review (2026-12-27)

A reviewer without the author's context found seven defects. Six are fixed or settled:

- A height measured too slow at one start, or one that failed, deleted the whole preview. The tiles the generator told itself now stay; only those of the noise go.
- The pregeneration's done tasks did not run again when no tile was left to drop, nor on a server without players. The change of source now decides, and a dimension with a done task is entered once at the start.
- Under a sky world, a biome's canopy could stand at the bottom of the void; houses, lakes and fluids were still held to the sea level of the settings.
- The sea was looked for in the heights only. The generator's column is read too.
- A fill that only calls the game's own loses its preview when it does not answer its heights: kept, as D.2 decided, and said in ADR-199.
- Not fixed: in multiplayer a client keeps the old tiles of its copy where the server has no new one. The protocol has no message for a tile that is gone, and `TILE_ABSENT` also answers a tile out of range. Written as a limit in ADR-199.

Smaller points left as they are: about 200 heights are asked on the server thread when a dimension opens (up to 3 s with a generator at 20 ms a height), and in single player the meshes of dropped tiles stay until a new tile covers them.

After the fixes, on the dev server: the natural world with its record removed and its task marked done, no player: `3 tiles of another terrain dropped`, `pregen 1: runs again`, `done, 64 tiles` 20 s later; the next start dropped nothing. The heights of the natural and sky worlds are those measured before.

The overworld was compared again after the fixes: no height, sea, frozen cell, biome or village differs; 1,207 tops do, against 5,391 between two builds of the old code. 64 tiles in 0.7 min on both sides, run side by side.

A second reviewer read these fixes and found nothing important. Fixed after it: the void's height counts as no land also where the settings' sea lies under the world. Left: a drop stopped halfway, then the mod removed before the next start, leaves holes the pregeneration does not fill again (players' views do); a kill between the source's record and the tasks' file does the same.

### Every loader and version

A dev server each, without the mod: Forge and Fabric 1.20.1, Fabric 1.21.1, NeoForge and Fabric 1.21.11, 26.1.2, 26.2 and 26.3. Each started, said `the game's own terrain`, built a tile and stopped, with no Farfield error. The mod exists on NeoForge 1.21.1 only, so the generator's path ran there only.

### In a client (2026-12-27)

NeoForge 1.21.1, `mod-check.py` with the mod's jar, copies of the dev server's worlds, 854x480. Each view was shot with the preview, then again once the game had generated part of the terrain in view.

| World | Seen | Pixels that differ |
|---|---|---|
| Natural, 1000, 1000 | the icebergs, the seabed, the coasts at the same places | 3.95 % |
| Natural, the village at -164, -195 (`/locate`) | approximate houses at the real village's place, the same hill, lake and forest | not counted |
| Sky (`sky_world`), 600, 600, from above, level and below | the islands with their undersides, no sea | 0.52 to 0.53 % |
| Islands over a sea (`sky_islands`), 750, 750 | the island is drawn as a tower down to the sea; the real one floats | 6.46 % |

- The tower: the stored undersides are right (193 floating samples at level 0), but the mesh takes a column down solid as soon as one sample of its place goes down solid, so the ring of cells between the island and the seabed closes it. Letting the island float there would show a hole in the sea under it, since a sample holds one layer. It goes to R-18 with the second layer. The mode is off in the mod's own preset.
- Black strips along distant coasts, in the preview: seen as well in the game's own overworld with the code before this change (test world, 208, 230, 2700). Not looked into here: R-40.
- A first series was worthless: the worlds came from a dedicated server, without commands, so every teleport was refused and the tool still said "clean". The captures gave it away. `allowCommands` was set in the copies.

## Not verified

- A mod whose generator tells no height, or too slowly: covered by unit tests of the choice, no such mod was run.

## Step B, measured before it was built (2026-12-27)

NeoForge 1.21.1 dev server, the mod's natural world, seed 42, no player. A temporary count in the surface spike, by the real chunk's biome: one cell per 4 x 4 blocks, its real top block against the one the preview's ground gives on the same heights.

- `/farfield spike surface <biome>` finds no biome in this world: the game's search answers none for this generator. The first series, 24 biomes, measured nothing. The places were then found by the preview's own heights and the biome at them (temporary code).
- A first grid of 49 places held little land, all of it right but the icebergs, and suggested that B only touches the sea floor. More land biomes corrected that.
- 4 x 4 chunks in each of 32 land biomes, and 6 places at sea:

| Cells | Count | Wrong, rules alone (step A) | Wrong, rules with the real estimate | Wrong, the generator's step with the real estimate |
|---|---|---|---|---|
| Land, the icebergs left out | 6,038 | 216 | not totalled | 6 |
| Sea floor | 3,540 | 1,854 | not totalled | 25 |
| Under water above the sea | 85 | 55 | not totalled | 49 |

- Why: the game's rules skip the ground under a preliminary surface estimated from the noise, which this generator ignores. The bare stone left there is covered by the generator's own step on land and in shallow water, with other blocks than the rules', and stays stone deeper. The preview put the estimate at the bottom of the world, so its rules laid their block everywhere: sand for gravel in warm seas, gravel for stone in deep ones, and on land grass, mud or gravel for the stone of a flower forest, a mangrove swamp, a stony shore.
- So the plan's B.2, the generator's step without the estimate, would have changed nothing. ADR-200 has both.
- What stays wrong: the ground under water above the sea (dirt drawn as grass), which is the 88.3 % measured at 300, 100 of the sky world in step A and goes to R-18, not to B; and 65 iceberg cells the spike counts wrong, which the tiles raise themselves (ADR-054).
- Cost of the prototype: 1.3 ms a chunk (median), against 0.7 ms for the rules with the estimate alone.

## Step B built (2026-12-27)

The rule is ADR-200. Same server and world, new places kept, 8 x 8 chunks in each land biome; the ground now comes from `PreviewGround` as the tiles use it.

| Cells | Count | Right |
|---|---|---|
| Land, 182 iceberg cells left out | 17,842 | 99.9 % (11 wrong) |
| Sea floor | 16,057 | 97.0 % (484 wrong) |

- The sea floor stays 1 % under the target of 98. The generator's water stands one block above the sea level it answers: at 6 places (2,097 sea cells) all of them have water at y 63, where a sea level of 63 has its top block at 62. The rules choose gravel or dirt by the depth of the water, so a band of the slope is one block off, and most "water above the sea" of the first table is that same sea over a shore. The preview also draws that sea one block too low. It comes from step A and is not corrected here: R-44.
- Time, tile 0, 0, mostly islands: the ground takes 5.7 to 6.3 s of a tile of 8.4 to 10.2 s. A tile half at sea: 2.5 s of 3.9 s. Of a chunk's 5 to 8 ms on the islands, the estimate takes 14 us and the biomes 38 us; the rest is the generator's step. Step A's tile at the same place took 3.3 s, 0.7 s of it the ground (one run, not back to back).
- Coarse tiles from level 3, the rules alone: at 256 cell centers of a level-3 tile, 81.3 % have the level-0 tile's top (the biome's guess 71.1 %). One tile, at 0, 0.

### The review

A reviewer without the author's context found nine points. Fixed: the generator's step was given the real level's structures, which could generate real chunks from a preview thread; the stand-in chunk said plains for its biomes; blocks written through the region were kept for the whole tile; a failure held for the next world opened too; the region said it had chunks it cannot give; a comment. Written as limits in ADR-200: a tile with both grounds when the step fails in the middle of it, and the stand-in chunk's raised bottom. Left: a `LinkageError` in the rules' column path is not caught, as before this change; the surface spike has no fallback when the step fails.

A second reviewer read the fixes: on 26.2 the game's surface step reads the biomes of the 3 x 3 chunks around, which the stand-in world refuses, so the step would have failed in every world there. It is not tried on 26.2 any more, as on 26.3. Left: the region's structures share the level's structure check, whose maps are not made for several threads; no generator is known to ask it in its surface step.

No unit test covers this step: it needs the game's generator, and no level boots the game. The dev server's spike stands in for it.

The game's own overworld (NeoForge 1.21.1 dev server, seed 42, 64 tiles of every level around 0, 0), against the code before step B: of 1,065,024 samples no height differs; 8,543 tops and fillers of 2,097,152 differ, and 7,832 between two builds of the old code. 0.6 min against 0.7 min twice.

In a client (NeoForge 1.21.1, 854x480, `mod-check.py`, a copy of the natural world without its stored preview): three views, the code before step B, the code after, then the same views once the game had generated the terrain near them. The stone shore of a mangrove island and the shallows around the cherry island show with the new code as in the real terrain, and not before. Pixels under the horizon that differ from the last view, before and after:

| View | Before | After |
|---|---|---|
| Flower forest and cherry grove, -2600, 620 | 19.1 % | 8.3 % |
| Mangrove island, -640, 2560 | 20.8 % | 7.2 % |
| Warm sea, -2000, -3250 | 5.9 % | 2.8 % |

The last view holds the new code's preview where nothing was generated, so these shares favor the new code; the shore was judged by eye. A thin line shows on the sea around the player where the game's terrain meets the preview, before as after.

## Not verified for step B

- Another mod with its own generator: none was run.
- The sky and floating island worlds with the new ground.
- Levels 1 and 2 against the real terrain.

## Step B closed (2026-12-27)

Merged as #46: `4f42e42d` the extraction, `9125e803` the step, `3ce73778` the review's fixes, `13297e21` for 26.2. The user had the side by side captures and the added time a tile before the merge. The sea one block too low is R-44; step C, the vegetation, is the plan's next step.
