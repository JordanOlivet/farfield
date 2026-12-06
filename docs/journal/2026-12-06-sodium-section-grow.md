# 2026-12-06: black chunks at the vanilla edge with Sodium 0.6

Branch `fix/sodium-section-grow`. The user, in their Fabric pack `Medieval MC [FABRIC] MMC3` (1.21.1, Sodium 0.6.13, render distance 4, no shader pack, Farfield 1.3.0): in creative near the spawn, some chunks are black at the border between vanilla and the LODs or the preview. Ten captures, four with level colors, performance logs on.

## Plan

Validated by the user, who first asked whether the rule could be taken from Sodium itself, whatever its version, and otherwise to apply a table of grows by version.

**Goal**: the hand-off uses the grow of the Sodium the game loaded, whatever its version.

**Approach**: read the grow from Sodium's `OcclusionCuller` bytecode at the renderer's start (ADR-189), with the newest versions' grow and a warning when it cannot be read.

**Test level**: unit (`core`, the check on the read constants), the reader run outside the game on the real jars' classes, then the user's test in the pack.

**Risks**: a Sodium whose test no longer calls the helper (the fallback and its warning cover it); ASM older than the class file (caught, same fallback).

## Found

- The black patches are LOD level-0 geometry (red with `debug levels`), and the hole detector logged 0 holes throughout: not missing data.
- Sodium 0.6.13's `OcclusionCuller.isWithinRenderDistance`, read with `javap`: `nearestToZero(o, o + 16)`, no grow. Farfield logged `sections grown by 1 block`: its rule gave 1 to every `net.caffeinemc` Sodium, read on 0.8.13 only.
- Computed from each capture's F3 position: the sections inside the 1-block band between the two rules, in front of the camera, are chunks (33, 10) and (32, 11). The captures with both in the band show two black patches, those with one show one on the matching side, the three with none show none: 9 of 9.
- Read in the jars: Embeddium 0.3.31, Sodium 0.5.13, Embeddium 1.0.15 (downloaded from Modrinth) and Sodium 0.6.13 (Fabric and NeoForge 1.21.1, Fabric 1.21.6) add 16, Sodium 0.8.4 (1.21.11), 0.8.13 (both loaders) and 0.9.2 (26.1.2) add 17 and subtract 1. Sodium 0.9.2 has no `isWithinRenderDistance` any more: the test is inline in `visitNode`, so it cannot be called; the helper is still there.

## Done

- `SodiumSectionGrow` (`core`, ASM as a compile-only dependency): walks every call to `nearestToZero(II)I` in the class and takes the constant just before the `IADD` of its second argument, then the grow from those constants, empty when there is none, they disagree, one was not read, or it is not 16 plus less than a section.
- `SodiumDistanceRule` (`common`): loads `OcclusionCuller.class` (the `net.caffeinemc`, then the `org.embeddedt.embeddium.impl`, then the `me.jellysquid` package) from the class loader. Warns and falls back to 1 when the class is missing, ASM refuses it or is absent, or the constants do not read.
- `LodRenderer` takes its `sodiumGrow` from it; the comments of `handoff.glsl` and `LodRenderer.nearest` no longer state a grow by version.

## Verified

- `SodiumSectionGrowTest`, 9 tests, on classes built with ASM: each seen failing on a planted bug, in three runs (the BIPUSH case, the helper's name check and the unread default: 5 failed; the LDC case and a `<=` bound: 2 failed; no length check and no agreement check: 2 failed), then passing. A test with a label between the constant and the add could not fail (an unused label is not written in the class), so the label skip it covered was removed: a label there reads as unread and falls back.
- The reader with a stub logger, outside the game, on the extracted jars: Embeddium 0.3.31, Sodium 0.5.13 and Embeddium 1.0.15 give 0, Sodium 0.6.13 (three jars) 0, Sodium 0.7.0 and 0.7.3 (Fabric 1.21.8 and 1.21.10, from Modrinth, for completeness: Farfield does not support those Minecraft versions) 1, 0.8.4 and 0.8.13 (two jars) 1, 0.9.2 gives 1 with ASM 9.8, 9.9.1, 9.10.1 and 9.11, and the fallback with ASM 9.7.1 (`Unsupported class file major version 69`, caught); no Sodium gives the fallback.
- `projectCheck` clean; `gradlew build` green, 12 jars; CI green on PR #21.
- The user, in the pack with this branch's Fabric 1.21.1 jar, at the reported spot: the black chunks are gone ("ça fix bien").

## Not verified

- The log line read by us in a running client: the user's test stands for it.
- Embeddium 1.0's distance filter replaced by another mod through its event: only its default is followed.
