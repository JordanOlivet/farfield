# ADR-194 — A compatibility fix costs nothing on the frame without its case

Status: accepted, 2026-12-11.

- **Context**: a fix for another mod (a fog hand-off, a depth write, a tint lookup) tends to add a test to the client's frame, run for every player, those without that mod included. One such test cannot be measured; the sum of the fixes to come can, and a light frame is what players value most in Farfield. The question came up with R-26 (another mod's fog that follows the render distance), where asking the game's fog setup a second time on every frame was ruled out. The user's rule: Farfield stays as light as it can be, and the players who do not run a mod do not pay for its fix.
- **Decision**: a compatibility fix that runs in the client's frame follows three points.
  - Without its case (the mod absent, or its effect not in play), it adds at most a comparison of values the frame already holds: no call into the game or the other mod, no lookup, no allocation.
  - With its case, it decides once and keeps the answer: at load, at a dimension change, or when the values it reads change. It asks again only then.
  - Its pull request gives the `LOD renderer:` line before and after, at the worst case (`CLAUDE.md`, "Hot paths"), twice: without the mod, where the two differ by no more than two runs of the same jar do, and with it.
- **Rejected**:
  - Judging each fix alone, by its own cost: every one passes, and the frame grows fix after fix.
  - A setting per fix, off by default: the player who needs the fix does not know its name.
- **Limit**: the rule covers the client's frame. A fix on the engine's side (import, meshing, the preview) falls under the engine's benchmarks, as any change there.
