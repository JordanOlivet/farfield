# Nether Overworld: a reported crash, and grey gaps in its Nether

## The report

A player commented on CurseForge (2026-12-09): "this and another mod called nether overworld crash together", with no version, loader or log; the user asked for them and found the mod (https://www.curseforge.com/minecraft/mc-mods/nether-overworld, by Haider_x, 1.0.0, 2026-12-02, All Rights Reserved; NeoForge, Forge and Fabric for 1.20.1, 1.21.1, 1.21.11, 26.2 and 26.3). The player has not confirmed it is that mod yet.

## What the mod changes

From its data pack, its dependencies and what it does in game, on 1.21.1:

- Its data pack replaces `minecraft:the_nether`'s dimension: a dimension type of its own, `has_ceiling: false`, height 256 from 0, and noise settings of its own (an overworld-like router, height 224, default block netherrack, the vanilla Nether biome source).
- In the Nether, out of fluids, without a boss bar's fog, blindness or darkness, it sets the terrain fog at the end of the game's fog setup, from the far plane less a tenth to the far plane (115.2 to 128 blocks at a render distance of 8 in Farfield's log), where the game asks for its thick fog.
- Its dependencies: NeoForge 21.1.268 or later, Fabric Loader 0.20.1 and Fabric API 0.116.18 or later on Fabric 1.21.1.

With no ceiling, the noise preview, which skips a dimension with a ceiling, builds in this Nether for the first time.

## The crash: the mod's own, on 1.21.11

Found on 2026-12-11 by the series below: on 1.21.11, NeoForge and Fabric, the game crashes at the first frame in the Nether, `java.lang.ClassCastException: class org.joml.Vector4f cannot be cast to class net.minecraft.client.renderer.fog.FogData`. The crash report's top frame is the mod's own fog handler, called from the game's `FogRenderer.setupFog`; no frame of Farfield. On 1.21.11 the game's fog setup returns the fog's color, and the mod's handler takes that return value for the fog's data. Its 1.20.1 and 1.21.1 builds do not crash, nor its Fabric 26.2 and 26.3 builds (its NeoForge 26.x builds did not reach a world, below). The mod was not run alone on 1.21.11; the crash does not depend on Farfield's code (its own fog hook there writes the fog's data in the middle of the setup and never reads the return value). This is most likely the player's crash, if they play 1.21.11: a report for the mod's author.

### First looks, on 1.21.1 (2026-12-10)

- Dev server, NeoForge 1.21.1 (21.1.268 for the run only, the mod asks for it), a new world, the mod loaded: a pregeneration of 600 blocks in the Nether and in the overworld, 72 tiles each, about 0.4 s a Nether quarter against 0.2 in the overworld; no error, no exception, no mixin failure, a clean `stop`.
- Dev client, NeoForge 1.21.1, a new world (seed 12345), minimized: three views of the Nether at 180 blocks up, at 0, 0 and 600, 0; 130 to 139 sections drawn, 118 frames a second; no error, a clean `quit`.
- Not run: Fabric (its jar asks for Fabric Loader 0.20.1, the dev runs have 0.19.5), 1.20.1, 1.21.11 and 26.x, a world made before the mod (its Nether keeps a ceiling there), the player's other mods. The next step is the player's answer: loader, version, crash report.

## The grey gaps

The client run showed grey through the Basalt Deltas at 600, 0, between the game's terrain and the LODs (the run dir's thick fog distance was 512). The log said `Terrain fog left alone: the game's fog was 115.2 to 128.0 blocks, its far plane 128.0 blocks, thick fog asked`. The game asks for the Nether's thick fog and the mod sets a fog by the edge instead; ADR-181's rule read a mod's fog only where the game had not asked for thick fog, so this one was left alone, the LODs were drawn without it, and the game's terrain ended in the fog's color (the Basalt Deltas' grey) before them. At the default thick fog distance (vanilla) no LOD is drawn in a thick fog dimension, so the gaps need that setting.

The fix (ADR-193): that fog moves out as the dimension's thick fog does, to the thick fog distance; the user chose that distance against the normal fog distance. The reading of the fog moved to `TerrainFogKind` in `core` first (a commit with no behavior change, tests of each case as it stood), then the new case `THICK_OPENED`, with its own log line, since each outcome is logged once a session and the overworld's `moved out` comes first.

## Verified

- `TerrainFogKindTest`: 13 tests. The new case (`aThickFogAskedThatAModOpenedToTheEdgeMovesOutAsTheThickFog`) was run before the fix and failed (`OTHER` where `THICK_OPENED` was expected), then passed. Every test was then seen failing under a planted bug, one at a time in `TerrainFogKind`, the file restored after (a scratch script): the fluid check removed, the thick formula at 0.06, the edge bound strict, the edge share at 0.95, the effect check removed, a fog past the far plane read as a mod's thick air, a closer fog read as other, a thicker fog asked read as opened, the edge read as other, the opened fog read as other; each test failed under at least one.
- `projectCheck` green on both commits; `:common:1.21.11:compileJava` green on the extraction (the 1.21.11 branch takes the same edge test).
- Dev client, NeoForge 1.21.1, the mod, a new world (seed 12345), minimized, 2026-12-11: in the Nether at 600, 180, 0 looking west, thick fog 512: `Terrain fog moved out to the LOD thick fog distance, a mod's fog by the edge where the game asked for thick fog (ADR-193)`, 184 sections drawn, the Basalt Deltas whole, no grey gap; then `farfield fog thick vanilla` in the same run: `Terrain fog kept, the dimension's thick fog, and taken by the LODs`, 0 sections, the game's terrain fading into the mod's fog as without Farfield. No error in the log. After the review, the vanilla case got a line of its own (`kept at the vanilla thick fog distance ... (ADR-193)`), since the dimension's own line read as the Nether's thick fog in a triage; that text change was not run in game.

## The series on every version (2026-12-11)

Dev clients on the fix branch, minimized, 854x480, a new world (seed 12345), the mod's build for each loader and version, the same command file: spectator, the thick fog distance at 512, the Nether at 600, 180, 0 looking west, a state and a capture, then the thick fog distance at vanilla, a state and a capture. The mod asks for newer dependencies than some dev runs pin; each was raised for its run only and the version files restored after (`git status` clean): NeoForge 21.1.268 on 1.21.1 and 26.3.0.118 on 26.3, Fabric Loader 0.20.1 on every Fabric run, Fabric API 0.116.18 on 1.21.1 and 0.168.0 on 26.3. Its Forge 1.20.1 jar went in through a test-only Gradle init script (remapping), outside the repository.

| Loader, version | Sections at 512 / vanilla | Outcome lines | Result |
|---|---|---|---|
| NeoForge 1.21.1 | 185 / 0 | both of ADR-193's | no error |
| Fabric 1.21.1 | 185 / 0 | both of ADR-193's | no error |
| Forge 1.20.1 | 168 / 0 | both of ADR-193's | no error |
| Fabric 1.20.1 | 169 / 0 | both of ADR-193's | no error (the offline client's authentication line only) |
| NeoForge 1.21.11 | none | the overworld's | the mod's crash on entering the Nether |
| Fabric 1.21.11 | none | the overworld's | the same crash |
| Fabric 26.2 | 178 / 0 | the dimension's thick fog kept at vanilla (ADR-184's reading) | no error, no gap at 512 |
| Fabric 26.3 | 182 / 0 | the same | no error, no gap at 512 |
| NeoForge 26.2, 26.3 | none | none | NeoForge's loading warning screen (the mod's deprecated `logoFile` key) waits for a click before the title screen; the test harness has no screen input on 26.x, and the mod's jar (All Rights Reserved) was not changed |

On 26.2 and 26.3 at vanilla the Nether keeps its thick fog of 10 to 96 blocks: the mod's fog does not open it there, and Farfield leaves that fog alone at that setting.

## The rebase on main (2026-12-12)

Main moved on while the pull request waited: Fog's compatibility (#30, ADR-192), Exotic Worlds (#29), the Iris 1.12 fix (#33) and ADR-194. Three things changed on this branch.

- The edge rule is #30's `FogHandOff.isEdgeFog`: `TerrainFogKind` calls it, and its own copy of the rule is gone. Its last branch reads `end < farPlane`, which is the same test once the edge is ruled out.
- `TerrainFog.afterSetup` keeps #30's moved and scaled fog, and reads the kind for the rest. The two never fire together: #30 scales a mod's thick air, which needs no thick fog asked, and `THICK_OPENED` needs one. The outcome bits are now 32 for #30's scaled fog, 64 for the opened fog moved out and 128 for the opened fog kept. The moved out line gives the blocks it moved to, as #30's does.
- `R-24` was taken on main by Ecliptic Seasons (#32): this subject is `R-31`. Main's `R-29.5` already names this pull request for the retest before the tag.

ADR-194 came after the pull request. Without its case, the fix adds no call and no allocation: the kind is a few comparisons of the start, end and far plane the hand-off already read, and an enum constant. The `LOD renderer:` line before and after, which ADR-194 asks of the pull request, is measured below.

Checked after the rebase: `projectCheck` green on each of the six commits, `TerrainFogKindTest` 13 tests and 0 failures, and `:common:1.20.1`, `:common:1.21.11` and `:common:26.3` compile. The dev clients of the series above ran before the rebase and were not run again.

## The ADR-194 measurement (2026-12-12)

NeoForge 1.21.1 dev client, main (`1accd7e`) against the branch (`21d3777`), back to back in one session: a new world (seed 12345), the Nether at 600, 180, 0 looking down at 20 degrees, at the worst case (`window height 2019` read in each log, `fov:0.0`, a render distance of 32, `/farfield fog 33554432` and `/farfield fog thick 33554432`). Each row is the mean of the six `LOD renderer:` lines of the 60 seconds after the view settled.

| Run | Sections | Render thread, us per frame (range) | GPU, us per frame |
|---|---|---|---|
| main, without the mod | 1,335 | 613 (594 to 633) | 2,223 |
| branch, without the mod | 1,335 | 638 (614 to 661) | 2,244 |
| main, with Nether Overworld | 13,239 | 1,031 (985 to 1,210) | 4,278 |
| branch, with Nether Overworld | 13,239 | 933 (904 to 1,003) | 4,280 |

- Without the mod the branch reads 25 us more on the render thread and 21 us more on the GPU, 4 % and 1 %. The two ranges overlap, and the code the branch adds there is a few float comparisons. No run of the same jar twice (A/A) was made, so the noise floor of this view is not measured; the spread inside each run is 40 to 50 us.
- With the mod the GPU time is the same: the LODs draw the same 13,239 sections, now under the fog. main logs `Terrain fog left alone ... thick fog asked`, the branch logs the ADR-193 line, moved out to 2.013266E7 to 3.3554432E7 blocks.

## Not verified

- NeoForge 26.2 and 26.3 (the warning screen above); Fabric covers the same Farfield code on those versions.
- The mod alone on 1.21.11 (the crash is read from its report, not reproduced without Farfield).
- The player's own setup: they have not answered yet.
- An A/A run for the noise floor of the ADR-194 measurement.
- The rebased branch in a client: the series ran on the branch before the rebase.
