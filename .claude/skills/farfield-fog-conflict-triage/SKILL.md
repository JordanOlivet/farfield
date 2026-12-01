---
name: farfield-fog-conflict-triage
description: Use when LOD fog is cut short by BCLib or a fog mod.
category: minecraft-modding
---

# Triage a fog conflict between Farfield and another mod

Start from the game log's `Terrain fog` line, then have the user confirm the mod by a toggle in his own game before any fix.

1. Grep the client log for `Terrain fog`: one line per outcome and session, on every version (ADR-183, ADR-184).
   - `moved out to the LOD fog distance: the game's fog was A to B blocks, its far plane F blocks` is the hand-off working. Read A: the game's own start is F less a tenth of F (115.2 for 128) on 1.20.1 and 1.21.1, and 0 to 1024 on 1.21.11 and later; another start is another mod's fog (BCLib on 1.21.1: a quarter of F).
   - `kept, thicker than the game's own, and taken by the LODs` is a mod's fog that ends before the last tenth of the far plane: kept on purpose (ADR-181), the LODs fade into it.
   - `kept, the dimension's thick fog` is the Nether's, by the thick fog distance setting.
   - No line at all while LODs draw: the hand-off did not run.
2. Two looks so far: a haze up to the edge of the game's terrain with crisp LODs behind it (the hand-off skipped), and no LOD at all in one dimension (`state` says 0 sections drawn: a mod's fog taken as the dimension's thick fog).
3. Many mods hook the game's fog (21 of 542 in the pack of 2026-12-01), and reading their jars did not name the culprit: the first suspect, Dynamic Surroundings, was wrong. Have the user turn one mod's fog option off per try, in game, and keep the one that changes the view. It was BCLib's Custom Fog Rendering.
4. Read how that mod sets its fog on each Minecraft version before fixing (`verify-external-contract-first`): the same mod replaced the game's fog setup on 1.20.1 and 1.21.1 and shortened the ambience fog on 26.x, two different defects.
5. After a fix on one version, run the same mod on every version and loader it shares with Farfield, with our own build (the user asked for this): overworld, End and Nether, the LODs on and `render off`, and compare the `state` counts with a run without the mod. In the test world at render distance 8: about 480 sections over the forest, 145 in the End at 420, 110, 0, and 2 in the Nether at the thick fog distance vanilla.
6. A user's pack test of a fog fix proves nothing unless the other mod's fog option is back on (BCLib: `custom_fog_rendering: true` in the instance's `config/bclib/client.json`). Then read the pack's `latest.log`: the `Terrain fog moved out` line must be there with the other mod's distances, and `Mixin apply failed` must count 0.

Launch and jar handling: `farfield-other-mod-dev-run`. Vanilla fog code: `minecraft-vanilla-source-lookup` (point 10).
