# 2026-12-08: the LODs beside Fog (IMB11)

Branch `fix/fog-mod-compat`. A player asked for compatibility with Fog by IMB11 (https://modrinth.com/mod/fog, All Rights Reserved, its source public): a mod that sets the game's terrain fog as shares of the render distance, from 10 % to 85 % of it at its defaults, closer in rain and underground, with colors of its own.

## Plan

Validated by the user, who chose the scope: the new rule only when Fog is installed, the other mods keep ADR-181's rule.

**Goal**: beside Fog the LODs stay visible and the fog is one fog over the game's terrain and the LODs, on every Minecraft version the two mods share.

**Approach**:

1. Take the distances of the fog hand-off out of `LodRenderer`, which may not grow, into a class of `core`, with no change of behavior.
2. On 1.20.1 and 1.21.1, in the hand-off that runs once the game's fog setup has returned: Fog's fog, which ends before the last tenth of the far plane, is put at the same shares of the LOD fog distance instead of being kept.
3. On 26.x, keep the hook in the middle of the game's fog setup and add one at its return, which acts only when Fog is installed and changed the fog after Farfield: the same rule.
4. A decision that amends ADR-181 and closes its "not done" for a mod that sets distances of its own on 1.21.11 and later, for this mod.

**Test level**: unit (`core`, the distances: clear weather, rain, underground, Fog turned off), then dev clients with Fog on each shared version, the LODs on and `render off`.

**Risks**: on 26.x Living Horizons and BCLib read or change the fog at the end of the game's setup, which is why the first hook stays where it is and the second does nothing without Fog. On 26.x Fog changes the render distance's fog only, not the ambience's: the look is judged in game.

## Found

- Fog's source, read on 2026-12-07. On 1.21.1 (its 1.9 to 1.11 line) it changes the fog's start and end inside the game's fog setup, before the game hands them to the shader: Farfield's hand-off, which runs after the setup's return (ADR-183), sees them. On 26.x (its 1.12 line) it writes the render distance's fog and the color at the return of the game's fog setup, with an order that puts it before the other mods' hooks there, so after Farfield's hook, which sits in the middle of that method.
- Dev clients, Fabric, minimized, 854x480, the test world at 48, 170, 32 and 48, 100, 32, render distance 8, Farfield 1.3.2 (2026-12-08), Fog toggled in the run with its own client command:
  - 1.21.1 with Fog 1.11.0: `Terrain fog kept, thicker than the game's own, and taken by the LODs: the game's fog was 12.8 to 108.8 blocks, its far plane 128.0 blocks`. The frame is fog from 109 blocks on: no LOD shows, with 325 sections drawn. Fog turned off: `moved out`, 115.2 to 128.0, the LODs to the horizon.
  - 26.3 with Fog 1.12.1: only `Terrain fog moved out ...: the game's fog was 0.0 to 1024.0 blocks`. The game's terrain fades into a pale band at about 85 % of the render distance, the LODs are crisp behind it, and the sky has Fog's color while the LODs' fog has the game's. 431 sections drawn with Fog on and off.
  - No mixin failure and no crash in either run.
- A player's setting does not cover it: with Fog's fog end raised into the last tenth, its rain factor brings it back under.
- The pale near terrain and dark band with Sodium on Fabric 26.3 (2026-12-11): an A/B on the same view showed it only with Iris installed, even with no shader pack, and Fog (main with Sodium alone, with Sodium and Iris, and this branch with Sodium and Fog, no Iris: normal). Read in the jars: Sodium copies the fog for its terrain shader at the return of the game's fog setup (Sodium 0.9.2), with the default order; Fog writes there with order 900; Farfield's second hook had the default order too. Between hooks of one order the mods' load order decides, and with Iris installed Sodium's copy ran before Farfield scaled the fog: the game's terrain kept Fog's 12.8 to 108.8 blocks while the LODs had the scaled fog. Iris's own hook there only reads the fog.

## Done

- `FogHandOff` in `core`: the moved fog's distances taken out of `LodRenderer` with no change of behavior (its own commit), then `scaledStart` and `scaledEnd`, a fog's shares of the far plane put on the LOD fog's end.
- `TerrainFog`: with Fog installed (`fog` loaded) and LODs drawn, a fog that ends before the last tenth of the far plane is scaled instead of kept (1.20.1, 1.21.1). On 26.x a second hook at the return of the game's fog setup, in the mixins of 26.1, 26.2 and 26.3, does the same once Fog has written its fog, and does nothing without Fog. One `Terrain fog scaled` line a session.
- The second hook has order 950: after Fog's, before the hooks of the default order. `common` compiles against Mixin 0.8.7, which has the attribute, instead of 0.8.5; the Mixin of Fabric Loader and NeoForge on 26.x has it (Fog 1.12 uses it).
- ADR-192, which amends ADR-181 and ADR-184 for this mod.
- The listing's compat table has a row for Fog.

## Verified

- `:core:test`: the eleven tests of `FogHandOffTest` pass (the eleventh from the review, below). The six of the extraction and the four of the scaled fog were each seen failing on a planted bug (two at a time, 2 of 10 failed per run), then passed with the bug removed.
- Dev clients on the ten pairs Farfield shares with Fog, the numbers in ADR-192 (Checked): the `scaled` line on each, the LODs visible in Fog's tint on every capture, the End normal, no mixin failure, no crash.
- NeoForge 26.2 and 26.3 stopped at first on a loading warning screen, `Mod yet_another_config_lib_v3 uses the deprecated logoFile property`, from YACL 3.9.7, which Fog requires: a warning a player clicks through, which held the dev client's quick play. Rerun with a test copy of YACL (LGPL) without that key, in the scratchpad: both passed.
- Fabric 26.3 took three launches: the first ran without the second hook (26.3 has its own mixin file, which had not received it), the second started in the Nether (the save kept the last position); the scenario now teleports to the Overworld first.

- Final commit (03f0da4, 1fffae9 after the rebase below), 2026-12-11, dev clients on the ten pairs with the full scenario (high and low view, `render off`, the LOD fog off, rain, Fog off, the End, the Nether): the `scaled ... 12.8 to 108.8` line on each (108.7 on Fabric 26.3, Fog still blending), 422 to 484 sections over the forest, 143 to 146 in the End, 2 in the Nether, where the dimension's thick fog is kept; no mixin failure, no crash. On 1.20.1 and 1.21.1 the first line is `kept ... 6.4 to 64.0, thick fog asked`: the save opens in the Nether, where the previous run ended.
- `render off` with Fog on: the frame is the game's terrain under Fog's own fog, 12.8 to 108.8 blocks at render distance 8. From y 170 looking 25 degrees down it is all fog, as without Farfield: the ground lies about 250 blocks along the view, past the game's terrain.
- Fog's end raised to 0.95 (its `initialFogEnd`), clear then rain (raininess 0.5 by Fog's own debug line): on Fabric 26.3 the `scaled ... 12.8 to 121.5` line, so the review's first fix ran; on Fabric 1.21.1 `moved out ... 12.8 to 121.6` in clear weather, then `scaled ... 12.1 to 115.2` in rain, the jump ADR-192 writes down for 1.20.1 and 1.21.1. Fog 1.11.0 reads `config/fog/config.json`, Fog 1.12.1 `config/config.json`: the first 1.21.1 run had the file at the wrong place and proved nothing.
- A Fabric 1.21.1 client on the vanilla dev server (client mode): `scaled ... 12.8 to 108.8`, 51 to 75 sections built from 484 chunks the server sent, rain and Fog off as in single player.
- Fog with BCLib 21.0.13 (custom fog rendering on) on Fabric 1.21.1: BCLib's fog wins, `moved out ... 32.0 to 128.0` (its start at a quarter of the far plane) and no `scaled` line; 460 to 484 sections, 143 in the End, 2 in the Nether, no Farfield mixin failure. A first launch stopped on WorldWeaver's welcome screen until `did_present_welcome_screen` was set.
- Fog with Sodium 0.9.2, Iris 1.11.7 and Complementary Reimagined r5.10.1 on Fabric 26.3: the pack loads (`Voxy contract followed`), the LODs draw under it, `render off` and the switch back work. Fog turns its fog off under a shader pack by its default `disableModWhenIrisShaderPackIsEnabled` (read in its source, not measured).
- The hook's order (7632e7c, 698aea9 after the rebase below), Fabric 26.3, no shader pack, the same view as the band's capture (48, 100, 32): with Iris 1.11.7, Sodium 0.9.2 and Fog 1.12.1, then Iris 1.12.3, Sodium 0.9.4 and Fog 1.12.1, the near terrain has its color and no band shows at the edge of the game's terrain, low and high; the `scaled ... 12.8 to 108.8` line, 429 and 431 sections drawn, no mixin failure, no crash. No unit test reaches the order of the hooks: the capture pair is the check.
- Iris 1.12.3, released 2026-12-05, on Fabric 26.3: turning a shader pack on crashes the game in Farfield's sampler mixin (`NoSuchMethodError` on `SamplerHolder.addDynamicSampler`), although `IrisLink` had found this Iris does not fit. A defect of its own, not of this change.

## Not verified

- Fog's per-biome and custom dimension settings, Fog beside Living Horizons.
- A frame in the End on 26.3 logged `scaled ... 12.8 to 2.17` once, right after the dimension change (before the cap): Fog's interpolation gave an end before its start for a moment. The cap now holds such a start at its end; not seen on screen.
- The player's own install: the jar goes to the user for that.
- The hook's order on NeoForge, and on 26.1.2 and 26.2: not run with Sodium and Fog.
- Iris 1.12.3 on NeoForge 26.3.

## Rebase on main, after Exotic Worlds (R-23)

- R-23 (PR #29) reached `main` first with its own extraction of the moved fog's arithmetic, `PushedFog`, and a cap: in a world that wraps around, the moved fog ends where the view stops (ADR-191). The extraction of this branch conflicted with it.
- Resolved in the extraction commit, which still changes no behavior against `main`: one class, `FogHandOff`, holds the cap (`movedEnd(distance, reach, farPlane)`, `movedStart(distance, reach, farPlane, normal)` from the capped end, the fog turned off still off); `PushedFog` and its test are gone, their wrapped-world case is in `FogHandOffTest`; `LodRenderer.fogReach()` replaces its `pushFog` and the two fog getters; the `Terrain fog moved out` line keeps the numbers R-23's journal quotes (`307.2 to 512.0 blocks` on a small torus).
- Then one commit of its own: Fog's scaled fog takes its shares of that capped end, so in a wrapped world it is opaque before the view stops. Its test, `aWrappedWorldsShareFogTurnsOpaqueBeforeItsViewStops`, failed with the parameter added and unused (1 of 13), then passed.
- `projectCheck`, with the 26.3, 26.1.2 and 1.20.1 `common` nodes compiled, on each of the eight commits.
- The review of the rebase (an agent without the context) found no defect. Fixed: the 4-block floor of the normal fog's start had lost its test with `PushedFogTest` (whose case, at a far plane of 40, did not reach the floor): `movedStart(20, ENDLESS, 20f, true)` is 16, seen failing with the floor planted at 0; ADR-192's final check now says it ran before the rebase. Left: the extraction commit's message does not say it also merges `PushedFog`, which this section does.
- The rebased build (9dd2f3f) in game, 2026-12-11, the same view as the band's: Fabric 26.3 with Iris 1.11.7, Sodium 0.9.2 and Fog 1.12.1, no shader pack: `moved out to the LOD fog distance, 2457.6 to 4096.0 blocks` (the numbers R-23 put in the line), then `scaled ... 12.8 to 108.8`, 433 sections, no band; Fabric 1.21.1 with Fog 1.11.0: `scaled ... 12.8 to 108.8`, 462 sections, the LODs in Fog's tint to the horizon. No mixin failure, no crash. CI green on 9dd2f3f.
- ADR-194's measurement (2026-12-11, after the rebase): Fabric 26.3 dev clients at the worst case (window 3840x2019, `window height 2019` in the log, fov 0, render distance 32, LOD fog distance 33554432), the test world at 48, 170, 32, the window behind the others with the inactivity limit on minimized only; each run from the same copy of the save and its LOD store; the mean of the last six `LOD renderer:` lines (the minute after 3 min settled), in the order run:
  - Without Fog: `main` 1235 us on the render thread and 3893 us on the GPU, this branch 1218 and 3879, `main` again 1167 and 3904. This branch lies between the two runs of `main`.
  - With Fog 1.12.1: `main` 1164 and 3891, this branch 1157 and 3819 (the `scaled` line, 51.2 to 435.2 blocks at a far plane of 512). Each side drew 22,909 to 22,917 sections.
  - A static view, not a flight: the heaviest variant of the scenario (a new world, a flight) was not run.
- Not verified: the rebased build on the other eight pairs, and a wrapped world with Fog.

## Review

An agent without this session's context reviewed the diff (two commits). No blocking defect. Fixed:

- On 26.x a Fog end raised into the last tenth was moved out in clear weather and scaled in rain, so its start jumped (from 60 % of the LOD fog's end to Fog's 10 %) as rain faded in: the second hook now scales every fog Fog writes.
- The second hook trusted the first hook's state from the last call: it now reads it once and clears it.
- A scaled start could pass its end (Fog's blend after a dimension change): `scaledStart` takes the end and is capped at it, test `aShareFogNeverStartsPastItsEnd` (seen failing before the cap).
- ADR-192 said it closed ADR-184's "not done" on 1.21.11 and later: Fog has no 1.21.11 build (its Modrinth versions, read 2026-12-09), so 26.1.2 and later; the 1.21.1 jump, the Nether on 26.x and `render off` are written there as not done or not checked.
- The `NO_FOG` comment gave the story of a change: it gives the reason now.

Left as they are: the rule "ends before the far plane and is not the edge's fog" stays inline in the 1.21.1 hand-off, where it was before (the extraction moved the edge test only); on 26.x a scaled fog reaches the LODs spherical while the game's render distance fog is cylindrical, a slight difference looking up or down.

The hook order (7632e7c, now 698aea9) had a review of its own by an agent without the context: no defect. It checked in the Mixin sources that order 950 runs between 900 and the default 1000 at the return, that `order` exists in upstream Mixin 0.8.7, and that NeoForge 26.1.2, 26.2 and 26.3 require sponge-mixin 0.17.4 (based on 0.8.7). Fixed: the build comment said the bump reaches the shipped jars; it only lets the 26.x nodes compile. Left: `minVersion` stays 0.8 in the mixin config, since every 26.x loader ships 0.8.7; and nothing would show it if Sodium moved its copy before order 950, or another mod wrote the fog between 950 and 1000.

## Merged

PR #30 was rebased once more on main after the preview fixes (R-27, R-28): one conflict, in `docs/ROADMAP.md`, where both sides' lines were kept; the other twelve patches came through unchanged (`git range-diff`), and the check passed on each of the thirteen commits. CI passed on the last head (3 min 51 s). Merged by rebase on 2026-12-11. The hashes on main: the extraction 76e07bd, the fixes cc5b8fb and 7965a70, the hook order 35f2d59, the wrapped world cap 4fce262, the floor test 867c708. The hashes quoted above are the branch's, before that merge. The hook order went into the `farfield-fog-conflict-triage` skill (bfb6b93).
