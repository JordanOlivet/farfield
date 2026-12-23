# The LODs under Darkness and Blindness (R-36, #40)

A player's report on Fabric 1.21.1, 2026-12-23: with the game's Darkness effect the LODs are still in view. The user chose the same day to fix it before the 1.4.0 tag.

## Cause

Read in the code: on 1.20.1 and 1.21.1 `TerrainFogKind.of` gave `OTHER` for blindness and darkness, which the hand-off leaves alone without telling the LODs to take the game's fog, so they drew with their own far fog. The rule is ADR-033's, and 1.3.2 has it too: not a regression of 1.4.0. On 1.21.11 and later the LODs already take the effect's fog.

## Done

- The rule "the LODs take the game's fog as it is" moved to `core` first (`TerrainFogKind.takenByLods`), with no change of behavior: three tests, each seen failing on a planted bug.
- `TerrainFogKind.EFFECT`, taken by the LODs (ADR-198), and its log line, on every version. Two tests, both seen failing before the fix (2 of 16).
