# 2026-12-06: black chunks at the vanilla edge with Sodium 0.6

Branch `fix/sodium-section-grow`. The user, in their Fabric pack `Medieval MC [FABRIC] MMC3` (1.21.1, Sodium 0.6.13, render distance 4, no shader pack, Farfield 1.3.0): in creative near the spawn, some chunks are black at the border between vanilla and the LODs or the preview. Ten captures, four with level colors, performance logs on.

## Plan

Validated by the user: "N'est ce pas possible de carrément récupérer la règle directement depuis sodium ? [...] si c'est pas possible alors dans ce cas applique ta proposition".

**Goal**: the hand-off uses the grow of the Sodium the game loaded, whatever its version.

**Approach**: read the grow from Sodium's `OcclusionCuller` bytecode at the renderer's start (ADR-189), with the newest versions' grow and a warning when it cannot be read.

**Test level**: unit (`core`, the check on the read constants), the reader run outside the game on the real jars' classes, then the user's test in the pack.

**Risks**: a Sodium whose test no longer calls the helper (the fallback and its warning cover it); ASM older than the class file (caught, same fallback).

## Found

- The black patches are LOD level-0 geometry (red with `debug levels`), and the hole detector logged 0 holes throughout: not missing data.
- Sodium 0.6.13's `OcclusionCuller.isWithinRenderDistance`, read with `javap`: `nearestToZero(o, o + 16)`, no grow. Farfield logged `sections grown by 1 block`: its rule gave 1 to every `net.caffeinemc` Sodium, read on 0.8.13 only.
- Computed from each capture's F3 position: the sections inside the 1-block band between the two rules, in front of the camera, are chunks (33, 10) and (32, 11). The captures with both in the band show two black patches, those with one show one on the matching side, the three with none show none: 9 of 9.
- Read in the jars: Embeddium 0.3.31 and Sodium 0.6.13 (Fabric and NeoForge 1.21.1, Fabric 1.21.6) add 16, Sodium 0.8.4 (1.21.11), 0.8.13 (both loaders) and 0.9.2 (26.1.2) add 17 and subtract 1. Sodium 0.9.2 has no `isWithinRenderDistance` any more: the test is inline in `visitNode`, so it cannot be called; the helper is still there.

## Done

- `SodiumSectionGrow` (`core`): the grow from the read constants, empty when there is none, they disagree, one was not read, or it is not 16 plus less than a section.
- `SodiumDistanceRule` (`common`): reads `OcclusionCuller.class` (the `net.caffeinemc` then the `me.jellysquid` package) from the class loader, walks every call to `nearestToZero(II)I` and takes the constant before the `IADD` of its second argument. Warns and falls back to 1 when the class is missing, ASM refuses it or the constants do not read.
- `LodRenderer` takes its `sodiumGrow` from it; the comments of `handoff.glsl` and `LodRenderer.nearest` no longer state a grow by version.

## Verified

- `SodiumSectionGrowTest`, 6 tests: seen failing (2 of 6) with the grow planted at 1, the old assumption, then passing.
- The reader with a stub logger, outside the game, on the extracted jars: Embeddium 0.3.31 gives 0, Sodium 0.6.13 (three jars) 0, 0.8.4 and 0.8.13 (two jars) 1, 0.9.2 gives 1 with ASM 9.8, 9.9.1, 9.10.1 and 9.11, and the fallback with ASM 9.7.1 (`Unsupported class file major version 69`, caught); no Sodium gives the fallback.
- `projectCheck` clean; `gradlew build` (below).

## Not verified

- The log line in a running client, and the user's view at the same spot (474 130 123, looking south-east, render distance 4).
- Sodium 0.7: no jar read.
