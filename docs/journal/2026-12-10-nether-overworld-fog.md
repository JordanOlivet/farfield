# Nether Overworld: a reported crash, and grey gaps in its Nether

## The report

A player commented on CurseForge (2026-12-09): "this and another mod called nether overworld crash together", with no version, loader or log; the user asked for them and found the mod (https://www.curseforge.com/minecraft/mc-mods/nether-overworld, by Haider_x, 1.0.0, 2026-12-02, All Rights Reserved; NeoForge, Forge and Fabric for 1.20.1, 1.21.1, 1.21.11, 26.2 and 26.3). The player has not confirmed it is that mod yet.

## What the mod changes

Read from its 1.21.1 jars (NeoForge and Fabric; the 26.3 classes are Java 25 and the JDK's `javap` at hand did not read them):

- Its data pack replaces `minecraft:the_nether`'s dimension: a dimension type of its own, `has_ceiling: false`, height 256 from 0, and noise settings of its own (an overworld-like router, height 224, default block netherrack, the vanilla Nether biome source).
- A client mixin injects at the tail of `FogRenderer.setupFog`: in the Nether, for the terrain fog, out of fluids, without a boss bar's fog, blindness or darkness, it sets the fog from `far - clamp(far / 10, 4, 64)` to `far`, cylindrical.
- A common mixin moves the fortresses; its dependencies: NeoForge 21.1.268 or later, Fabric Loader 0.20.1 and Fabric API 0.116.18 or later on Fabric 1.21.1.

With no ceiling, the noise preview, which skips a dimension with a ceiling, builds in this Nether for the first time.

## The crash: not reproduced

- Dev server, NeoForge 1.21.1 (21.1.268 for the run only, the mod asks for it), a new world, the mod loaded: a pregeneration of 600 blocks in the Nether and in the overworld, 72 tiles each, about 0.4 s a Nether quarter against 0.2 in the overworld; no error, no exception, no mixin failure, a clean `stop`.
- Dev client, NeoForge 1.21.1, a new world (seed 12345), minimized: three views of the Nether at 180 blocks up, at 0, 0 and 600, 0; 130 to 139 sections drawn, 118 frames a second; no error, a clean `quit`.
- Not run: Fabric (its jar asks for Fabric Loader 0.20.1, the dev runs have 0.19.5), 1.20.1, 1.21.11 and 26.x, a world made before the mod (its Nether keeps a ceiling there), the player's other mods. The next step is the player's answer: loader, version, crash report.

## The grey gaps

The client run showed grey through the Basalt Deltas at 600, 0, between the game's terrain and the LODs (the run dir's thick fog distance was 512). The log said `Terrain fog left alone: the game's fog was 115.2 to 128.0 blocks, its far plane 128.0 blocks, thick fog asked`. The game asks for the Nether's thick fog and the mod sets a fog by the edge instead; ADR-181's rule read a mod's fog only where the game had not asked for thick fog, so this one was left alone, the LODs were drawn without it, and the game's terrain ended in the fog's color (the Basalt Deltas' grey) before them. At the default thick fog distance (vanilla) no LOD is drawn in a thick fog dimension, so the gaps need that setting.

The fix (ADR-193): that fog moves out as the dimension's thick fog does, to the thick fog distance; the user chose that distance against the normal fog distance. The reading of the fog moved to `TerrainFogKind` in `core` first (a commit with no behavior change, tests of each case as it stood), then the new case `THICK_OPENED`, with its own log line, since each outcome is logged once a session and the overworld's `moved out` comes first.

## Verified

- `TerrainFogKindTest`: 10 tests. The new case (`aThickFogAskedThatAModOpenedToTheEdgeMovesOutAsTheThickFog`) was run before the fix and failed (`OTHER` where `THICK_OPENED` was expected), then passed.
- `projectCheck` green on both commits; `:common:1.21.11:compileJava` green on the extraction (the 1.21.11 branch takes the same edge test).
- Dev client, NeoForge 1.21.1, the mod, a new world (seed 12345), minimized, 2026-12-11: in the Nether at 600, 180, 0 looking west, thick fog 512: `Terrain fog moved out to the LOD thick fog distance, a mod's fog by the edge where the game asked for thick fog (ADR-193)`, 184 sections drawn, the Basalt Deltas whole, no grey gap; then `farfield fog thick vanilla` in the same run: `Terrain fog kept, the dimension's thick fog, and taken by the LODs`, 0 sections, the game's terrain fading into the mod's fog as without Farfield. No error in the log.

## Not verified

- Forge and Fabric 1.20.1, Fabric 1.21.1 (the same code path, not run).
- 1.21.11 and later, where ADR-184 reads the thick fog from the dimension's attributes: expected to need nothing, the mod's build for them not run.
- The player's own setup.
