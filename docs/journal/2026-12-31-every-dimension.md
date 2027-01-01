# The preview in every dimension (R-18)

The plan is `docs/plans/every-dimension.md`.

## E.0, the prototype (2026-12-31)

A temporary command on the branch `r18-cave-spike` (never merged) read the final density on the corners of the noise's cells, one 512-block tile at a time and coarser, then rebuilt the blocks between them. NeoForge 1.21.1 dev server, new worlds, seed 20261231, around 1000, 1000, one thread, one run each. The rebuilt blocks were compared with the generator's own columns (1,024 a tile) and, at level 0, with 4 x 4 real chunks, carved and decorated.

Time of a tile's densities, and blocks that differ:

| Dimension | Time, level 0 | Wrong, level 0 | More than 2 blocks off, level 0 | Wrong, level 3 | Wrong, level 5 | Wrong, level 8 |
|---|---|---|---|---|---|---|
| The Nether | 0.24 s | 0.005 % | 0.000 % | 7.8 % | 21.0 % | 33.5 % |
| The Nether under Amplified Nether | 4.8 s | 1.2 % | 0.24 % | 9.6 % | 19.2 % | 32.4 % |
| Deeper and Darker's Otherside | 0.19 s | 0.35 % | 0.11 % | 7.8 % | 18.0 % | 19.8 % |
| Antarchy's Thoraxis | 2.7 s | 0.06 % | 0.01 % | 4.5 % | 10.8 % | 19.9 % |
| Antarchy's Cavaryn | 0.44 s | 2.8 % | 0.65 % | 10.8 % | 15.9 % | 18.1 % |

- Against real chunks at level 0, 0.3 to 1.4 % of the blocks differ in the Nether, Amplified Nether and Thoraxis, 3.2 % in Cavaryn, 4.6 % in the Otherside. Real chunks also have carvers and features, which the grid leaves out.
- Stored in 15 steps, a value at most 7 either side of the surface, a level-0 tile takes 62 KB in the Nether and 101 to 191 KB in the four others, for 0.8 to 3.3 % of wrong blocks (0.1 to 0.8 % more than 2 blocks off). With solid or free alone it takes 19 to 49 KB, for 2.7 to 4.9 %. From level 3 the two forms are within about 2 points of each other. An Overworld level-0 tile takes about 40 to 50 KB with its features. These sizes leave out the ground, the biomes and the features.
- Quads a section column, one material only, so a lower bound: the Nether 1,600 to 1,770 at draw levels 0 to 4, against 390 to 700 for the Overworld's surface at the same place; Amplified Nether 3,400 to 5,700; Thoraxis 2,700 to 5,200; the Otherside 1,650 to 2,260; Cavaryn 2,280 to 3,270.
- Cavaryn's far tile (level 8) took 70.7 s, 157 us a value against 1 us near. The cause was not looked for.
- From draw level 7 (128-block voxels) the Nether is one voxel high. At draw level 10, read at the voxel's center, nothing is left in any of these dimensions.

Not measured: the frame rate, the ground and the features in a cave, another version or loader. Each time comes from a single run, right after the server's start.

## E.0, making it faster (2026-12-31)

The user found these times too slow. The same prototype, dimensions and place, each shortcut timed on its third pass in the same run, against the plain read of the same tile. Time of a tile's densities at level 0:

| Dimension | Plain | Shared subtrees | Shared subtrees and bounds |
|---|---|---|---|
| Amplified Nether | 6.0 s | 2.1 s | 1.9 s |
| Thoraxis | 2.6 s | 2.4 s | 2.5 s |
| Cavaryn | 0.49 s | 0.38 s | 0.38 s |
| The Nether | 0.21 s | 0.20 s | 0.21 s |
| The Otherside | 0.19 s | 0.18 s | 0.18 s |

- **Shared subtrees**: Amplified Nether's tree evaluates 799 nodes, 627 of them repeats; read as 180 distinct nodes, each keeps its last value (by column where y does not count). **Bounds**: a tile clamps its values, so a `min` already under the lowest value kept skips its other side. Neither changed the side of a single sample in the five dimensions. Together they are the ones to build.
- Another run of Amplified Nether gave 6.1 s and 1.8 s. The first series, on a busier or colder server, had given 4.8 s plain.
- **Tried and ruled out near the player**: reading every second sample and the others only near a wall. It reads 63 to 70 % of the samples at level 0 and saves 12 to 28 % of the time on top of the two above, but puts 1.7 % of Amplified Nether's samples on the other side, and doubles its wrong blocks (2.1 to 4.1 %).
- **Tried and ruled out**: leaving out the narrow caves. In Amplified Nether, 5 to 7 % less time and 0 to 3 % fewer quads.
- **Half the layers** (16 blocks apart) from level 3: about half the time and half the size, but at level 3 the Nether goes from 7.9 to 12.4 % of wrong blocks. At level 5 it changes the wrong blocks by less than a point. Solid or free alone is the better way to a small tile at level 3 (40 KB and 9.8 % in the Nether).
- What is left is the noise itself: 75 to 92 % of the stacks end in `ImprovedNoise.noise` in the Nether, Amplified Nether and Thoraxis. Reading it a column at a time, sharing what the layers have in common, was not tried.
- Cavaryn far away: 160 us a sample over 64 columns of a level-8 tile. The stacks are in the mod's own cave builder: it lays out its caves area by area and keeps them, and samples 1,024 blocks apart fall in a new area each time. Nothing on our side of the call shortens that; not reading its caves that far does.
- Nothing here lowers the number of faces.

The prototype reads 1.21.1's tree by the types of its nodes. The other versions, 26.3 above all, whose functions are compiled (ADR-171), were not looked at.

## E.1, the extractions (2026-12-31)

**Goal**: room for the 3D tile. `NoisePreview` (1,413 lines), `PreviewVoxels` (1,656) and `PreviewTile` (1,690) are split by role, with no behavior change. **Approach**: one role a class, one class a commit, members moved as they are. **Tests**: none new, the preview's unit tests cover the engine half; the server half has no test level, so the same tiles are built on a dev server before and after. **Risks**: a wrong owner put before a moved field, a hot path that allocates more, an import only 26.3 needs.

What moved:

- `NoisePreview` keeps which quarter is built, when and on which thread (486 lines, out of the ratchet). `TileBuilder` builds the quarter, `TileCells` lays its blocks, `PreviewFill` times the fill of a view, `PreviewSpikes` holds the operator's measures.
- `PreviewVoxels` keeps the build of a section (583 lines, out of the ratchet). `SectionStamp` writes or counts blocks in a section, `StandingBlocks` stamps trees, features and buildings with it, `PreviewLight` lights it, `PreviewColumns` reads the columns.
- `PreviewTile` keeps the data (1,115 lines, still in the ratchet). `PreviewTileCodec` holds the bytes, `PreviewTileExpansion` the cut of a coarse tile, `PreviewTileQuarters` the copy of a quarter. The format stays 23.

Found on the way:

- The script that put the owner before the moved fields also rewrote words inside three exception messages. The line comparison stripped the owners, so it hid the defect; it now compares the text of the messages as it is.
- The review found the same defect in one comment, two comments that pointed to the wrong class, and members left wider than needed.
- Two dev servers of the same code do not store the same bytes: the features of two level-0 tiles differ by a few runs, so files cannot be compared by hash.

Verified:

- Every commit: `projectCheck`. The four of the server half and the last of the engine half: the six versions compile. The engine's steps in between were not compiled on the six versions.
- NeoForge 1.21.1 dev server, new world, seed 20261231, the same seven tiles (Overworld levels 0, 0, 1, 3 and 8, the End levels 0 and 4), two runs of each code, compared by block name. Ground and biomes are the same in the four runs. Features differ on two tiles, from one run to the next of the same code too. The canopies of the level-1 tile differ in one of the four runs, in their blocks only.
- The 28 stored tiles, turned into sections at draw levels 0 to 6 by the old code and by the new one: the same voxels, light and fill.
- Speed (2027-01-01), `PreviewBenchmark` `wholeSection` and `sixLayers`, draw levels 0, 2 and 4, bare and frozen ground, the two codes in turn, four runs each, order swapped each round. Memory allocated an operation: the same in 11 cases of 12, 96 bytes less in the last. Time, median of the runs: from 7.4 % less to 11.3 % more, for a spread of 5 to 60 % between runs of one code. The three cases slower by more than 8 % were run again alone, eight runs each: a whole bare section at level 4 523 to 493 us, six frozen layers at level 2 96.0 to 95.2 us, six frozen layers at level 4 94.3 to 99.8 us. The last one was slower in both series (11 % then 6 %), so a few microseconds there may be real; the whole frozen section at the same level is not slower (102 to 95 us). A first series, run while two reviews worked on the machine, was thrown away.
- Two review agents without the author's context, one a half: no change of behavior found.

Not verified: a client's image, the frame, the other loaders in game. The server's tiles were not benchmarked: their times come from the two dev server runs of each code, 1.66 to 1.94 s an Overworld tile before and 1.68 to 1.91 s after.

## E.2, the plan (2027-01-01, validated by the user)

**Goal**: under a ceiling the preview shows the caves, from the edge of the real chunks to the distance it has in the Overworld (D.4).

**Decisions**: the density is stored in 15 steps, a value at most 7 either side of the surface. The extractions are a pull request of their own, merged before the other. Beyond 8,192 blocks (D.6) a dimension has two fixed heights, its floor and its roof, measured once; where a voxel is taller than the dimension only a full slab is left.

**Approach**, the first pull request: the masks leave `PreviewLayer`, the sections under the surface leave `StreamServer`, the tile requests leave `StreamClient`. The second one:

1. `core`, the tile: the density, the floor and ceiling blocks, the biomes by height. It has a format of its own, so the height tiles of the other dimensions are not built again.
2. `core`, the sections: the blocks at every draw level, and the light of the lava sea.
3. The server's build: the fast density reading, the surface rules on each floor and each ceiling, real caves for tile levels 0 to 3, then floor and roof.
4. The client and single player: the hand-over to real chunks, D.3, the refusal lifted. The captures and the frame rate are shown to the user before going on.
5. The streaming: D.5, a message that a tile is gone, a new protocol version. Then the six versions.

Huge fungi, glowstone and lava falls are E.3's.

**Tests**: unit tests for the tile, the sections, D.5, the messages and a tile's removal. In place of the integration level, a dev server: the fast reading against the plain one, then tiles against real chunks. In place of the end-to-end level, a client at the worst case, in the Nether and in the Overworld before and after.

**Risks**: the frame rate with caves, not known yet; 26.3's density reading, not measured; the size of the ground and the biomes in a tile.

## E.2, the extractions (2027-01-01)

No behavior change, one role a commit, members moved as they are.

- `PreviewLayer` (1,533 to 775 lines) keeps the preview's selection and its sections. `MaskReader` reads from the stored sections which chunks of a tile are real, `PreviewMasks` holds the mask in use and the one that waits.
- `StreamServer` (953 to 810 lines): `HiddenSections` says which sections the server keeps to itself (ADR-013).
- `StreamClient` (1,025 to 879 lines): `PreviewTileFetches` asks for the tiles and stores those received. R-22 stays open: the class is still above the threshold.
- `PreviewTile` (1,115 to 1,038 lines): the corners of floating ground (ADR-180) join `FloatingGround`, to leave room for the cave tile's field.

Verified: each commit passes `projectCheck` and compiles on the six versions. A script compared every line of the old classes with the new ones, comments and messages included: what differs is the names of the collaborators and of one moved method, the visibilities, the values passed as arguments (session, radius, level), the session's guards now before the call, the tile scan's condition cut in two, a counter read and reset in one call, and comments. Two review agents without the author's context, one a half, found no change of behavior. They name two differences of order on a world switch, without effect: the chunks read from level 0 are dropped before the pending masks instead of after, and the current world is held in two fields set one after the other.

Run for real (2027-01-01), Fabric 1.21.1, a client joined to a dev server, the sea flight of `band-sea-server.cmd` twice on `main` and twice with the extractions, in turn: no error on either side, no hole left open, 6,687 to 6,737 sections and 98 tiles held by the client in the four runs.

The frame, Fabric 1.21.1, 3840x2019, a render distance of 32, the maximum draw distance, a flight over the Overworld, two runs each in turn, medians of the last 80 s: 3,316 and 3,326 us on the GPU before, 3,301 and 3,306 after; 798 and 799 us on the render thread before, 832 and 784 after. No difference beyond the one between two runs.

Seen on the way, on `main` as with the extractions: black squares in the sea of that flight, where the water is missing and its dark floor shows. The same captures have them in the four runs, with the same number of near-black pixels within 5 % (about 5,100 in the worst one). The cause was not looked for.
