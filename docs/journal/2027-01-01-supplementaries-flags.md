# The flags of Supplementaries in the LODs (R-53)

Seen while testing the banners (journal 2027-01-01-banners): the flags of this mod stayed out of the LODs. The decision is ADR-206; this file holds its checks and its measure.

## In game

Scene `dev/rehearsal/scenarios/flags.cmd`, render distance 12: a flag toward each of the four sides, one on a mast, one under a stone block. At 150 blocks the mod draws its flags, past its own 128; at 215 blocks they are LODs. The same place, side and color in every capture, and no error line names Farfield:

- NeoForge 1.21.1 (Supplementaries 4.1.10), at 70, 118 and 150 blocks: the first check.
- Fabric 1.21.1 (Supplementaries 3.9.8, since the current Moonlight asks for a newer Fabric loader than the dev client's), Fabric and NeoForge 26.1.2 (4.2.0), Forge 1.20.1 (3.1.45).
- Fabric 1.20.1 as players have it, the jar of `output/` on a production client (3.1.45): the draw distance goes through the method's name of that loader, which a dev client does not use.

At the edge of the game's terrain (NeoForge 1.21.1, render distance 6, flags across the border of a chunk): before the hand-off followed the cloth's block, a flag of the LODs was cut to a stub at that border and a flag of the game had a piece of LOD over its end. Both are whole after. Banners whose cloth rises into an empty chunk section showed no fault before nor after.

Two screens of other mods stop a scripted start: NeoForge 26.1.2's load warnings about Supplementaries, and that mod's own welcome screen on its first start.

With Sodium 0.8.13, Iris 1.8.14-beta.1 and Complementary Reimagined r5.9.3 (NeoForge 1.21.1, Supplementaries 4.1.10): the flags show at both distances, with the pack's light.

Not run: another shader pack, the flags with a wind given by another mod.

## Frame time

Fabric 1.21.1 dev client, as for the banners: a window of 3840x2019, field of view 70, render distance 32, fog at 33,554,432 blocks, 4 pixels per voxel. `main` at `23dc292f` against the code of this subject, runs alternated in one session, the `LOD renderer:` lines of 10 s. Mean of the runs, lowest and highest run in brackets. Without the mod the world is the banners' (512 wall banners); with it, 512 flags on one wall:

| View | Side | Render thread, LODs (us) | GPU, LODs (us) | Frame (ms) |
|---|---|---|---|---|
| Without the mod, no banner in view (5 runs a side) | before | 1,321 [1,275-1,385] | 5,808 [5,467-6,092] | 6.80 [6.30-7.25] |
| | after | 1,366 [1,269-1,530] | 5,718 [5,491-6,105] | 6.74 [6.40-7.27] |
| Without the mod, 512 banners at 620 blocks, LODs (5 runs a side) | before | 1,452 [1,402-1,497] | 6,332 [5,969-6,696] | 7.25 [6.83-7.66] |
| | after | 1,465 [1,422-1,564] | 6,320 [5,924-7,034] | 7.24 [6.78-8.07] |
| With the mod, 512 flags at 160 blocks, drawn by the mod after, not before (3 runs a side) | before | 1,297 [1,273-1,310] | 5,536 [5,500-5,590] | 6.39 [6.29-6.54] |
| | after | 1,287 [1,275-1,299] | 5,515 [5,481-5,535] | 6.36 [6.35-6.37] |
| With the mod, 512 flags at 620 blocks, LODs after, not drawn before (3 runs a side) | before | 1,385 [1,330-1,473] | 5,977 [5,969-5,991] | 6.97 [6.88-7.08] |
| | after | 1,347 [1,339-1,358] | 5,977 [5,947-5,996] | 6.89 [6.85-6.91] |

No cost shows, with the mod or without. From the third round without the mod, runs of both sides were about 10 % slower on the GPU, then one came back to the first rounds' times: two more pairs were run for that, and all are in the means. The cause was not found. The GPU sets the frame rate in these views, so a machine held by its processor may pay more for flags the mod now draws past 128 blocks.
