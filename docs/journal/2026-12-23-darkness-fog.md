# The LODs under Darkness and Blindness (R-36, #40)

A player's report on Fabric 1.21.1, 2026-12-23: with the game's Darkness effect the LODs are still in view. The user chose the same day to fix it before the 1.4.0 tag.

## Cause

Read in the code: on 1.20.1 and 1.21.1 `TerrainFogKind.of` gave `OTHER` for blindness and darkness, which the hand-off leaves alone without telling the LODs to take the game's fog, so they drew with their own far fog. The rule is ADR-033's, and 1.3.2 has it too: not a regression of 1.4.0. On 1.21.11 and later the LODs already take the effect's fog.

## Done

- The rule "the LODs take the game's fog as it is" moved to `core` first (`TerrainFogKind.takenByLods`), with no change of behavior: three tests, each seen failing on a planted bug.
- `TerrainFogKind.EFFECT`, taken by the LODs (ADR-198), and its log line, on every version. Two tests, both seen failing before the fix (2 of 16).

## Review

An agent without this session's context read the diff and the vanilla fog setups. No blocking defect, and the extraction changes no behavior. Fixed: ADR-198 now says which code holds the rule on each version, what the LODs look like while the effect eases in, and its limits (a mod that takes the effect's fog away, a shader pack); the Javadoc of `LodRenderer.setFogState` names the effects.

## Verified

Four single player Fabric dev clients, one at a time, minimized (854x480), each on a copy of its run dir's test world, at 48 170 32 facing south at noon, fog distance 4096: the clear view, `effect give` darkness then blindness, each captured with the LODs on and with `farfield render off`, then the effects cleared.

| Client | Darkness, LODs on against off | Blindness, LODs on against off |
|---|---|---|
| 1.21.1 without the fix (`a89ab93b`) | 60.14 % of the pixels differ, the LODs in full view under a black sky | 60.16 % |
| 1.21.1 with the fix | no pixel differs | no pixel differs |
| 1.20.1 with the fix | no pixel differs | no pixel differs |
| 26.3 with the fix | no pixel differs | no pixel differs |

- The log of each fixed client has `Terrain fog kept under blindness or darkness and taken by the LODs (ADR-198)`; without the fix it reads `Terrain fog left alone`.
- Once the effects are cleared the LODs are back to the horizon on the four. No Farfield error, no mixin failure, no crash.

## Not verified

- In game on NeoForge, Forge, 1.21.11, 26.1.2 and 26.2: the changed code is in `common`, shared by the loaders, and 1.21.11 and later only gain the log line.
- With a shader pack, or with a mod that changes the effects' fog.
- The frame's cost, not measured: the change is one more case in a switch over values the frame already holds.
