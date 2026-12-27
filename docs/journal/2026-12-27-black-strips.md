# Black strips along the preview's coasts (R-40)

Seen on 2026-12-27 while checking R-39 in a client, in the game's own overworld with the code before R-39. The user chose to take it before R-39's step B.

## Cause

Two gaps through which the view reached the sea floor without crossing the water's surface. The floor's faces carry the light of the water at their depth, near 0, so they showed black.

- **The strips.** On a coarse level, a voxel can hold both the ground's top and the sea's surface. `PreviewVoxels` drew it as ground, filled only partly, so it stood lower than the water beside it. `BinaryGreedyMesher` hides a fluid's side against a voxel filled partly, because the real mip rule never leaves one lower than its water (its fill is the highest column's). Behind an island, seen from above, that side was the one facing the camera. The same rule drew far seas as land: from level 5 on, any floor above y 32 won over the water.
- **The dotted line on the sea.** A quad carries its fill in eighths of a voxel, rounded up (ADR-028). At level 4 a sea at 63 fills 15/16, drawn at 64: a block above level 3 beside it. `debug levels` showed the line exactly on the border of levels 3 and 4.

## Done

- `PreviewSea.coversGround`: such a voxel shows the water, as the real mip rule's view from above. A column's lowest voxel keeps its ground, or its sea would have no floor.
- `lod_geometry.glsl`: a coarse translucent top within the rounding above the sea level comes down to it (`u_seaLevel`).
- `lod.frag`: from level 4 on, the block of coast this leaves above the water takes the sky's light. Without it a capture showed new black dashes at the foot of the far coasts: the voxel's one light is the one of the water in front of it.
- Two extractions first, for the ratchet: `PreviewSea` and `LodShader`.

## Tests

`PreviewSeaTest`, unit level. Seen failing before the fix: the water shown from above at levels 2, 3 and 4 (3 of 4 cases; level 1 cannot hold the case and was dropped), and the ground kept in the world's lowest voxel. The agreement of a neighbor's layer with the whole section passed from the start and was not seen failing. No test level reaches the shaders: the captures stand in for it.

## In a client

NeoForge 1.21.1, test world, 854x480, `mod-check.py`, from 208, 230, 2700 and 6000, 230, 0. Black pixels (no channel at 24 or above, dark leaves left out) in the band of the horizon (rows 135 to 214), before and with the final code:

| View | Before | After |
|---|---|---|
| East | 526 | 48 |
| South | 150 | 2 |
| North | 61 | 51 |
| Far south | 168 | 27 |

A first count took every pixel darker than 40, leaves included, and moved by 500 between two runs with the trees loaded or not: useless. The strips and the dotted line are gone from the four views, and the far seas are water again.

## Against the real terrain

The user asked whether the land that turned into sea was real. 512 x 512 blocks were generated in the east view (896 to 1407, 2432 to 2943, 1,024 chunks, `forceload` in the client), then the same view shot again: the real LODs look like the new preview, not like the old one. The stored preview heights were then compared with the ground of the generated chunks, trees and plants left out. A place is land where half or more of its columns stand at the sea level or above; errors are given as sea drawn as land, then land drawn as sea:

| Voxel | Places | Before | Now | Ground one block under the surface kept as land |
|---|---|---|---|---|
| 4 blocks | 16,384 | 1,339 and 10 | 474 and 257 | 960 and 67 |
| 8 blocks | 4,096 | 916 and 0 | 191 and 27 | 356 and 5 |
| 16 blocks | 1,024 | 530 and 0 | 81 and 1 | 124 and 0 |

Now has the fewest errors at each size. The land it loses is flat ground at the water's edge, mangrove swamp for a part: the preview's height is one block under the real ground in 1,672 of 5,951 samples near the sea, equal in 2,554. The old rule hid that by drawing everything as land.

## Cost

- A section's build, `PreviewBenchmark.wholeSection`, before and after: 105.9 and 108.4 us (level 2), 88.2 and 91.7 us (level 4), 213.3 and 217.5 us (level 2, snowy), 610.5 and 597.6 us (level 4, snowy), all within the error.
- The frame at the worst case (3840x2019, draw distance 33,554,432, render distance 32, fov 0.0 in `options.txt`, a fixed view over the sea), two runs a side, alternated, steady lines, taken before the review's fixes:

| | Before | After |
|---|---|---|
| GPU | 3.20 and 3.21 ms | 3.06 and 3.06 ms |
| of it translucent | 0.07 ms | 0.20 ms |
| Render thread | 0.44 and 0.44 ms | 0.80 and 0.80 ms |
| Frames in 10 s | 2,430 | 2,527 |

The render thread's 0.36 ms most likely comes from the far seas: once drawn as opaque ground, their sections now go through the translucent list, sorted and written on the CPU each frame (read in `LodRenderer`, not measured apart). At the default distance and 854x480 no difference shows (44 to 63 us in every run).

## Review

An agent without this session's context read the diff. Fixed: the lowest voxel of the world, the coast's light in a dimension without a sky, a test case that could not fail. Left as they are:

- Up to 1.21.1 a client knows no other sea level than 63: a modded dimension with another sea keeps its line there.
- A lake, ice or glass whose top rounds to 64 on a coarse level is drawn at 63: the stored fill cannot tell it from the sea.
- A wall that is not a coast, in the same block above the sea at level 4 and up, takes the sky's light too.
- The coast's light is not in the bridge of the Distant Horizons contract (`dh_bridge`): there the strip above the water can stay dark.
- An older defect, not reached in the overworld: a dug lake on a coarse level of a world whose sea is below 0 fills up to y 0.

## Not verified

- A shader pack, and the other loaders and versions in a client: the shaders and the voxels are the same source, only compiled there.
- Two dashes of about five pixels at the horizon, not looked for: one east, one far south.

## Closed

Merged on 2026-12-27 as #45 (`11c46744` the strips, `5b08ad57` the sea's height, `1b4d9dfa` after the review), the user having seen the captures and the comparison with the real terrain. Two subjects found go to the roadmap: R-42, the render thread's time, and R-43, the flat land drawn as sea.
