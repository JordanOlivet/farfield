# The preview in every dimension (R-18)

Status: accepted by the user on 2026-12-31.

Goal: the noise preview in the Nether, in the modded dimensions under a ceiling, and in worlds whose generator is not the game's noise, without slowing the Overworld. The scope was settled in `milestone-2.md`, G.4 and `mod-generators.md`, D.3.

Legend: `[ ]` todo · `[~]` in progress (the text says what remains) · `[x]` done and verified · `[-]` dropped (with the reason).

## What was found (2026-12-31)

Read from the code and from the game's and mods' data. Nothing was run yet.

- `PreviewDimension.refusal` refuses a generator that is not a `NoiseBasedChunkGenerator`, and any dimension type with a ceiling.
- `thick_fog_distance` is `vanilla` by default, and nothing is drawn beyond the game's terrain then: in the Nether the preview would not show by default.
- A server leaves out the level-0 sections under the surface (`SurfaceIndex`). Under a ceiling the surface is the roof, so most of the Nether's level-0 sections would be left out. Not reproduced.
- The vanilla Nether's terrain is interpolated from a density on a grid of 4 x 8 x 4 blocks. A tile that keeps this grid should give its caves back almost to the block.
- `getBaseHeight` and `getBaseColumn` are methods of every generator, so asking the generator (ADR-199) can reach those that are not noise, without the detached chunk G.4 had in mind.
- The masks hold one ground height per real chunk: under a ceiling, the hand-over to real chunks needs one that knows caves.
- Test cases in the user's pack: Amplified Nether, Deeper and Darker's Otherside (a ceiling, 128 blocks high), Eternal Starlight (a generator of its own). Besides it: Antarchy's Thoraxis and Cavaryn.

## Decisions

- [x] D.1 Decided 2026-12-31: the order is the Nether, then stacked layers and water above the sea, then the generators that are not noise.
- [x] D.2 Decided 2026-12-31: the half of R-22 that splits `NoisePreview` goes first (E.1).
- [x] D.3 Decided 2026-12-31: `thick_fog_distance` stays `vanilla` by default, and no preview is built for a player for whom nothing would be drawn.
- [x] D.4 Decided 2026-12-31: under a ceiling the preview may reach as far as in the Overworld, 4,096 blocks by default. A lower limit was proposed and refused.
- [x] D.5 Decided 2026-12-31: under a ceiling a server sends the sections that touch a cave and leaves out those that are solid throughout. A modified client could read the ores near the caves; accepted.
- [x] D.6 Decided 2026-12-31, on E.0's figures: under a ceiling a tile holds the real caves up to 8,192 blocks (tile levels 0 to 3), then only a floor and a roof. Caves everywhere was refused: a far tile of Cavaryn takes about 70 s, and one voxel is as high as the whole Nether by then.
- [x] D.7 Decided 2026-12-31: D.3 holds in the Nether, whose thick fog stays the game's: its LODs show once the player raises the distance. A default of 4,096 blocks there was refused.

## Steps

- [x] E.0 A throwaway prototype (branch `r18-cave-spike`, never merged): the time, size and faithfulness of a tile that keeps the density grid, near and far, and the faces it gives. Done 2026-12-31, the user has seen the numbers (D.6, D.7). To build in E.2: equal parts of the density computed once, and a value past what the tile keeps not computed further (Amplified Nether 6.0 to 1.9 s a tile, no sample changed). The measures are in the journal, which comes with E.1.
- [x] E.1 Extractions, no behavior change: `NoisePreview`, and the parts of `PreviewTile` and `PreviewVoxels` that R-18 touches. Done 2027-01-01: `NoisePreview` and `PreviewVoxels` are under the threshold, `PreviewTile` goes from 1,690 to 1,115 lines.
- [~] E.2 The Nether: the 3D tile, its ground, its sections, the hand-over to real chunks, the streaming with a message that a tile is gone, and D.5 (ADR-204). Merged (#54, #55) and played by the user in the dev client on 2027-01-02; their test in the real install remains.
- [ ] E.3 The caves' features: huge fungi, glowstone, lava.
- [ ] E.4 The height tiles: stacked layers and water above the sea.
- [ ] E.5 The generators that are not noise: a flat world, Eternal Starlight.

One pull request each from E.1 on, two for E.2: its extractions first.

## Risks

- The 3D tile may be too heavy or not faithful enough: E.0 tells before the format is fixed. The way out is a tile that stores blocks.
- A cave has a floor, a ceiling and walls, so more faces than a surface: measured at the worst case, and the distance of D.4 makes it matter more.
- The new format builds every tile once again, and a 1.4.0 client gets no LODs from a 1.5.0 server.
