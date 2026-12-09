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

## Done

- `FogHandOff` in `core`: the moved fog's distances taken out of `LodRenderer` with no change of behavior (its own commit), then `scaledStart` and `scaledEnd`, a fog's shares of the far plane put on the LOD fog's end.
- `TerrainFog`: with Fog installed (`fog` loaded) and LODs drawn, a fog that ends before the last tenth of the far plane is scaled instead of kept (1.20.1, 1.21.1). On 26.x a second hook at the return of the game's fog setup, in the mixins of 26.1, 26.2 and 26.3, does the same once Fog has written its fog, and does nothing without Fog. One `Terrain fog scaled` line a session.
- ADR-192, which amends ADR-181 and ADR-184 for this mod.
- The listing's compat table has a row for Fog.

## Verified

- `:core:test`: the eleven tests of `FogHandOffTest` pass (the eleventh from the review, below). The six of the extraction and the four of the scaled fog were each seen failing on a planted bug (two at a time, 2 of 10 failed per run), then passed with the bug removed.
- Dev clients on the ten pairs Farfield shares with Fog, the numbers in ADR-192 (Checked): the `scaled` line on each, the LODs visible in Fog's tint on every capture, the End normal, no mixin failure, no crash.
- NeoForge 26.2 and 26.3 stopped at first on a loading warning screen, `Mod yet_another_config_lib_v3 uses the deprecated logoFile property`, from YACL 3.9.7, which Fog requires: a warning a player clicks through, which held the dev client's quick play. Rerun with a test copy of YACL (LGPL) without that key, in the scratchpad: both passed.
- Fabric 26.3 took three launches: the first ran without the second hook (26.3 has its own mixin file, which had not received it), the second started in the Nether (the save kept the last position); the scenario now teleports to the Overworld first.

## Not verified

- Fog's per-biome and custom dimension settings, Fog beside Living Horizons or BCLib in one run, a shader pack, a server.
- A frame in the End on 26.3 logged `scaled ... 12.8 to 2.17` once, right after the dimension change: Fog's interpolation gave an end before its start for a moment. Not guarded; not seen on screen.
- The player's own install: the jar goes to the user for that.
- `render off` with Fog on, which the plan named: the runs toggled Fog off instead, the LODs left on.
- The review's fixes below ran in no dev client: Fog's defaults take the same path as in the runs, and the unit tests cover the cap; the user was at the PC when they were made.

## Review

An agent without this session's context reviewed the diff (two commits). No blocking defect. Fixed:

- On 26.x a Fog end raised into the last tenth was moved out in clear weather and scaled in rain, so its start jumped (from 60 % of the LOD fog's end to Fog's 10 %) as rain faded in: the second hook now scales every fog Fog writes.
- The second hook trusted the first hook's state from the last call: it now reads it once and clears it.
- A scaled start could pass its end (Fog's blend after a dimension change): `scaledStart` takes the end and is capped at it, test `aShareFogNeverStartsPastItsEnd` (seen failing before the cap).
- ADR-192 said it closed ADR-184's "not done" on 1.21.11 and later: Fog has no 1.21.11 build (its Modrinth versions, read 2026-12-09), so 26.1.2 and later; the 1.21.1 jump, the Nether on 26.x and `render off` are written there as not done or not checked.
- The `NO_FOG` comment gave the story of a change: it gives the reason now.

Left as they are: the rule "ends before the far plane and is not the edge's fog" stays inline in the 1.21.1 hand-off, where it was before (the extraction moved the edge test only); on 26.x a scaled fog reaches the LODs spherical while the game's render distance fog is cylindrical, a slight difference looking up or down.
