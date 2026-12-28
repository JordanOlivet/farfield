# The memory a mod's generator fills (R-46)

Found while measuring R-44 (`2026-12-28-mod-sea.md`): with Archipelago World, at the maximum draw distance, the game ran out of Java memory within one to two minutes. The rule is ADR-202.

## Plan

Validated by the user on 2026-12-28, after the cause was proven and a throwaway prototype had run.

- Goal: the maximum draw distance with such a generator, without shortening the preview.
- Approach: the far tiles ask a copy of the generator, made as the game makes it when it opens a world, and let go often.
- Test level: unit for the rule that renews a copy; a dev server's heap and tiles for the rest.
- Risks: the mod's code runs once more in an open world; a copy that would not answer like the original.

## Cause

The draw distance alone is enough. A NeoForge 1.21.1 dev server without a player (seed 42, default heap of 8 GB), asked for `farfield pregen start 0 0 33554432`, was out of memory in under a minute. No client, no render distance is needed.

The mod keeps every cell of its layout it computes. A height touches about seven cells, and at the far levels each sample falls on new ones. With 31 tiles stored, of the 4,676 the task asks for, the heap held 34.5 million islands and 3.8 million archipelagos: 8.3 GB of live objects.

## Done

- `Renewed` (core): a value made at its first use, handed out a set number of times, then made again.
- `GeneratorCopies`: from level 3 up a tile asks a copy, for four quarters; the last one goes when no coarse quarter is left. Each copy is compared with the world's generator at 64 places.
- `AskedGenerator`: the generator, its biomes and its terrain, given to the tile's build in place of the dimension's fields.
- An extraction first, for the ratchet: `TileBiomes`, out of `NoisePreview`.

## Measured

The same server and task, one minute, a histogram of the live objects every 9 s:

| | Before | After |
|---|---|---|
| Live objects, highest reading | 8.3 GB, the heap full | 442 MB |
| Quarters built | about 124, then stuck | 791, 144 ms each |

The first copy took 9 ms. The prototype's took 3 to 8 ms, once 330 ms; it kept a copy for 12 quarters and read 1.2 GB at most.

The tiles, old code against new, compared by name (block and biome ids follow the order of the builds, so the files differ):

| Levels | Cells compared | Heights, tops, fillers, biomes or ice that differ |
|---|---|---|
| 3 to 11 | 884,736 | none |
| 12 to 15 | 262,144 near the center, 458,752 at the border | some: 0.1 % of the heights at level 12, about 3 % at level 15 |

The differences are not the copies': the old code differs from itself at the same levels (1.6 % of the heights at level 15 between two runs). The mod remembers biomes under a key that repeats every 8,388,608 blocks, so two far places can take each other's biome, in the order they are asked; the heights that differ would then be icebergs, which follow the biome (not checked one by one). The far tiles no longer share that memory with the world's own generation.

## In a client

NeoForge 1.21.1, `mod-check.py`, the case that froze: draw distance 33,554,432, render distance 32, 3840x2019, fov 0.0, default heap, a new preview. No error in 4 minutes. After the teleport the coarsest level was whole at 32.5 s and every tile to the border at 69.5 s. The live objects rose with the client's own meshes to 2.54 GB and stayed there for the last three readings. 304 MB of them are islands of the last copy, which the mod itself holds.

The frame, everything built: 21,843 sections drawn, 796 to 803 us on the render thread, 2.10 ms on the GPU. There is no figure before to compare with, since the game froze there; the change does not touch the frame.

## Tests

Unit level: `RenewedTest`, three tests, each seen failing by planting a bug (one use too many, a drop that keeps the uses left, the uses counted before the making). No test boots the game: the dev server's heap and tiles stand in for `GeneratorCopies`. Its refusal was run there with a wrong seed planted: `64 of 64 places have another height or biome`, one warning, and the tiles went on with the world's generator.

## Review

An agent without this session's context read the diff. Fixed: the first commit did not compile on 26.3; the class comment and the ADR said the last copy goes, when the mod holds its plan. Recorded as a limit in ADR-202: a setting changed by the mod's own command in an open world reaches the structures early. Left: the `spike coarse` command, a diagnostic, keeps its last copy until the next far tile is built.

## Not verified

- The mod's command that changes a setting while far tiles are built: read in its classes, not run.
- Another mod with its own generator.
- The other loaders and versions in a game: built only.
- A long flight at the maximum draw distance: one teleport only.

## Closed

Merged on 2026-12-28 as #48 (`2a0f39f0` the extraction, `3d73c478` the copies, `e952e4e5` the docs). The user accepted the limit of ADR-202 with the merge: after the mod's own command changes a setting in an open world, new chunks can get their structures from the new setting and their terrain from the old one, until the world is opened again.
