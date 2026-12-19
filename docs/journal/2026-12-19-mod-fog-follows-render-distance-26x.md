# Another mod's fog that follows the render distance, on 1.21.11 and later (R-34)

## Plan

Validated by the user on 2026-12-19.

### Goal

R-26's rule (ADR-196) on 1.21.11, 26.1.2, 26.2 and 26.3: a fog another mod sets moves out with the LODs when it follows the game's render distance, and stays as it is when it is constant. The case met is Antarchy's Elythia fog on 26.1.2 and 26.3.

### What the study found

- Read in the game's source (26.1.2, and the 26.2 and 26.3 classes) and in Antarchy 2.5.2 for 26.3.
- Antarchy writes Elythia's fog in the frame's fog data at the return of the game's fog setup, in the default order, so after Farfield's hooks (the one where the game fills the render distance's fog, and the one at the return, order 950, ADR-192). It computes that fog from the render distance the setup is given, in chunks times 16, and records the data for its sky.
- Sodium copies the fog data for its own terrain shader at the same return, in the same default order (ADR-170). A change made after that copy never reaches Sodium's terrain.
- A second call of the setup, ADR-196's question, cannot be made as it is: the game's ambience fog eases the rain's fog toward its target at each call, and the second call's data would be the one Antarchy records for its sky.
- 1.21.11 differs: its setup returns the fog's color, keeps the fog data to itself and uploads it before it returns, so a hook at the return cannot change the fog drawn. Antarchy has no 1.21.11 build (its versions as listed on 2026-12-11; to check again before the runs).

### Approach

No question and no second call: the game's own call of its fog setup is given the LOD fog distance in the place of the render distance, while LODs are drawn, in open air, without blindness or darkness. Every hook in that call (Antarchy's, Sodium's copy, Antarchy's record for its sky, the loader's fog event) then sees one fog: a fog that follows the render distance comes out at the LOD fog distance, a constant one comes out the same. That is ADR-196's rule, without asking.

- What the game derives from that distance itself is put back: the fog's color (computed from the render distance in chunks), the sky's fog end, and the render distance's fog, which the hand-off reads as the far plane.
- Left as they are, the distance not changed: fluids (lava and powder snow end their fog at half the render distance), blindness and darkness, a thick fog dimension whose thick fog distance is vanilla, and Fog by IMB11, whose fog is scaled by ADR-192's rule.
- On 26.1 and later, a hook at the setup's return after the default order reads what a mod wrote there after Farfield, and the LODs take that fog as the game's terrain has it.
- The distance given is the moved fog's end: the fog distance, or where a world that wraps around stops the view, never closer than the far plane; with the fog turned off, past anything drawn, so a fog that follows goes with the fog.

### Test levels

- Unit (`core`): the distance given to the setup, in `FogHandOff`, seen failing first.
- Dev clients with Antarchy: NeoForge and Fabric on 26.1.2 and 26.3, Elythia by day, by night, at dusk, and in the fungal reserve (constant fog), `main` against the branch on the same views.
- Without Antarchy, with Sodium on Fabric 26.3: the overworld, the End and the Nether as before. Living Horizons on 26.3, whose fog is written from the distances Farfield moved.
- The cost: the `LOD renderer:` line at the worst case, `main` against the branch (ADR-194).

### Risks

- A mod that reads the render distance in the fog setup for something else than its fog would see it larger.
- A mod's fog written at the return after Farfield's hooks is taken by the LODs as the game's terrain has it, a constant one ending by the edge included, which ADR-181 would have moved out. No such mod is known.

## Done

- `a8f12373` refactor(fog): the game's own fog start in one place (`FogHandOff.gameStart`, used a third time here).
- `3b6ce6e5` fix(fog): the setup given the LOD fog's end (`FogHandOff.setupChunks`, `TerrainFog.setupChunks`, a `@ModifyVariable` at the head of `FogRenderer.setupFog` on the four versions), the color, the sky's fog end and the render distance's fog put back on the game's render distance, and on 26.1 and later a hook at the return at order 1100 (`TerrainFog.afterModsReturn`).
- ADR-197.

## Verified

- Unit: `FogHandOffTest`, five new tests of `setupChunks`. Seen failing twice: with the player's distance divided by 16 (no moved fog, no rounding up), 4 of the 5 failed; with the fog-off distance taken as the default one, the fog-off test failed. Then `:core:test` green.
- Antarchy 2.5.2 is listed on Modrinth for 26.1.2 and 26.3 only (checked 2026-12-19): no 1.21.11 or 26.2 build, so those two versions ran without it.
- Dev clients, 2026-12-19, one at a time, minimized, a new world of the dev seed each run, Antarchy 2.5.2 with its dependencies. `main` (df294bda) against the branch (3b6ce6e5). No Farfield error line and no mixin failure in any run's log. The command `gamerule doDaylightCycle false` is refused on 26.x (`Incorrect argument`), so the clock ran on both sides alike.
  - Elythia at 5000, 230, -3000, render distance 8, fog distance 4096, noon, midnight, dusk (time 12800), then the fungal reserve found at 5032, 230, -2968 and 600 blocks east of it. Branch, on NeoForge 26.3, Fabric 26.3 with Sodium 0.9.4, NeoForge 26.1.2 and Fabric 26.1.2, the same three lines: `Terrain fog setup given 256 chunks in the place of the render distance's 8`, `moved out to the LOD fog distance, 2457.6 to 4096.0 blocks`, `written by a mod at the end of the game's setup ... taken by the LODs (ADR-197): 32.0 to 3686.4 blocks`: the day fog of ADR-196's 1.21.1 answer. `main` logs only the moved-out line.
  - The look, `main` against the branch on 26.3 (NeoForge, then Fabric with Sodium drawing the game's terrain): at noon the horizon behind the game's terrain shows the far hills in a light haze on the branch, where `main` stops on a sharp edge; 6.0 % of the pixels changed on NeoForge, 1.3 % on Fabric. In the fungal reserve the branch closes in a thick fog around the player, as on 1.21.1 where the user found it right; `main` draws it in patches over the trees (74 and 76 % of the pixels changed). Night and dusk change little at this pose (0.2 to 5.5 %), a tree trunk filling the left of the frame.
  - Without Antarchy, Fabric 26.3 with Sodium, the forest at -925, 150, 1390, the End at 420, 110, 0 and the Nether at 0, 100, 0: `main` and the branch draw 463, 145 and 0 sections, the same; the Nether's thick fog is kept at vanilla as before.
- The cost (ADR-194), NeoForge 26.3 at the worst case: 3840x2019 (`window height 2019`), `fov:0.0`, render distance 32 (`Changing view distance to 32`), `/farfield fog 33554432` then `fog off`. Means of the 7 `LOD renderer:` lines of a 70 s window at noon and one at dusk:

| Run | Noon, render thread | Noon, GPU | Dusk, render thread | Dusk, GPU |
|---|---|---|---|---|
| `main`, no mod, Overworld (15:07) | 1272.6 us (1200 to 1473) | 4037 us | 1238.4 us (1194 to 1294) | 4037 us |
| branch, no mod, Overworld (15:18) | 1314.6 us (1229 to 1384) | 4065 us | 1249.7 us (1172 to 1360) | 4005 us |
| branch, Antarchy, Elythia (14:44) | 2221.7 us (2165 to 2306) | 3237 us | 2317.4 us (2190 to 2599) | 3475 us |
| `main`, Antarchy, Elythia (14:55) | 2216.4 us (2192 to 2279) | 3314 us | 2378.6 us (2131 to 3222) | 3475 us |

- What the table shows: the branch and `main` stay inside each other's spread, with and without the mod. Two runs were set aside: `main` without the mod at 14:26, during which another session generated a world on the PC (1392 and 1508 us), and the branch's first run at 14:34, 30 min apart from `main`'s clean one (1377 and 1370 us); the branch's run again right after `main`'s gave the line above. With the fog hidden, Antarchy's fog came back `32.0 to 4.831838E8 blocks`: it goes with the fog.

- After the review, on the branch's tip (32ac74b), the same day:
  - 1.21.11 and 26.2, NeoForge and Fabric, without a mod (no Antarchy build there), the forest, the End and the Nether: `Terrain fog setup given 256 chunks in the place of the render distance's 8` in each log, no Farfield error, no mixin failure, 485, 145 or 146, and 1 sections drawn.
  - Living Horizons 1.14.3 on NeoForge and Fabric 26.3 (the jars the user fetched from CurseForge; Fabric with `-Pfabric_loader_version=0.20.1`, which it asks for, and Sodium), `main` against the branch, the forest at noon, at a low sun (time 12300) and at midnight. It enters the world on 26.3, where 1.14.1 and 1.14.2 failed on their shader: `Living Horizons is ready`, no GLSL error, 463 sections drawn. On the branch it writes its fog at the setup's return, `65.4 to 3268.8 blocks` on Fabric and `66.8 to 3338.0` on NeoForge, and the LODs take it. The frames are the same as `main`'s: 0.6 % of the pixels changed at noon, 0.2 % at a low sun, none at night, on each loader; its haze over the LODs does not double.

## Not verified

- `main` was not run on 26.1.2.
- The user's own test in a dev client.

## Review

A review agent read the diff with the rules, without this session's context.

- Fixed: with a fog distance under 512 blocks, BCLib's End fog, which it shortens to the distance the setup is given, would have read as a mod's thick air and stayed at the edge of the game's terrain (a regression against `main`, where it moved out). The edge of a mod's shortened ambience fog is now measured against the distance the setup was given (`FogHandOff.isModThickAmbience`, three unit tests; the first seen failing with the edge at the game's far plane planted back). When the distance was not given, the far plane the game wrote stands in, so a hook that did not apply leaves the old rule.
- Fixed: ADR-197 no longer says the loader's fog event reads the distance given (NeoForge's fog event carries none). R-34 is `[~]` until the points below are run.
- Left, in ADR-197's limits: a mod's ambience fog that follows the render distance at a share well under it, set while the game fills the fog (BCLib denser than 1), now moves out with the game's own and loses its density; it was never run before either. The distance is chosen on every frame the LODs are drawn, one attribute read and two effect lookups, against ADR-194's letter; the worst case's timing shows no cost.
- The fix had a review of its own: a mod that measures its fog from the game's options rather than from the setup would have written it by the edge of the game's far plane, and read as thick air against the given distance. The edge's fog now ends by either edge (a fourth unit test, seen failing with the far plane's edge removed). The choice of the given distance over the far plane sits in `common` and no unit test reaches it.
- Run after the review: 1.21.11 and 26.2 in dev clients, and Living Horizons on 26.3 (Verified above).
