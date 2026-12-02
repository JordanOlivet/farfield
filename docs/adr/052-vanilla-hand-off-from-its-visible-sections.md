# ADR-052 — Vanilla hand-off from its visible sections

**Date**: 2026-10-21 · **Status**: accepted (amends the vanilla side of ADR-011's hand-off)

The user, Fabric dev client without Sodium: the vanilla-edge flicker was
back, a chunk gone for one or two frames while moving ("j'ai l'impression
qu'on y retombe toujours dessus").

- **Cause**: LODs gave way to every section compiled for two passes. Vanilla
  draws only the compiled sections of `LevelRenderer.visibleSections`, its
  occlusion graph (rebuilt in the background after the camera moves 8
  blocks) cut by the frustum. A temporary counter in the dev client: 15 to
  31 non-empty compiled sections in view missing from that list in almost
  every frame of a flight, so neither side drew them for a frame or two.
- **Fix** (vanilla only): an accessor on `visibleSections`; the
  compiled-sections grid is rebuilt each frame from that list. Sodium keeps
  the compiled rule of 2026-10-16 (its own lists, not read here).
- Checked by the user: "Le flicker a disparu". Left: thin lines at the
  vanilla edge over sea ice that appear late (2026-10-21 progress log).
